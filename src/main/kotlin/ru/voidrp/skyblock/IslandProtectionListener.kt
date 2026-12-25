package ru.voidrp.skyblock

import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.block.Chest
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockFormEvent
import org.bukkit.event.block.BlockPhysicsEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntitySpawnEvent
import org.bukkit.entity.FallingBlock
import org.bukkit.event.player.PlayerChangedWorldEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerPortalEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerRespawnEvent
import org.bukkit.event.player.PlayerTeleportEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class IslandProtectionListener(
    private val plugin: VoidRpSkyblockPlugin,
    private val manager: IslandManager,
    private val economy: EconomyManager,
    private val gui: IslandGui,
    private val backendSync: BackendSyncService,
    private val quests: QuestManager,
) : Listener {
    private val bossBars = ConcurrentHashMap<UUID, BossBar>()
    private val inPvpZone = ConcurrentHashMap.newKeySet<UUID>()
    private val portalCooldown = ConcurrentHashMap<UUID, Long>()

    init {
        // Self-heal OneBlock cores that became air (e.g. old falling sand/gravel bug).
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val world = manager.world
            for (player in Bukkit.getOnlinePlayers()) {
                if (player.world.uid != world.uid) continue
                val island = manager.getIsland(player.uniqueId) ?: continue
                if (island.mode != IslandMode.ONEBLOCK) continue
                if (!world.isChunkLoaded(island.centerX shr 4, island.centerZ shr 4)) continue
                val core = world.getBlockAt(island.centerX, island.centerY, island.centerZ)
                if (core.type.isAir) {
                    val mat = OneBlockPhases.phaseFor(island.blocksBroken).second.pickBlock()
                    core.setType(mat, false)
                }
            }
        }, 60L, 60L)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onCorePhysics(e: BlockPhysicsEvent) {
        val b = e.block
        if (!isSkyblockWorld(b.location)) return
        if (!b.type.hasGravity()) return
        val island = manager.getIslandAt(b.x, b.z) ?: return
        if (island.isOneBlockCore(b.x, b.y, b.z)) {
            // Keep sand/gravel/anvils suspended as the OneBlock core instead of falling away.
            e.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onFallingBlockSpawn(e: EntitySpawnEvent) {
        val fb = e.entity as? FallingBlock ?: return
        val src = fb.sourceLoc ?: return
        if (!isSkyblockWorld(src)) return
        val island = manager.getIslandAt(src.blockX, src.blockZ) ?: return
        if (!island.isOneBlockCore(src.blockX, src.blockY, src.blockZ)) return
        val data = fb.blockData
        e.isCancelled = true
        Bukkit.getScheduler().runTask(plugin, Runnable {
            val b = src.block
            if (b.type.isAir) b.setBlockData(data, false)
        })
    }

    private fun isSkyblockWorld(loc: Location): Boolean = loc.world?.uid == manager.world.uid

    private fun isNetherWorld(loc: Location): Boolean = loc.world?.uid == manager.netherWorld.uid

    private fun isManagedWorld(loc: Location): Boolean = isSkyblockWorld(loc) || isNetherWorld(loc)

    private fun isSpawnHub(loc: Location): Boolean {
        if (!isSkyblockWorld(loc)) return false
        return kotlin.math.abs(loc.blockX) <= 72 && loc.blockZ in -222..72
    }

    private fun canModify(player: Player, loc: Location): Boolean {
        if (!isManagedWorld(loc)) return true
        if (player.hasPermission("voidrp.skyblock.admin")) return true
        val island = manager.getIslandAt(loc.blockX, loc.blockZ) ?: return false
        return island.isMember(player.uniqueId)
    }

    @EventHandler
    fun onJoin(e: PlayerJoinEvent) {
        val player = e.player
        val island = manager.getIsland(player.uniqueId)
        if (island != null) {
            if (island.ownerUuid == player.uniqueId.toString()) {
                island.ownerName = player.name
            } else {
                island.members[player.uniqueId.toString()] = player.name
            }
        }
        // First-time or island-less players spawn cleanly on the SkyBlock hub and get the mode picker automatically
        if (island == null) {
            player.teleport(manager.world.spawnLocation)
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (!player.isOnline) return@Runnable
                if (manager.getIsland(player.uniqueId) != null) return@Runnable
                player.showTitle(
                    net.kyori.adventure.title.Title.title(
                        Component.text("VoidRP: SkyBlock", NamedTextColor.GREEN, TextDecoration.BOLD),
                        Component.text("Выбери режим: OneBlock или Классический SkyBlock", NamedTextColor.GRAY),
                    ),
                )
                player.sendMessage(
                    Component.text("★ Добро пожаловать на VoidRP: SkyBlock!\n", NamedTextColor.GOLD, TextDecoration.BOLD)
                        .append(
                            Component.text("[★ Создать остров] ", NamedTextColor.GREEN, TextDecoration.BOLD)
                                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/is")),
                        )
                        .append(
                            Component.text("[⛃ Магазин] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/shop")),
                        )
                        .append(
                            Component.text("[🏆 Топ островов]", NamedTextColor.AQUA, TextDecoration.BOLD)
                                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/is top")),
                        ),
                )
                gui.openCreateMenu(player)
            }, 25L)
        } else if (!player.hasPlayedBefore() || !isManagedWorld(player.location)) {
            manager.teleportHome(player, island)
        }
    }

    /** Custom SkyBlock Void Nether portal routing — never lets players escape to vanilla world/world_nether! */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onPortal(e: PlayerPortalEvent) {
        val player = e.player
        val from = e.from

        if (e.cause == PlayerTeleportEvent.TeleportCause.END_PORTAL) {
            e.isCancelled = true
            player.sendActionBar(Component.text("✦ Портал в Энд на SkyBlock пока закрыт!", NamedTextColor.LIGHT_PURPLE))
            return
        }
        if (e.cause != PlayerTeleportEvent.TeleportCause.NETHER_PORTAL) return

        e.isCancelled = true
        val now = System.currentTimeMillis()
        val cd = portalCooldown[player.uniqueId] ?: 0L
        if (now < cd) return
        portalCooldown[player.uniqueId] = now + 2500L

        if (isSkyblockWorld(from)) {
            val island = manager.getIslandAt(from.blockX, from.blockZ) ?: manager.getIsland(player.uniqueId)
            if (island == null) {
                player.sendMessage(Component.text("Создай остров (/is), чтобы отправиться в Ад SkyBlock!", NamedTextColor.RED))
                return
            }
            val created = manager.ensureNetherIsland(island)
            val dest = manager.netherHomeLocation(island)
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (!player.isOnline) return@Runnable
                player.fallDistance = 0f
                player.teleport(dest)
                player.playSound(dest, Sound.BLOCK_PORTAL_TRAVEL, 0.55f, 1.0f)
                if (created) {
                    player.sendMessage(
                        Component.text("🔥 ", NamedTextColor.GOLD)
                            .append(Component.text("Создан ваш личный Незер-остров SkyBlock! ", NamedTextColor.YELLOW, TextDecoration.BOLD))
                            .append(Component.text("Загляни в сундук и возвращайся через обратный портал или /is home.", NamedTextColor.GRAY)),
                    )
                } else {
                    player.sendActionBar(Component.text("🔥 Незер-остров SkyBlock · вернуться: портал или /is home", NamedTextColor.GOLD))
                }
            })
        } else {
            // Returning from skyblock_nether (or any vanilla world_nether) -> ALWAYS return to SkyBlock island!
            val island = manager.getIslandAt(from.blockX, from.blockZ) ?: manager.getIsland(player.uniqueId)
            Bukkit.getScheduler().runTask(plugin, Runnable {
                if (!player.isOnline) return@Runnable
                if (island != null) {
                    manager.teleportHome(player, island)
                } else {
                    player.fallDistance = 0f
                    player.teleport(manager.world.spawnLocation)
                }
                player.playSound(player.location, Sound.BLOCK_PORTAL_TRAVEL, 0.55f, 1.2f)
                player.sendActionBar(Component.text("✦ Вы вернулись на свой остров SkyBlock!", NamedTextColor.GREEN))
            })
        }
    }

    /** Guarantee every newly loaded chunk in skyblock_nether is 100% pure void (clears Paper 26.4 vanilla Nether roof/terrain). */
    @EventHandler(priority = EventPriority.HIGHEST)
    fun onNetherChunkLoad(e: org.bukkit.event.world.ChunkLoadEvent) {
        if (e.world.uid == manager.netherWorld.uid) {
            manager.clearNetherChunkIfVanilla(e.chunk)
        }
    }

    /** Safety net: never allow non-admin players to stay in vanilla overworld / world_nether / world_the_end. */
    @EventHandler
    fun onWorldChange(e: PlayerChangedWorldEvent) {
        val player = e.player
        if (isManagedWorld(player.location)) return
        if (player.hasPermission("voidrp.skyblock.admin")) return
        val island = manager.getIsland(player.uniqueId)
        Bukkit.getScheduler().runTask(plugin, Runnable {
            if (!player.isOnline || isManagedWorld(player.location)) return@Runnable
            if (island != null) {
                manager.teleportHome(player, island)
            } else {
                player.teleport(manager.world.spawnLocation)
            }
            player.sendMessage(Component.text("✦ Вы возвращены в мир SkyBlock!", NamedTextColor.AQUA))
        })
    }

    @EventHandler
    fun onQuit(e: PlayerQuitEvent) {
        bossBars.remove(e.player.uniqueId)?.let { e.player.hideBossBar(it) }
        inPvpZone.remove(e.player.uniqueId)
        backendSync.flushAsync()
    }

    @EventHandler
    fun onDeath(e: org.bukkit.event.entity.PlayerDeathEvent) {
        val victim = e.entity
        backendSync.addDeath(victim.uniqueId, victim.name)
        val killer = victim.killer
        if (killer != null && killer.uniqueId != victim.uniqueId) {
            backendSync.addPvpKill(killer.uniqueId, killer.name)
        }
    }

    @EventHandler
    fun onEntityDeath(e: org.bukkit.event.entity.EntityDeathEvent) {
        if (e.entity is Player) return
        val killer = e.entity.killer ?: return
        backendSync.addMobKill(killer.uniqueId, killer.name)
        quests.addProgress(killer, QuestType.KILL_MOBS, 1L)
    }

    @EventHandler
    fun onRespawn(e: PlayerRespawnEvent) {
        val island = manager.getIsland(e.player.uniqueId)
        e.respawnLocation = if (island != null) manager.homeLocation(island) else manager.world.spawnLocation
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onBreak(e: BlockBreakEvent) {
        val block = e.block
        if (!isManagedWorld(block.location)) return
        val player = e.player
        val island = manager.getIslandAt(block.x, block.z)
        if (island == null || (!island.isMember(player.uniqueId) && !player.hasPermission("voidrp.skyblock.admin"))) {
            e.isCancelled = true
            player.sendActionBar(Component.text("Вы не можете ломать блоки за пределами своего острова", NamedTextColor.RED))
            return
        }
        backendSync.addBlockBroken(player.uniqueId, player.name)
        quests.addProgress(player, QuestType.BREAK_BLOCKS, 1L)
        if ((isSkyblockWorld(block.location) && island.isOneBlockCore(block.x, block.y, block.z)) || block.type.name.endsWith("_ORE") || block.type == Material.ANCIENT_DEBRIS) {
            quests.addProgress(player, QuestType.MINE_SPECIAL, 1L)
        }

        // OneBlock core handling (main SkyBlock world only)
        if (isSkyblockWorld(block.location) && island.isOneBlockCore(block.x, block.y, block.z)) {
            val drops = block.getDrops(player.inventory.itemInMainHand, player)
            e.isDropItems = false
            val dropLoc = block.location.add(0.5, 1.15, 0.5)
            for (item in drops) {
                block.world.dropItem(dropLoc, item).velocity = org.bukkit.util.Vector(0.0, 0.14, 0.0)
            }

            island.blocksBroken += 1L
            val (newPhaseIdx, phase) = OneBlockPhases.phaseFor(island.blocksBroken)
            val leveledUp = newPhaseIdx > island.phaseIndex
            if (leveledUp) {
                island.phaseIndex = newPhaseIdx
                val reward = 250L * newPhaseIdx
                economy.deposit(player.uniqueId, reward)
                player.sendMessage(
                    Component.text("★ ", NamedTextColor.GOLD)
                        .append(Component.text("Новая фаза OneBlock: ", NamedTextColor.YELLOW))
                        .append(Component.text(phase.title, NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD))
                        .append(Component.text(" (+${economy.format(reward)})", NamedTextColor.GREEN)),
                )
                player.playSound(player.location, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.15f)
                block.world.spawnParticle(Particle.TOTEM_OF_UNDYING, dropLoc, 30, 0.5, 0.6, 0.5, 0.15)
                val isName = island.customName?.takeIf { it.isNotBlank() } ?: "Остров ${island.ownerName}"
                plugin.eventFeed.publish(
                    type = "phase",
                    title = "★ Новая фаза OneBlock!",
                    text = "Игрок ${player.name} ($isName) открыл фазу «${phase.title}» (${island.blocksBroken} блоков).",
                    colorHex = 0xA855F7,
                )
            }

            updateOneBlockBossBar(player, island, newPhaseIdx, phase)

            // Respawn next block on the very next tick so the player never falls through
            val chestChanceBoost = 1.0 + (island.upgrades.oreLevel - 1) * 0.25
            Bukkit.getScheduler().runTask(plugin, Runnable {
                val roll = Random.nextDouble()
                if (roll < phase.chestChance * chestChanceBoost) {
                    block.setType(Material.CHEST, false)
                    val chest = block.state as? Chest
                    if (chest != null) {
                        for (loot in phase.generateChestLoot()) {
                            chest.blockInventory.addItem(loot)
                        }
                    }
                    block.world.spawnParticle(Particle.HAPPY_VILLAGER, dropLoc, 16, 0.4, 0.4, 0.4, 0.05)
                    player.playSound(dropLoc, Sound.BLOCK_CHEST_OPEN, 0.8f, 1.3f)
                    player.sendActionBar(Component.text("✦ Сундук-сюрприз!", NamedTextColor.GOLD))
                } else {
                    val mat = phase.pickBlock()
                    // physics=false keeps gravity blocks (sand/gravel) suspended at the core.
                    block.setType(mat, false)
                    if (mat.hasGravity()) {
                        // Re-assert one more tick later in case another plugin triggers physics.
                        Bukkit.getScheduler().runTask(plugin, Runnable {
                            if (block.type.isAir) block.setType(mat, false)
                        })
                    }
                    if (Random.nextDouble() < phase.mobChance && phase.mobs.isNotEmpty()) {
                        val mobType = phase.mobs[Random.nextInt(phase.mobs.size)]
                        block.world.spawnEntity(block.location.add(0.5, 1.2, 0.5), mobType)
                    }
                }
            })
        }
    }

    private fun updateOneBlockBossBar(player: Player, island: Island, phaseIdx: Int, phase: OneBlockPhase) {
        val next = OneBlockPhases.nextPhase(phaseIdx)
        val progress = if (next == null) {
            1.0f
        } else {
            val span = (next.requiredBlocks - phase.requiredBlocks).coerceAtLeast(1L)
            val done = (island.blocksBroken - phase.requiredBlocks).coerceIn(0L, span)
            (done.toDouble() / span.toDouble()).toFloat()
        }
        val titleText = if (next == null) {
            "OneBlock · ${phase.title} · Блоков: ${island.blocksBroken}"
        } else {
            "OneBlock · ${phase.title} (${island.blocksBroken}/${next.requiredBlocks})"
        }

        val bar = bossBars.computeIfAbsent(player.uniqueId) {
            val b = BossBar.bossBar(Component.text(titleText, NamedTextColor.WHITE), progress, phase.barColor, BossBar.Overlay.NOTCHED_10)
            player.showBossBar(b)
            b
        }
        bar.name(Component.text(titleText, NamedTextColor.WHITE))
        bar.color(phase.barColor)
        bar.progress(progress.coerceIn(0f, 1f))
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onPlace(e: BlockPlaceEvent) {
        if (!canModify(e.player, e.block.location)) {
            e.isCancelled = true
            e.player.sendActionBar(Component.text("Вы не можете строить здесь", NamedTextColor.RED))
            return
        }
        backendSync.addBlockPlaced(e.player.uniqueId, e.player.name)
        quests.addProgress(e.player, QuestType.PLACE_BLOCKS, 1L)
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onInteract(e: PlayerInteractEvent) {
        val block = e.clickedBlock ?: return
        if (!isManagedWorld(block.location)) return
        // Allow public utility stations on spawn hub
        if (isSpawnHub(block.location) && block.type in setOf(Material.CRAFTING_TABLE, Material.ENDER_CHEST, Material.ANVIL, Material.CHIPPED_ANVIL, Material.DAMAGED_ANVIL)) {
            return
        }
        if (!canModify(e.player, block.location)) {
            val isl = manager.getIslandAt(block.x, block.z)
            val gp = isl?.guestPerms
            val matName = block.type.name
            val isDoorOrBtn = matName.endsWith("_DOOR") || matName.endsWith("_TRAPDOOR") || matName.endsWith("_GATE") || matName.endsWith("_BUTTON") || block.type == Material.LEVER
            val isContainer = block.state is org.bukkit.inventory.InventoryHolder
            if (gp != null && ((isDoorOrBtn && gp.useDoorsButtons) || (isContainer && gp.openContainers))) {
                return
            }
            e.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true)
    fun onSpawnMob(e: org.bukkit.event.entity.CreatureSpawnEvent) {
        if (e.entity is org.bukkit.entity.Monster && isSpawnHub(e.location)) {
            e.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true)
    fun onSpawnDamage(e: org.bukkit.event.entity.EntityDamageEvent) {
        val player = e.entity as? Player ?: return
        if (isSpawnHub(player.location)) {
            e.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true)
    fun onSpawnHunger(e: org.bukkit.event.entity.FoodLevelChangeEvent) {
        val player = e.entity as? Player ?: return
        if (isSpawnHub(player.location) && e.foodLevel < player.foodLevel) {
            e.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onDamage(e: EntityDamageByEntityEvent) {
        val damager = e.damager as? Player ?: return
        if (!isManagedWorld(e.entity.location)) return
        if (e.entity is Player) {
            val victim = e.entity as Player
            val island = manager.getIslandAt(victim.location.blockX, victim.location.blockZ)
            val zone = island?.pvpZone
            val allowed = zone != null && zone.enabled &&
                zone.contains(victim.location.blockX, victim.location.blockY, victim.location.blockZ) &&
                zone.contains(damager.location.blockX, damager.location.blockY, damager.location.blockZ)
            if (!allowed) {
                e.isCancelled = true
            }
            return
        }
        if (!canModify(damager, e.entity.location)) {
            val isl = manager.getIslandAt(e.entity.location.blockX, e.entity.location.blockZ)
            if (isl?.guestPerms?.damageMobs == true) return
            e.isCancelled = true
        }
    }

    /** Bonus crop growth chance from /is upgrade (growthLevel). */
    @EventHandler(ignoreCancelled = true)
    fun onCropGrow(e: org.bukkit.event.block.BlockGrowEvent) {
        if (!isSkyblockWorld(e.block.location)) return
        val island = manager.getIslandAt(e.block.x, e.block.z) ?: return
        val bonusLevel = island.upgrades.growthLevel - 1
        if (bonusLevel <= 0) return
        if (Random.nextDouble() >= bonusLevel * 0.20) return
        val data = e.newState.blockData
        if (data is org.bukkit.block.data.Ageable && data.age < data.maximumAge) {
            data.age = minOf(data.maximumAge, data.age + 1)
            e.newState.blockData = data
        }
    }

    /** Upgradeable cobblestone ore generator for Classic SkyBlock (scales with island level + oreLevel upgrade). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onBlockForm(e: BlockFormEvent) {
        if (e.newState.type != Material.COBBLESTONE) return
        if (!isSkyblockWorld(e.block.location)) return
        val island = manager.getIslandAt(e.block.x, e.block.z) ?: return
        if (island.mode != IslandMode.CLASSIC) return

        val oreBoost = if (plugin.happyHour.isOreBoostActive()) 0.10 else 0.0
        val upgradeBoost = (island.upgrades.oreLevel - 1) * 0.025 + oreBoost
        val bonus = (island.level.coerceAtMost(500L) / 500.0) * 0.14 + upgradeBoost
        val roll = Random.nextDouble()
        val ore: Material? = when {
            island.upgrades.oreLevel >= 15 && roll < 0.008 + bonus * 0.03 -> Material.DIAMOND_BLOCK
            island.upgrades.oreLevel >= 10 && roll < 0.015 + bonus * 0.05 -> Material.ANCIENT_DEBRIS
            roll < 0.004 + bonus * 0.04 -> Material.ANCIENT_DEBRIS
            roll < 0.018 + bonus * 0.14 -> Material.DIAMOND_ORE
            roll < 0.032 + bonus * 0.22 -> Material.EMERALD_ORE
            roll < 0.060 + bonus * 0.30 -> Material.GOLD_ORE
            roll < 0.095 + bonus * 0.40 -> Material.REDSTONE_ORE
            roll < 0.130 + bonus * 0.48 -> Material.LAPIS_ORE
            roll < 0.210 + bonus * 0.65 -> Material.IRON_ORE
            roll < 0.260 + bonus * 0.75 -> Material.COPPER_ORE
            roll < 0.340 + bonus * 0.85 -> Material.COAL_ORE
            else -> null
        }
        if (ore != null) {
            e.newState.type = ore
            e.block.world.spawnParticle(Particle.END_ROD, e.block.location.add(0.5, 0.8, 0.5), 4, 0.2, 0.2, 0.2, 0.01)
        }
    }

    /** Magnet (auto-pickup) & Auto-smelt (level 5) island upgrade. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    fun onBlockDropItem(e: org.bukkit.event.block.BlockDropItemEvent) {
        if (!isSkyblockWorld(e.block.location)) return
        val island = manager.getIslandAt(e.block.x, e.block.z) ?: return
        if (!island.isMember(e.player.uniqueId)) return
        val magnet = island.upgrades.safeMagnet()
        if (magnet <= 0) return
        if (magnet < 4 && Random.nextDouble() >= magnet * 0.25) return

        val autoSmelt = magnet >= 5
        val iter = e.items.iterator()
        while (iter.hasNext()) {
            val itemEntity = iter.next()
            var stack = itemEntity.itemStack
            if (autoSmelt) {
                val smelted = when (stack.type) {
                    Material.RAW_IRON -> Material.IRON_INGOT
                    Material.RAW_GOLD -> Material.GOLD_INGOT
                    Material.RAW_COPPER -> Material.COPPER_INGOT
                    Material.ANCIENT_DEBRIS -> Material.NETHERITE_SCRAP
                    Material.COBBLESTONE -> Material.STONE
                    Material.SAND -> Material.GLASS
                    else -> null
                }
                if (smelted != null) stack = org.bukkit.inventory.ItemStack(smelted, stack.amount)
            }
            val leftover = e.player.inventory.addItem(stack)
            if (leftover.isEmpty()) {
                iter.remove()
            } else {
                itemEntity.itemStack = leftover.values.first()
            }
        }
    }

    /** Void rescue + PvP zone enter/exit notifications (works in both SkyBlock & SkyBlock Nether). */
    @EventHandler(ignoreCancelled = true)
    fun onMove(e: PlayerMoveEvent) {
        val to = e.to
        if (!isManagedWorld(to)) return
        val player = e.player

        // PvP zone boundary notification (main world)
        if (isSkyblockWorld(to) && (e.from.blockX != to.blockX || e.from.blockY != to.blockY || e.from.blockZ != to.blockZ)) {
            val isl = manager.getIslandAt(to.blockX, to.blockZ)
            val zone = isl?.pvpZone
            val inside = zone != null && zone.enabled && zone.contains(to.blockX, to.blockY, to.blockZ)
            if (inside && inPvpZone.add(player.uniqueId)) {
                player.sendActionBar(Component.text("⚔ Вы вошли в PvP-зону острова!", NamedTextColor.RED, TextDecoration.BOLD))
                player.playSound(player.location, Sound.ITEM_TRIDENT_RETURN, 0.6f, 0.9f)
            } else if (!inside && inPvpZone.remove(player.uniqueId)) {
                player.sendActionBar(Component.text("✦ Вы вышли из PvP-зоны", NamedTextColor.GREEN))
            }
        }

        if (!plugin.config.getBoolean("void-rescue", true)) return
        // Inside Stratosphere (Tower 2 starts at Y=-50), SkyParkourManager handles checkpoint/spawn fall rescue!
        if (isSpawnHub(to) && to.blockZ <= -78) {
            if (to.y < -58.0) {
                player.fallDistance = 0f
                player.teleport(manager.world.spawnLocation)
            }
            return
        }
        if (to.y >= 10.0) return

        // If player fell inside the Spawn / Mega-Parkour zone, always rescue to /spawn instead of their island!
        if (isSpawnHub(to)) {
            player.fallDistance = 0f
            player.teleport(manager.world.spawnLocation)
            player.playSound(player.location, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f)
            player.sendActionBar(Component.text("✦ Возврат на /spawn", NamedTextColor.AQUA))
            return
        }

        val island = manager.getIsland(player.uniqueId)
        if (island != null) {
            manager.teleportHome(player, island)
        } else {
            player.fallDistance = 0f
            player.teleport(manager.world.spawnLocation)
        }
        player.playSound(player.location, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f)
        player.sendActionBar(Component.text("✦ Вы спасены из бездны", NamedTextColor.AQUA))
    }
}
