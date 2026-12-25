package ru.voidrp.skyblock

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Display
import org.bukkit.entity.EntityType
import org.bukkit.entity.TextDisplay
import org.bukkit.generator.ChunkGenerator
import java.util.Random

/**
 * Pure Paper API void chunk generator & spawn hub builder — zero NMS.
 */
class VoidChunkGenerator : ChunkGenerator() {
    override fun shouldGenerateNoise(): Boolean = false
    override fun shouldGenerateSurface(): Boolean = false
    override fun shouldGenerateBedrock(): Boolean = false
    override fun shouldGenerateCaves(): Boolean = false
    override fun shouldGenerateDecorations(): Boolean = false
    override fun shouldGenerateMobs(): Boolean = false
    override fun shouldGenerateStructures(): Boolean = false

    override fun generateNoise(worldInfo: org.bukkit.generator.WorldInfo, random: Random, chunkX: Int, chunkZ: Int, chunkData: ChunkData) {
        chunkData.setRegion(0, chunkData.minHeight, 0, 16, chunkData.maxHeight, 16, Material.AIR)
    }

    override fun generateSurface(worldInfo: org.bukkit.generator.WorldInfo, random: Random, chunkX: Int, chunkZ: Int, chunkData: ChunkData) {
        chunkData.setRegion(0, chunkData.minHeight, 0, 16, chunkData.maxHeight, 16, Material.AIR)
    }

    override fun generateBedrock(worldInfo: org.bukkit.generator.WorldInfo, random: Random, chunkX: Int, chunkZ: Int, chunkData: ChunkData) {
        chunkData.setRegion(0, chunkData.minHeight, 0, 16, chunkData.maxHeight, 16, Material.AIR)
    }

    override fun generateCaves(worldInfo: org.bukkit.generator.WorldInfo, random: Random, chunkX: Int, chunkZ: Int, chunkData: ChunkData) {}

    override fun getFixedSpawnLocation(world: World, random: Random): Location {
        return Location(world, 0.5, 101.0, 0.5, 0f, 0f)
    }

    companion object {
        private const val HOLO_TAG = "voidrp_skyblock_holo"
        private const val TOP_HOLO_TAG = "voidrp_skyblock_top_holo"

        fun updateTopHologram(world: World, topIslands: List<Island>, y: Int = 100) {
            val holoLoc = Location(world, -3.5, y + 3.2, -1.5)
            val chunk = holoLoc.chunk
            chunk.load()
            val display = chunk.entities.firstOrNull { it.scoreboardTags.contains(TOP_HOLO_TAG) } as? TextDisplay
                ?: (world.spawnEntity(holoLoc, EntityType.TEXT_DISPLAY) as TextDisplay).also { d ->
                    d.addScoreboardTag(TOP_HOLO_TAG)
                    d.billboard = Display.Billboard.CENTER
                    d.isShadowed = true
                    d.backgroundColor = Color.fromARGB(165, 10, 14, 24)
                    d.lineWidth = 260
                }
            var comp: Component = Component.text("🏆 Топ-5 островов VoidRP\n", NamedTextColor.GOLD, TextDecoration.BOLD)
            if (topIslands.isEmpty()) {
                comp = comp.append(Component.text("Пока нет островов — стань первым!", NamedTextColor.GRAY))
            } else {
                topIslands.take(5).forEachIndexed { idx, isl ->
                    val teamTag = if (isl.members.isNotEmpty()) " (+${isl.members.size})" else ""
                    val cname = isl.customName.orEmpty()
                    val title = if (cname.isNotBlank()) "$cname · ${isl.ownerName}$teamTag" else "${isl.ownerName}$teamTag"
                    comp = comp
                        .append(Component.text("#${idx + 1} ", NamedTextColor.YELLOW))
                        .append(Component.text(title, NamedTextColor.WHITE))
                        .append(Component.text(" · Ур. ${isl.level}", NamedTextColor.AQUA))
                    if (idx < minOf(4, topIslands.size - 1)) comp = comp.append(Component.text("\n"))
                }
            }
            display.text(comp)
        }

        /** Builds a compact obsidian-and-emerald hub platform at (0, y, 0) + utilities + TextDisplay hologram. */
        fun ensureSpawnPlatform(world: World, y: Int = 100) {
            val center = world.getBlockAt(0, y, 0)
            if (center.type == Material.AIR) {
                for (dx in -5..5) {
                    for (dz in -5..5) {
                        val dist2 = dx * dx + dz * dz
                        if (dist2 > 29) continue
                        val mat = when {
                            dx == 0 && dz == 0 -> Material.EMERALD_BLOCK
                            dist2 >= 21 -> Material.POLISHED_BLACKSTONE_BRICKS
                            (dx + dz) % 2 == 0 -> Material.DEEPSLATE_TILES
                            else -> Material.POLISHED_DEEPSLATE
                        }
                        world.getBlockAt(dx, y, dz).type = mat
                    }
                }
                for (sx in listOf(-4, 4)) {
                    for (sz in listOf(-4, 4)) {
                        world.getBlockAt(sx, y + 1, sz).type = Material.POLISHED_BLACKSTONE_WALL
                        world.getBlockAt(sx, y + 2, sz).type = Material.SOUL_LANTERN
                    }
                }
            }

            // Public utility stations on spawn
            if (world.getBlockAt(-2, y + 1, -3).type == Material.AIR) {
                world.getBlockAt(-2, y + 1, -3).type = Material.CRAFTING_TABLE
            }
            if (world.getBlockAt(0, y + 1, -3).type == Material.AIR) {
                world.getBlockAt(0, y + 1, -3).type = Material.ANVIL
            }
            if (world.getBlockAt(2, y + 1, -3).type == Material.AIR) {
                world.getBlockAt(2, y + 1, -3).type = Material.ENDER_CHEST
            }

            world.setSpawnLocation(0, y + 1, 0)

            // Native Paper TextDisplay hologram (deduplicated by scoreboard tag)
            val holoLoc = Location(world, 0.5, y + 3.2, -2.5)
            val chunk = holoLoc.chunk
            chunk.load()
            val exists = chunk.entities.any { it.scoreboardTags.contains(HOLO_TAG) }
            if (!exists) {
                val display = world.spawnEntity(holoLoc, EntityType.TEXT_DISPLAY) as TextDisplay
                display.addScoreboardTag(HOLO_TAG)
                display.billboard = Display.Billboard.CENTER
                display.isShadowed = true
                display.backgroundColor = Color.fromARGB(165, 10, 14, 24)
                display.lineWidth = 260
                display.text(
                    Component.text("✦ VoidRP: SkyBlock & OneBlock ✦\n", NamedTextColor.GREEN, TextDecoration.BOLD)
                        .append(Component.text("/is", NamedTextColor.AQUA, TextDecoration.BOLD))
                        .append(Component.text(" — создать и управлять островом\n", NamedTextColor.GRAY))
                        .append(Component.text("/shop · /sellall", NamedTextColor.GOLD, TextDecoration.BOLD))
                        .append(Component.text(" — магазин и скупка\n", NamedTextColor.GRAY))
                        .append(Component.text("/is upgrade", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD))
                        .append(Component.text(" — прокачка острова\n", NamedTextColor.GRAY))
                        .append(Component.text("/is pvp · /is top", NamedTextColor.YELLOW, TextDecoration.BOLD))
                        .append(Component.text(" — PvP-арена и рейтинг", NamedTextColor.GRAY)),
                )
            }
        }
    }
}
