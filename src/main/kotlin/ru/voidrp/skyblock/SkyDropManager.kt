package ru.voidrp.skyblock

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.block.Chest
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack
import kotlin.random.Random

/**
 * Hourly SkyDrop mini-event on the spawn hub: spawns a glowing treasure chest
 * with rare loot + coin bonus for the first player to open it!
 */
class SkyDropManager(
    private val plugin: VoidRpSkyblockPlugin,
    private val manager: IslandManager,
    private val economy: EconomyManager,
) : Listener {
    private var active = false
    private var firstOpenerClaimed = false
    private val dropX = 0
    private val dropY get() = plugin.config.getInt("island-y", 100) + 1
    private val dropZ = 3

    private val lootPool = listOf(
        Material.DIAMOND to 2..5,
        Material.EMERALD to 3..7,
        Material.NETHERITE_SCRAP to 1..2,
        Material.EXPERIENCE_BOTTLE to 8..16,
        Material.GOLDEN_APPLE to 2..4,
        Material.NAME_TAG to 1..2,
        Material.ENDER_PEARL to 4..8,
        Material.BLAZE_ROD to 2..5,
        Material.IRON_BLOCK to 1..3,
        Material.GOLD_BLOCK to 1..2,
    )

    fun startScheduler() {
        // Every 60 minutes (72000 ticks), only if at least 1 player is online
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            if (Bukkit.getOnlinePlayers().isNotEmpty()) {
                spawnSkyDrop()
            }
        }, 72000L, 72000L)
    }

    fun spawnSkyDrop() {
        val world = manager.world
        val block = world.getBlockAt(dropX, dropY, dropZ)
        block.type = Material.CHEST
        val chest = block.state as? Chest
        if (chest != null) {
            chest.blockInventory.clear()
            repeat(5) {
                val (mat, range) = lootPool[Random.nextInt(lootPool.size)]
                chest.blockInventory.addItem(ItemStack(mat, Random.nextInt(range.first, range.last + 1)))
            }
        }
        active = true
        firstOpenerClaimed = false

        val loc = Location(world, dropX + 0.5, dropY + 0.8, dropZ + 0.5)
        world.spawnParticle(Particle.TOTEM_OF_UNDYING, loc, 60, 0.8, 1.0, 0.8, 0.2)
        world.playSound(loc, Sound.BLOCK_BEACON_ACTIVATE, 1.2f, 1.1f)

        Bukkit.broadcast(
            Component.text("★ НЕБЕСНЫЙ СУНДУК ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("упал на спавне (/spawn)! Первый открывший получит лут и ", NamedTextColor.YELLOW))
                .append(Component.text("+500 ⛃", NamedTextColor.GREEN, TextDecoration.BOLD)),
        )

        // Despawn after 5 minutes if left over
        Bukkit.getScheduler().runTaskLater(plugin, Runnable {
            if (active && block.type == Material.CHEST) {
                (block.state as? Chest)?.blockInventory?.clear()
                block.type = Material.AIR
                active = false
            }
        }, 6000L)
    }

    @EventHandler
    fun onOpen(e: PlayerInteractEvent) {
        if (!active) return
        val b = e.clickedBlock ?: return
        if (b.world.uid != manager.world.uid) return
        if (b.x != dropX || b.y != dropY || b.z != dropZ || b.type != Material.CHEST) return

        // Allow opening even inside spawn hub protection!
        e.isCancelled = false
        if (!firstOpenerClaimed) {
            firstOpenerClaimed = true
            economy.deposit(e.player.uniqueId, 500L)
            economy.save()
            e.player.playSound(e.player.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f)
            Bukkit.broadcast(
                Component.text("✦ ${e.player.name} ", NamedTextColor.AQUA, TextDecoration.BOLD)
                    .append(Component.text("первым открыл Небесный сундук и получил +500 ⛃!", NamedTextColor.GOLD)),
            )
        }
    }
}
