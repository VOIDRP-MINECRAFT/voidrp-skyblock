package ru.voidrp.skyblock

import com.google.gson.Gson
import org.bukkit.Bukkit
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Periodically flushes per-player SkyBlock gameplay stats & local SkyCoins balance
 * to VoidRP backend (/api/v1/game-sync/player-stats) so leaderboards & player cards
 * on the website and launcher stay live for the `skyblock` server.
 */
class BackendSyncService(
    private val plugin: VoidRpSkyblockPlugin,
    private val economy: EconomyManager,
) {
    private val gson = Gson()
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build()

    private class PendingDelta(val nick: String) {
        val pvpKills = AtomicInteger(0)
        val mobKills = AtomicInteger(0)
        val deaths = AtomicInteger(0)
        val playtimeMinutes = AtomicInteger(0)
        val blocksPlaced = AtomicInteger(0)
        val blocksBroken = AtomicInteger(0)
    }

    private val pending = ConcurrentHashMap<UUID, PendingDelta>()

    private var backendUrl: String = "https://api.void-rp.ru"
    private var serverSlug: String = "skyblock"
    private var authSecret: String = ""

    fun loadConfig() {
        backendUrl = (plugin.config.getString("backend.url") ?: "https://api.void-rp.ru").trimEnd('/')
        serverSlug = plugin.config.getString("backend.server-slug") ?: "skyblock"
        var secret = plugin.config.getString("backend.secret")?.trim().orEmpty()
        if (secret.isEmpty() || secret == "CHANGE_ME") {
            // Auto-read from sibling VoidRpAuth/config.yml so secret is configured in one place
            val authCfgFile = File(plugin.dataFolder.parentFile, "VoidRpAuth/config.yml")
            if (authCfgFile.exists()) {
                val yml = YamlConfiguration.loadConfiguration(authCfgFile)
                val fromAuth = yml.getString("backend.secret")?.trim().orEmpty()
                if (fromAuth.isNotEmpty() && fromAuth != "CHANGE_ME") {
                    secret = fromAuth
                }
            }
        }
        authSecret = secret
        if (authSecret.isEmpty()) {
            plugin.logger.warning("BackendSync: backend.secret not found — stats sync disabled.")
        } else {
            plugin.logger.info("BackendSync: enabled -> $backendUrl/api/v1/game-sync/player-stats (slug=$serverSlug)")
        }
    }

    private fun deltaFor(uuid: UUID, nick: String): PendingDelta {
        return pending.computeIfAbsent(uuid) { PendingDelta(nick) }
    }

    fun addBlockBroken(uuid: UUID, nick: String) {
        deltaFor(uuid, nick).blocksBroken.incrementAndGet()
    }

    fun addBlockPlaced(uuid: UUID, nick: String) {
        deltaFor(uuid, nick).blocksPlaced.incrementAndGet()
    }

    fun addMobKill(uuid: UUID, nick: String) {
        deltaFor(uuid, nick).mobKills.incrementAndGet()
    }

    fun addPvpKill(uuid: UUID, nick: String) {
        deltaFor(uuid, nick).pvpKills.incrementAndGet()
    }

    fun addDeath(uuid: UUID, nick: String) {
        deltaFor(uuid, nick).deaths.incrementAndGet()
    }

    /** Called once per minute on main thread (or async safe snapshot of online players). */
    fun tickOnlinePlaytimeMinute() {
        for (p in Bukkit.getOnlinePlayers()) {
            deltaFor(p.uniqueId, p.name).playtimeMinutes.incrementAndGet()
        }
    }

    fun flushAsync() {
        if (authSecret.isEmpty()) return
        val snapshot = drainPayload() ?: return
        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            sendPayload(snapshot)
        })
    }

    fun flushBlocking() {
        if (authSecret.isEmpty()) return
        val snapshot = drainPayload() ?: return
        sendPayload(snapshot)
    }

    /** Atomically writes live SkyBlock Islands Top + Auction snapshot for the public website (/skyblock). */
    fun writeLiveSnapshot(islandManager: IslandManager, auctionManager: AuctionManager) {
        val outPath = plugin.config.getString("web-snapshot-path") ?: "/var/www/void-rp/site/data/skyblock-live.json"
        if (outPath.isBlank()) return
        runCatching {
            val top = islandManager.topIslands(50).mapIndexed { idx, isl ->
                val (_, phase) = OneBlockPhases.phaseFor(isl.blocksBroken)
                mapOf(
                    "rank" to (idx + 1),
                    "id" to isl.id,
                    "name" to (isl.customName.orEmpty().ifBlank { "Остров ${isl.ownerName}" }),
                    "owner" to isl.ownerName,
                    "members_count" to (isl.members.size + 1),
                    "members" to isl.members.values.toList(),
                    "mode" to isl.mode.name.lowercase(),
                    "mode_label" to isl.mode.displayName,
                    "level" to isl.level,
                    "blocks_broken" to isl.blocksBroken,
                    "phase" to if (isl.mode == IslandMode.ONEBLOCK) phase.title else null,
                    "public_visit" to isl.publicVisit,
                    "pvp_enabled" to (isl.pvpZone?.enabled == true),
                )
            }
            val activeEv = plugin.happyHour.activeType?.let {
                mapOf(
                    "id" to it.id,
                    "title" to it.title,
                    "description" to it.description,
                    "remaining_seconds" to plugin.happyHour.remainingSeconds(),
                )
            }
            val payload = mapOf(
                "updated_at" to System.currentTimeMillis(),
                "online_players" to Bukkit.getOnlinePlayers().size,
                "active_event" to activeEv,
                "recent_events" to plugin.eventFeed.recentEvents(),
                "islands" to top,
                "auction" to auctionManager.snapshotForWeb(50),
            )
            val target = File(outPath)
            target.parentFile?.mkdirs()
            val tmp = File("${outPath}.tmp")
            tmp.writeText(gson.toJson(payload), Charsets.UTF_8)
            java.nio.file.Files.move(
                tmp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        }.onFailure {
            plugin.logger.warning("Failed to write web snapshot: ${it.message}")
        }
    }

    private fun drainPayload(): String? {
        if (pending.isEmpty()) return null
        val rows = mutableListOf<Map<String, Any>>()
        val keys = pending.keys.toList()
        for (uuid in keys) {
            val d = pending.remove(uuid) ?: continue
            val pvp = d.pvpKills.get()
            val mob = d.mobKills.get()
            val dth = d.deaths.get()
            val pt = d.playtimeMinutes.get()
            val bp = d.blocksPlaced.get()
            val bb = d.blocksBroken.get()
            val bal = economy.getBalance(uuid).toDouble()
            if (pvp == 0 && mob == 0 && dth == 0 && pt == 0 && bp == 0 && bb == 0) continue
            rows.add(
                mapOf(
                    "nick" to d.nick,
                    "pvp_kills" to pvp,
                    "mob_kills" to mob,
                    "deaths" to dth,
                    "playtime_minutes" to pt,
                    "blocks_placed" to bp,
                    "blocks_broken" to bb,
                    "current_balance" to bal,
                ),
            )
        }
        if (rows.isEmpty()) return null
        return gson.toJson(mapOf("players" to rows))
    }

    private fun sendPayload(jsonBody: String) {
        runCatching {
            val req = HttpRequest.newBuilder()
                .uri(URI.create("$backendUrl/api/v1/game-sync/player-stats"))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .header("X-Game-Auth-Secret", authSecret)
                .header("X-Server-Slug", serverSlug)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build()
            val resp = http.send(req, HttpResponse.BodyHandlers.ofString())
            if (resp.statusCode() !in 200..299) {
                plugin.logger.warning("BackendSync HTTP ${resp.statusCode()}: ${resp.body().take(200)}")
            }
        }.onFailure {
            plugin.logger.warning("BackendSync failed: ${it.message}")
        }
    }
}
