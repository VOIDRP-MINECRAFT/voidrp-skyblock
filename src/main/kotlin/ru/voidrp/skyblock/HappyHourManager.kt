package ru.voidrp.skyblock

import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Sound
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.scheduler.BukkitTask

enum class HappyHourType(
    val id: String,
    val title: String,
    val description: String,
    val barColor: BossBar.Color,
    val discordColor: Int,
) {
    SELL_X2(
        "sell",
        "Золотая лихорадка (x2 к продаже)",
        "Все продажи в /shop и /sellall приносят в 2 раза больше монет ⛃!",
        BossBar.Color.YELLOW,
        0xF59E0B,
    ),
    ORE_X2(
        "ore",
        "Богатая жила (x2 шанс руд)",
        "В генераторе булыжника повышен шанс алмазов, золота, железа и изумрудов!",
        BossBar.Color.BLUE,
        0x38BDF8,
    ),
}

class HappyHourManager(private val plugin: VoidRpSkyblockPlugin) : Listener, CommandExecutor, TabCompleter {
    var activeType: HappyHourType? = null
        private set
    private var endsAtMs: Long = 0L
    private var nextEventAtMs: Long = 0L
    private var nextToggle: Boolean = false
    private var bossBar: BossBar? = null
    private var tickTask: BukkitTask? = null

    fun isSellBoostActive(): Boolean = activeType == HappyHourType.SELL_X2 && System.currentTimeMillis() < endsAtMs
    fun isOreBoostActive(): Boolean = activeType == HappyHourType.ORE_X2 && System.currentTimeMillis() < endsAtMs

    fun remainingSeconds(): Long {
        val rem = (endsAtMs - System.currentTimeMillis()) / 1000L
        return if (rem > 0) rem else 0L
    }

    fun startScheduler() {
        val intervalMin = plugin.config.getLong("events.interval-minutes", 120L).coerceAtLeast(10L)
        nextEventAtMs = System.currentTimeMillis() + intervalMin * 60_000L

        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val now = System.currentTimeMillis()
            val current = activeType
            if (current != null) {
                val remMs = endsAtMs - now
                if (remMs <= 0L) {
                    stopEvent(announce = true)
                } else {
                    updateBossBar(current, remMs)
                }
            } else if (plugin.config.getBoolean("events.enabled", true) && now >= nextEventAtMs) {
                val type = if (nextToggle) HappyHourType.ORE_X2 else HappyHourType.SELL_X2
                nextToggle = !nextToggle
                startEvent(type)
            }
        }, 20L, 20L)
    }

    fun shutdown() {
        tickTask?.cancel()
        stopEvent(announce = false)
    }

    fun startEvent(type: HappyHourType, customDurationMin: Long? = null) {
        if (activeType != null) stopEvent(announce = false)
        val durMin = (customDurationMin ?: plugin.config.getLong("events.duration-minutes", 20L)).coerceAtLeast(1L)
        activeType = type
        endsAtMs = System.currentTimeMillis() + durMin * 60_000L

        val bar = BossBar.bossBar(
            Component.text("★ ${type.title} · ${durMin}:00", NamedTextColor.GOLD, TextDecoration.BOLD),
            1.0f,
            type.barColor,
            BossBar.Overlay.PROGRESS,
        )
        bossBar = bar
        Bukkit.getOnlinePlayers().forEach { p ->
            p.showBossBar(bar)
            p.playSound(p.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.15f)
        }

        Bukkit.broadcast(
            Component.text("★ [Счастливый час] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("${type.title} начался на $durMin мин! ", NamedTextColor.YELLOW))
                .append(Component.text(type.description, NamedTextColor.GRAY))
        )
        plugin.eventFeed.publish(
            type = "happy_hour",
            title = "★ Счастливый час: ${type.title}",
            text = "${type.description} Длительность: $durMin мин.",
            colorHex = type.discordColor,
        )
    }

    fun stopEvent(announce: Boolean) {
        val prev = activeType ?: return
        activeType = null
        endsAtMs = 0L
        bossBar?.let { bar ->
            Bukkit.getOnlinePlayers().forEach { it.hideBossBar(bar) }
        }
        bossBar = null

        val intervalMin = plugin.config.getLong("events.interval-minutes", 120L).coerceAtLeast(10L)
        nextEventAtMs = System.currentTimeMillis() + intervalMin * 60_000L

        if (announce) {
            Bukkit.broadcast(
                Component.text("★ [Счастливый час] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("Ивент «${prev.title}» завершился! Следующий через $intervalMin мин.", NamedTextColor.GRAY))
            )
        }
    }

    private fun updateBossBar(type: HappyHourType, remMs: Long) {
        val bar = bossBar ?: return
        val totalMs = plugin.config.getLong("events.duration-minutes", 20L).coerceAtLeast(1L) * 60_000L
        val progress = (remMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        val totalSec = remMs / 1000L
        val mm = totalSec / 60
        val ss = totalSec % 60
        bar.name(Component.text("★ ${type.title} · %02d:%02d".format(mm, ss), NamedTextColor.GOLD, TextDecoration.BOLD))
        bar.progress(progress)
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        bossBar?.let { event.player.showBossBar(it) }
    }

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        if (args.isNotEmpty() && sender.hasPermission("voidrp.skyblock.admin")) {
            when (args[0].lowercase()) {
                "start" -> {
                    val type = when (args.getOrNull(1)?.lowercase()) {
                        "ore" -> HappyHourType.ORE_X2
                        else -> HappyHourType.SELL_X2
                    }
                    val dur = args.getOrNull(2)?.toLongOrNull()
                    startEvent(type, dur)
                    sender.sendMessage(Component.text("Ивент «${type.title}» запущен.", NamedTextColor.GREEN))
                    return true
                }
                "stop" -> {
                    stopEvent(announce = true)
                    sender.sendMessage(Component.text("Ивент остановлен.", NamedTextColor.YELLOW))
                    return true
                }
            }
        }

        val cur = activeType
        if (cur != null) {
            val sec = remainingSeconds()
            sender.sendMessage(
                Component.text("★ Сейчас идёт: ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("${cur.title} ", NamedTextColor.YELLOW))
                    .append(Component.text("(осталось ${sec / 60}м ${sec % 60}с)", NamedTextColor.GRAY))
            )
            sender.sendMessage(Component.text("  ${cur.description}", NamedTextColor.WHITE))
        } else {
            val leftMin = ((nextEventAtMs - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000L)
            sender.sendMessage(
                Component.text("★ Счастливый час сейчас не активен. ", NamedTextColor.GRAY)
                    .append(Component.text("Следующий через ~$leftMin мин.", NamedTextColor.AQUA))
            )
        }
        return true
    }

    override fun onTabComplete(sender: CommandSender, command: Command, alias: String, args: Array<out String>): List<String> {
        if (!sender.hasPermission("voidrp.skyblock.admin")) return emptyList()
        if (args.size == 1) return listOf("start", "stop").filter { it.startsWith(args[0], true) }
        if (args.size == 2 && args[0].equals("start", true)) return listOf("sell", "ore").filter { it.startsWith(args[1], true) }
        return emptyList()
    }
}
