package ru.voidrp.skyblock

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.FireworkEffect
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.block.BlockFace
import org.bukkit.block.data.Bisected
import org.bukkit.block.data.Directional
import org.bukkit.block.data.type.TrapDoor
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Display
import org.bukkit.entity.EntityType
import org.bukkit.entity.Firework
import org.bukkit.entity.Player
import org.bukkit.entity.TextDisplay
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Transformation
import org.bukkit.util.Vector
import org.joml.AxisAngle4f
import org.joml.Vector3f
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

enum class StepStyle {
    NORMAL,
    FENCE_RAIL,      // Narrow fence / iron bars / end rod railing
    LADDER_PILLAR,   // 3-block vertical pillar with ladders on all 4 sides
    SLIME_BOUNCE,    // Slime trampoline pad (+3..4 blocks up)
    TRAPDOOR_SHELF,  // Hanging iron chain + top trapdoor shelf
    ICE_RUNWAY,      // 3-block blue-ice sprint runway
    MINI_ARCH,       // Floating 3D Only-Up decorative arch
    // MEGA-HARD STRATOSPHERE OBSTACLES (Tower 2: 315m -> 680m!)
    HARD_NEO,        // Wall-wrap neo jump around a blocking obsidian pillar
    HARD_HEADHITTER, // Low-ceiling headhitter jump (block at Y+3)
    HARD_END_ROD,    // Single tiny End Rod / Glass Pane precision landing
    HARD_ICE_4BLOCK, // Slippery blue ice long jump across 4-block gap
    HARD_LADDER_HOP, // Tall 4-block ladder tower with iron-bar rim
    HARD_SLIME_RING, // Slime catapult shooting through an obsidian sky ring
    CHECKPOINT,
    PORTAL_TO_STRAT, // Top of Tower 1 (Y=315) -> teleports seamlessly to Stratosphere Tower 2 (Y=-50)!
    FINISH,          // Top of Stratosphere Tower 2 (680m!)
}

data class ParkourStep(
    val x: Int,
    val y: Int,
    val z: Int,
    val mat: Material,
    val zoneName: String,
    val style: StepStyle,
    val tower: Int = 1, // 1 = Earth->Sky (101..315m), 2 = Mega-Hard Stratosphere (315..680m)
    val checkpointIndex: Int = 0, // 1..10 Tower 1, 11..15 Tower 2, 16=Portal, 17=Grand Finish
)

data class ParkourRecord(
    val playerName: String,
    val bestMs: Long,
)

/**
 * Colossal 2-Stage "ONLY UP!" SkyBlock Mega-Parkour breaking past Minecraft's 319 height limit!
 * - Stage 1 (Tower 1 at Z=0, Y=101..315 -> 101m..315m): 7 themed biomes, 10 checkpoints.
 * - Stage 2 (Mega-Hard Stratosphere Tower 2 at Z=-150, Y=-50..315 -> 315m..680m!):
 *   Neo wall-wraps, headhitters, single End-Rod precision jumps, 4-block ice sprints,
 *   tall ladder hops, slime ring catapults, 5 hardcore checkpoints (11..15), and
 *   Grand Universe Throne Finish (+500,000 coins + 5 Diamond Blocks + Netherite Ingot + 2 Totems)!
 */
class SkyParkourManager(
    private val plugin: VoidRpSkyblockPlugin,
    private val world: World,
    private val economy: EconomyManager,
) : Listener, CommandExecutor, TabCompleter {

    companion object {
        private const val HOLO_TAG = "voidrp_sky_parkour_holo"
        private const val REWARD_COOLDOWN_MS = 24L * 3600L * 1000L
        private const val STRAT_CENTER_X = 0
        private const val STRAT_CENTER_Z = -150
        private const val STRAT_START_Y = -50
    }

    private data class RunState(
        val startedAt: Long,
        var checkpoint: Int = 0, // 0..15
        var tower: Int = 1,
        var lastCheckLoc: Location,
    )

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val recordsFile = File(plugin.dataFolder, "parkour_records.json")
    private val records = ConcurrentHashMap<String, ParkourRecord>()
    private val activeRuns = ConcurrentHashMap<UUID, RunState>()
    private val rewardCooldowns = ConcurrentHashMap<UUID, Long>()
    private val stage1RewardCd = ConcurrentHashMap<UUID, Long>()
    private val finishTriggerCd = ConcurrentHashMap<UUID, Long>()
    private val slimeBounceCd = ConcurrentHashMap<UUID, Long>()
    private val slimePads = ConcurrentHashMap.newKeySet<String>()
    private val megaSlimePads = ConcurrentHashMap.newKeySet<String>()

    val steps: List<ParkourStep> = generateTwoStageCourse(plugin.config.getInt("island-y", 100))

    val startLocation: Location
        get() = Location(world, 0.5, (plugin.config.getInt("island-y", 100) + 1).toDouble(), 7.5, 0f, 0f)

    val stratStartLocation: Location
        get() = Location(world, STRAT_CENTER_X + 0.5, (STRAT_START_Y + 1).toDouble(), STRAT_CENTER_Z + 0.5, 0f, 0f)

    fun isInParkourBounds(loc: Location): Boolean {
        if (loc.world?.uid != world.uid) return false
        return kotlin.math.abs(loc.blockX) <= 72 && loc.blockZ in -222..72
    }

    fun isInStratosphere(loc: Location): Boolean {
        return loc.world?.uid == world.uid && kotlin.math.abs(loc.blockX) <= 72 && loc.blockZ <= -78
    }

    fun load() {
        if (!recordsFile.exists()) return
        runCatching {
            val type = object : TypeToken<Map<String, ParkourRecord>>() {}.type
            val loaded: Map<String, ParkourRecord>? = gson.fromJson(recordsFile.readText(Charsets.UTF_8), type)
            if (loaded != null) {
                records.clear()
                records.putAll(loaded)
            }
        }
    }

    @Synchronized
    fun save() {
        runCatching {
            plugin.dataFolder.mkdirs()
            recordsFile.writeText(gson.toJson(records), Charsets.UTF_8)
        }
    }

    private fun generateTwoStageCourse(baseY: Int): List<ParkourStep> {
        val list = mutableListOf<ParkourStep>()

        // ── STAGE 1: TOWER 1 (Z = 0, Y = 101 -> 313, Checkpoints 1..10 + Stratosphere Portal!) ──
        var angle = Math.PI / 2.0
        var curY = baseY
        var idx = 0
        while (curY < 312 && idx < 175) {
            idx++
            val progress = ((curY - baseY) / 212.0).coerceIn(0.0, 1.0)
            val r = 10.0 + 27.0 * sin(progress * Math.PI * 0.80)
            val nextCp = list.count { it.tower == 1 && it.checkpointIndex in 1..10 } + 1
            val isCp = nextCp <= 10 && curY >= baseY + nextCp * 19

            val style = when {
                isCp -> StepStyle.CHECKPOINT
                idx % 11 == 0 && curY <= 306 -> StepStyle.SLIME_BOUNCE
                idx % 9 == 0 && curY <= 307 -> StepStyle.LADDER_PILLAR
                idx % 7 == 0 -> StepStyle.FENCE_RAIL
                idx % 6 == 0 -> StepStyle.TRAPDOOR_SHELF
                idx % 13 == 0 -> StepStyle.ICE_RUNWAY
                idx % 15 == 0 -> StepStyle.MINI_ARCH
                else -> StepStyle.NORMAL
            }
            val arcStep = when (style) {
                StepStyle.FENCE_RAIL -> 2.55
                StepStyle.LADDER_PILLAR -> 2.75
                StepStyle.SLIME_BOUNCE -> 2.90
                StepStyle.TRAPDOOR_SHELF -> 2.70
                StepStyle.ICE_RUNWAY -> 3.20
                else -> 3.00
            }
            angle += arcStep / r
            val x = (cos(angle) * r).roundToInt()
            val z = (sin(angle) * r).roundToInt()
            val prev = list.lastOrNull()?.style
            val dy = when (prev) {
                StepStyle.SLIME_BOUNCE, StepStyle.LADDER_PILLAR -> 3
                else -> 1
            }
            curY = (curY + dy).coerceAtMost(313)
            val (zoneName, mat) = zoneAndMat(curY - baseY, idx)
            list.add(ParkourStep(x, curY, z, if (isCp) Material.GOLD_BLOCK else mat, zoneName, style, 1, if (isCp) nextCp else 0))
        }
        // Portal Platform at Top of Tower 1 (Y = 314) -> warps into Stratosphere Tower 2!
        val t1Last = list.last()
        val pAngle = angle + 3.0 / 22.0
        list.add(
            ParkourStep(
                (cos(pAngle) * 22.0).roundToInt(),
                (t1Last.y + 1).coerceAtMost(314),
                (sin(pAngle) * 22.0).roundToInt(),
                Material.BEACON,
                "🌌 Врата Стратосферы (315м → 680м)",
                StepStyle.PORTAL_TO_STRAT,
                1,
                16,
            ),
        )

        // ── STAGE 2: MEGA-HARD STRATOSPHERE (Tower 2 at Z = -150, Y = -50 -> 313 -> Altitude 315m..680m!) ──
        var sAngle = Math.PI / 2.0
        var sy = STRAT_START_Y
        var sIdx = 0
        while (sy < 312 && sIdx < 220) {
            sIdx++
            val progress = ((sy - STRAT_START_Y) / 362.0).coerceIn(0.0, 1.0)
            val r = 10.0 + 24.0 * sin(progress * Math.PI * 0.85)
            val nextCp = list.count { it.tower == 2 && it.checkpointIndex in 11..15 } + 11
            val isCp = nextCp <= 15 && sy >= STRAT_START_Y + (nextCp - 10) * 65

            val style = when {
                isCp -> StepStyle.CHECKPOINT
                sIdx % 10 == 0 && sy <= 302 -> StepStyle.HARD_SLIME_RING
                sIdx % 8 == 0 && sy <= 305 -> StepStyle.HARD_LADDER_HOP
                sIdx % 6 == 0 -> StepStyle.HARD_NEO
                sIdx % 5 == 0 -> StepStyle.HARD_HEADHITTER
                sIdx % 4 == 0 -> StepStyle.HARD_END_ROD
                sIdx % 7 == 0 -> StepStyle.HARD_ICE_4BLOCK
                else -> StepStyle.FENCE_RAIL
            }
            val arcStep = when (style) {
                StepStyle.HARD_END_ROD -> 2.85
                StepStyle.HARD_NEO -> 2.75
                StepStyle.HARD_HEADHITTER -> 2.95
                StepStyle.HARD_ICE_4BLOCK -> 3.65
                StepStyle.HARD_LADDER_HOP -> 3.00
                StepStyle.HARD_SLIME_RING -> 3.10
                else -> 3.15
            }
            sAngle += arcStep / r
            val x = STRAT_CENTER_X + (cos(sAngle) * r).roundToInt()
            val z = STRAT_CENTER_Z + (sin(sAngle) * r).roundToInt()

            val prev = list.lastOrNull()?.takeIf { it.tower == 2 }?.style
            val dy = when (prev) {
                StepStyle.HARD_SLIME_RING -> 5 // Mega Slime shoots through sky ring +5 blocks up!
                StepStyle.HARD_LADDER_HOP -> 4 // 4-block ladder climb!
                else -> 1
            }
            sy = (sy + dy).coerceAtMost(313)
            val mat = when {
                isCp -> Material.NETHERITE_BLOCK
                sy < 50 -> Material.CRYING_OBSIDIAN
                sy < 150 -> Material.PURPUR_BLOCK
                sy < 240 -> Material.SCULK_CATALYST
                else -> Material.DIAMOND_BLOCK
            }
            val zName = when {
                sy < 50 -> "🌌 Нижняя Стратосфера [ХАРД]"
                sy < 150 -> "☄ Пояс Метеоритов [МЕГА-ХАРД]"
                sy < 240 -> "⚡ Разлом Бездны [УЛЬТРА-ХАРД]"
                else -> "👑 Врата Вселенной [АДОВЫЙ ХАРД]"
            }
            list.add(ParkourStep(x, sy, z, mat, zName, style, 2, if (isCp) nextCp else 0))
        }

        // Grand Universe Throne Finish at Top of Tower 2 (Y = 314 -> 680m!)
        val t2Last = list.last()
        val fAngle = sAngle + 3.0 / 20.0
        list.add(
            ParkourStep(
                STRAT_CENTER_X + (cos(fAngle) * 20.0).roundToInt(),
                (t2Last.y + 1).coerceAtMost(314),
                STRAT_CENTER_Z + (sin(fAngle) * 20.0).roundToInt(),
                Material.BEACON,
                "👑 ТРОН ВСЕЛЕННОЙ (680м)",
                StepStyle.FINISH,
                2,
                17,
            ),
        )
        return list
    }

    private fun zoneAndMat(height: Int, i: Int): Pair<String, Material> = when {
        height <= 30 -> "🌿 Стройка в Лесу" to when (i % 4) {
            0 -> Material.OAK_PLANKS; 1 -> Material.STRIPPED_SPRUCE_LOG; 2 -> Material.MOSS_BLOCK; else -> Material.EMERALD_BLOCK
        }
        height <= 60 -> "❄ Ледяные Пики" to when (i % 4) {
            0 -> Material.PACKED_ICE; 1 -> Material.SEA_LANTERN; 2 -> Material.SNOW_BLOCK; else -> Material.LIGHT_BLUE_CONCRETE
        }
        height <= 90 -> "🔥 Адские Леса" to when (i % 4) {
            0 -> Material.NETHER_BRICKS; 1 -> Material.GILDED_BLACKSTONE; 2 -> Material.SHROOMLIGHT; else -> Material.ORANGE_CONCRETE
        }
        height <= 120 -> "🌊 Обломки Атлантиды" to when (i % 4) {
            0 -> Material.PRISMARINE_BRICKS; 1 -> Material.DARK_PRISMARINE; 2 -> Material.SEA_LANTERN; else -> Material.CYAN_CONCRETE
        }
        height <= 150 -> "🔮 Кристаллы Эфира" to when (i % 4) {
            0 -> Material.AMETHYST_BLOCK; 1 -> Material.PURPUR_BLOCK; 2 -> Material.END_STONE_BRICKS; else -> Material.MAGENTA_CONCRETE
        }
        height <= 180 -> "👁 Руины Скалка" to when (i % 4) {
            0 -> Material.DEEPSLATE_TILES; 1 -> Material.SCULK_CATALYST; 2 -> Material.SCULK; else -> Material.BLUE_CONCRETE
        }
        else -> "⚡ Небесный Трон" to when (i % 4) {
            0 -> Material.DIAMOND_BLOCK; 1 -> Material.CRYING_OBSIDIAN; 2 -> Material.GOLD_BLOCK; else -> Material.NETHERITE_BLOCK
        }
    }

    private fun clearPreviousCourse(baseY: Int) {
        slimePads.clear()
        megaSlimePads.clear()
        // Clear Tower 1 sky area (preserving spawn hub platform at Y<=100 and |x|,|z|<=5 at Y=101..103)
        for (x in -55..55) {
            for (z in -55..55) {
                val isSpawnCore = kotlin.math.abs(x) <= 5 && kotlin.math.abs(z) <= 5
                val minY = if (isSpawnCore) baseY + 4 else baseY + 1
                for (y in minY..318) {
                    val b = world.getBlockAt(x, y, z)
                    if (!b.type.isAir) b.setType(Material.AIR, false)
                }
            }
        }
        // Clear Tower 2 Stratosphere sky area (Z = -205..-95, Y = -55..318)
        for (x in -55..55) {
            for (z in -205..-95) {
                for (y in -55..318) {
                    val b = world.getBlockAt(x, y, z)
                    if (!b.type.isAir) b.setType(Material.AIR, false)
                }
            }
        }
    }

    fun buildCourse() {
        val baseY = plugin.config.getInt("island-y", 100)
        clearPreviousCourse(baseY)

        for (ent in world.entities) {
            if (ent is TextDisplay && ent.scoreboardTags.contains(HOLO_TAG)) {
                ent.remove()
            }
        }

        // 1. Tower 1 Start Bridge & Arch
        for (z in 5..9) {
            for (x in -1..1) {
                val m = if (x == 0 && z == 7) Material.EMERALD_BLOCK else Material.POLISHED_DEEPSLATE
                world.getBlockAt(x, baseY, z).type = m
            }
        }
        world.getBlockAt(0, baseY + 1, 7).type = Material.HEAVY_WEIGHTED_PRESSURE_PLATE
        for (y in (baseY + 1)..(baseY + 4)) {
            world.getBlockAt(-2, y, 7).type = Material.POLISHED_BLACKSTONE_BRICKS
            world.getBlockAt(2, y, 7).type = Material.POLISHED_BLACKSTONE_BRICKS
        }
        for (x in -2..2) {
            world.getBlockAt(x, baseY + 5, 7).type = if (x == 0) Material.SEA_LANTERN else Material.EMERALD_BLOCK
        }
        spawnHolo(
            Location(world, 0.5, baseY + 6.4, 7.5),
            Component.text("🏔 ONLY UP! 680 МЕТРОВ (2 ЯРУСА + МЕГА-ХАРД!) 🏔\n", NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(Component.text("Ярус I (101→315м): Лестницы, перила, батуты • 10 чекпоинтов\n", NamedTextColor.AQUA))
                .append(Component.text("Ярус II (315→680м): МЕГА-ХАРД Стратосфера (нео, хедхиттеры, стержни)!\n", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD))
                .append(Component.text("Приз: +500,000 ⛃ + 5 Алм. блоков + Незерит + 2 Тотема!", NamedTextColor.GOLD, TextDecoration.BOLD)),
        )

        // 2. Tower 2 Stratosphere Landing Platform at (0, -50, -150) + Bridge to 1st Stratosphere jump
        for (dx in -3..3) {
            for (dz in -3..3) {
                val d2 = dx * dx + dz * dz
                if (d2 > 13) continue
                val m = when {
                    dx == 0 && dz == 0 -> Material.AMETHYST_BLOCK
                    d2 >= 10 -> Material.OBSIDIAN
                    else -> Material.CRYING_OBSIDIAN
                }
                world.getBlockAt(STRAT_CENTER_X + dx, STRAT_START_Y, STRAT_CENTER_Z + dz).type = m
            }
        }
        for (dz in 3..9) {
            world.getBlockAt(STRAT_CENTER_X, STRAT_START_Y, STRAT_CENTER_Z + dz).type = Material.PURPUR_BLOCK
        }
        spawnHolo(
            Location(world, STRAT_CENTER_X + 0.5, STRAT_START_Y + 3.2, STRAT_CENTER_Z + 0.5),
            Component.text("🌌 ДОБРО ПОЖАЛОВАТЬ В СТРАТОСФЕРУ (315м → 680м)! 🌌\n", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                .append(Component.text("Зона МЕГА-ХАРДА: нео-прыжки, хедхиттеры, стержни Энда и лёд!\n", NamedTextColor.RED))
                .append(Component.text("Впереди ещё 5 хардкорных чекпоинтов до Трона Вселенной!", NamedTextColor.GOLD)),
        )

        // 3. Build all steps for both Tower 1 and Tower 2
        for ((idx, step) in steps.withIndex()) {
            val sx = step.x
            val sy = step.y
            val sz = step.z

            when (step.style) {
                StepStyle.CHECKPOINT -> {
                    val isHard = step.tower == 2
                    for (dx in -1..1) {
                        for (dz in -1..1) {
                            val m = when {
                                dx == 0 && dz == 0 -> if (isHard) Material.DIAMOND_BLOCK else Material.EMERALD_BLOCK
                                else -> if (isHard) Material.NETHERITE_BLOCK else Material.GOLD_BLOCK
                            }
                            world.getBlockAt(sx + dx, sy, sz + dz).type = m
                        }
                    }
                    world.getBlockAt(sx - 1, sy + 1, sz - 1).type = Material.SOUL_LANTERN
                    world.getBlockAt(sx + 1, sy + 1, sz + 1).type = Material.SOUL_LANTERN
                    world.getBlockAt(sx, sy + 1, sz).type = Material.LIGHT_WEIGHTED_PRESSURE_PLATE
                    val dispAlt = displayAltitude(step.tower, sy)
                    spawnHolo(
                        Location(world, sx + 0.5, sy + 2.8, sz + 0.5),
                        Component.text("★ ЧЕКПОИНТ ${step.checkpointIndex}/15 ★ (Высота ${dispAlt}м)\n", if (isHard) NamedTextColor.LIGHT_PURPLE else NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text("Зона: ", NamedTextColor.GRAY))
                            .append(Component.text(steps.getOrNull(idx + 1)?.zoneName ?: step.zoneName, NamedTextColor.AQUA)),
                    )
                }
                StepStyle.PORTAL_TO_STRAT -> {
                    // Grand Portal Pad at Top of Tower 1 (Y=314) -> teleports into Stratosphere Tower 2!
                    for (dx in -3..3) {
                        for (dz in -3..3) {
                            val d2 = dx * dx + dz * dz
                            if (d2 > 13) continue
                            val m = when {
                                dx == 0 && dz == 0 -> Material.BEACON
                                kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dz) <= 1 -> Material.AMETHYST_BLOCK
                                d2 >= 10 -> Material.CRYING_OBSIDIAN
                                else -> Material.GOLD_BLOCK
                            }
                            world.getBlockAt(sx + dx, sy, sz + dz).type = m
                            if (kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dz) <= 1) {
                                world.getBlockAt(sx + dx, sy - 1, sz + dz).type = Material.IRON_BLOCK
                            }
                        }
                    }
                    spawnHolo(
                        Location(world, sx + 0.5, sy + 3.4, sz + 0.5),
                        Component.text("🌌 ПОРТАЛ В СТРАТОСФЕРУ (ЯРУС II • МЕГА-ХАРД!) 🌌\n", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                            .append(Component.text("Наступи на маяк → +50,000 ⛃ и прыжок в Стратосферу (315м → 680м)!", NamedTextColor.GOLD)),
                    )
                }
                StepStyle.FINISH -> {
                    // Grand 9x9 Universe Throne at 680m (Top of Tower 2!)
                    for (dx in -4..4) {
                        for (dz in -4..4) {
                            val d2 = dx * dx + dz * dz
                            if (d2 > 20) continue
                            val m = when {
                                dx == 0 && dz == 0 -> Material.BEACON
                                kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dz) <= 1 -> Material.NETHERITE_BLOCK
                                d2 >= 15 -> Material.CRYING_OBSIDIAN
                                else -> Material.DIAMOND_BLOCK
                            }
                            world.getBlockAt(sx + dx, sy, sz + dz).type = m
                            if (kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dz) <= 1) {
                                world.getBlockAt(sx + dx, sy - 1, sz + dz).type = Material.IRON_BLOCK
                            }
                        }
                    }
                    for (px in listOf(-3, 3)) {
                        for (pz in listOf(-3, 3)) {
                            for (py in 1..5) world.getBlockAt(sx + px, sy + py, sz + pz).type = Material.QUARTZ_PILLAR
                            world.getBlockAt(sx + px, sy + 6, sz + pz).type = Material.SEA_LANTERN
                        }
                    }
                    spawnHolo(
                        Location(world, sx + 0.5, sy + 3.6, sz + 0.5),
                        Component.text("👑 ТРОН ВСЕЛЕННОЙ — 680 МЕТРОВ ONLY UP! 👑\n", NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text("Наступи на маяк и забери ЛЕГЕНДАРНЫЙ ПРИЗ:\n", NamedTextColor.WHITE))
                            .append(Component.text("+500,000 ⛃ • 5 Алм. блоков • Незерит • 2 Тотема!", NamedTextColor.GREEN, TextDecoration.BOLD)),
                    )
                }
                StepStyle.LADDER_PILLAR -> {
                    val pillarMat = if (sy > 220) Material.POLISHED_BLACKSTONE_BRICKS else Material.STRIPPED_OAK_LOG
                    for (dy in 0..2) {
                        world.getBlockAt(sx, sy + dy, sz).type = pillarMat
                        placeLadder(sx + 1, sy + dy, sz, BlockFace.EAST)
                        placeLadder(sx - 1, sy + dy, sz, BlockFace.WEST)
                        placeLadder(sx, sy + dy, sz + 1, BlockFace.SOUTH)
                        placeLadder(sx, sy + dy, sz - 1, BlockFace.NORTH)
                    }
                    world.getBlockAt(sx, sy - 1, sz).type = Material.GLOWSTONE
                }
                StepStyle.FENCE_RAIL -> {
                    val railMat = when {
                        step.tower == 2 -> Material.END_ROD
                        sy <= 160 -> Material.OAK_FENCE
                        sy <= 220 -> Material.IRON_BARS
                        else -> Material.NETHER_BRICK_FENCE
                    }
                    world.getBlockAt(sx, sy, sz).type = railMat
                    if (step.tower == 1) world.getBlockAt(sx + 1, sy, sz).type = railMat
                    world.getBlockAt(sx, sy - 1, sz).type = step.mat
                }
                StepStyle.SLIME_BOUNCE -> {
                    world.getBlockAt(sx, sy, sz).type = Material.SLIME_BLOCK
                    world.getBlockAt(sx + 1, sy, sz).type = Material.YELLOW_CONCRETE
                    world.getBlockAt(sx - 1, sy, sz).type = Material.YELLOW_CONCRETE
                    world.getBlockAt(sx, sy, sz + 1).type = Material.BLACK_CONCRETE
                    world.getBlockAt(sx, sy, sz - 1).type = Material.BLACK_CONCRETE
                    world.getBlockAt(sx, sy - 1, sz).type = Material.EMERALD_BLOCK
                    slimePads.add("$sx,$sy,$sz")
                }
                StepStyle.TRAPDOOR_SHELF -> {
                    val td = Bukkit.createBlockData(Material.SPRUCE_TRAPDOOR) as TrapDoor
                    td.half = Bisected.Half.TOP
                    td.isOpen = false
                    world.getBlockAt(sx, sy, sz).setBlockData(td, false)
                    world.getBlockAt(sx + 1, sy, sz).setBlockData(td, false)
                    world.getBlockAt(sx, sy + 1, sz + 1).type = Material.IRON_CHAIN
                    world.getBlockAt(sx, sy + 2, sz + 1).type = Material.IRON_CHAIN
                    world.getBlockAt(sx, sy + 3, sz + 1).type = Material.LANTERN
                }
                StepStyle.ICE_RUNWAY -> {
                    world.getBlockAt(sx, sy, sz).type = Material.BLUE_ICE
                    world.getBlockAt(sx + 1, sy, sz).type = Material.BLUE_ICE
                    world.getBlockAt(sx, sy, sz + 1).type = Material.PACKED_ICE
                    world.getBlockAt(sx, sy - 1, sz).type = Material.SEA_LANTERN
                }
                StepStyle.MINI_ARCH -> {
                    for (dx in -1..1) world.getBlockAt(sx + dx, sy, sz).type = step.mat
                    for (dy in 1..3) {
                        world.getBlockAt(sx - 1, sy + dy, sz).type = Material.OAK_FENCE
                        world.getBlockAt(sx + 1, sy + dy, sz).type = Material.OAK_FENCE
                    }
                    for (dx in -1..1) world.getBlockAt(sx + dx, sy + 4, sz).type = Material.POLISHED_DEEPSLATE_SLAB
                    world.getBlockAt(sx, sy + 3, sz).type = Material.LANTERN
                }
                // ── MEGA-HARD STRATOSPHERE OBSTACLES ──
                StepStyle.HARD_NEO -> {
                    // Single landing block + obsidian blocking pillar right next to it forcing a Neo wrap!
                    world.getBlockAt(sx, sy, sz).type = Material.OBSIDIAN
                    world.getBlockAt(sx, sy - 1, sz).type = Material.REDSTONE_LAMP
                    world.getBlockAt(sx + 1, sy + 1, sz).type = Material.CRYING_OBSIDIAN
                    world.getBlockAt(sx + 1, sy + 2, sz).type = Material.CRYING_OBSIDIAN
                }
                StepStyle.HARD_HEADHITTER -> {
                    // Landing block + low ceiling overhang at Y+3 (headhitter jump!)
                    world.getBlockAt(sx, sy, sz).type = Material.POLISHED_BLACKSTONE_BRICKS
                    world.getBlockAt(sx, sy + 3, sz).type = Material.GILDED_BLACKSTONE
                    world.getBlockAt(sx, sy + 4, sz).type = Material.SOUL_LANTERN
                }
                StepStyle.HARD_END_ROD -> {
                    // Tiny single End Rod or Purple Glass Pane precision landing!
                    world.getBlockAt(sx, sy, sz).type = if (idx % 2 == 0) Material.END_ROD else Material.PURPLE_STAINED_GLASS_PANE
                    world.getBlockAt(sx, sy - 1, sz).type = Material.AMETHYST_BLOCK
                }
                StepStyle.HARD_ICE_4BLOCK -> {
                    // Narrow 2-block Blue Ice slippery speedrun jump over a 4-block gap!
                    world.getBlockAt(sx, sy, sz).type = Material.BLUE_ICE
                    world.getBlockAt(sx + 1, sy, sz).type = Material.BLUE_ICE
                    world.getBlockAt(sx, sy - 1, sz).type = Material.SEA_LANTERN
                }
                StepStyle.HARD_LADDER_HOP -> {
                    // Tall 4-block ladder column with iron-bar crown!
                    for (dy in 0..3) {
                        world.getBlockAt(sx, sy + dy, sz).type = Material.DEEPSLATE_TILES
                        placeLadder(sx + 1, sy + dy, sz, BlockFace.EAST)
                        placeLadder(sx - 1, sy + dy, sz, BlockFace.WEST)
                        placeLadder(sx, sy + dy, sz + 1, BlockFace.SOUTH)
                        placeLadder(sx, sy + dy, sz - 1, BlockFace.NORTH)
                    }
                    world.getBlockAt(sx, sy - 1, sz).type = Material.SOUL_LANTERN
                }
                StepStyle.HARD_SLIME_RING -> {
                    // Mega-Slime catapult pad launching player +5 blocks up through a glowing sky ring!
                    world.getBlockAt(sx, sy, sz).type = Material.SLIME_BLOCK
                    world.getBlockAt(sx, sy - 1, sz).type = Material.DIAMOND_BLOCK
                    for (rx in listOf(-2, 2)) {
                        for (rz in -2..2) world.getBlockAt(sx + rx, sy + 3, sz + rz).type = Material.CRYING_OBSIDIAN
                    }
                    for (rz in listOf(-2, 2)) {
                        for (rx in -1..1) world.getBlockAt(sx + rx, sy + 3, sz + rz).type = Material.SEA_LANTERN
                    }
                    megaSlimePads.add("$sx,$sy,$sz")
                }
                StepStyle.NORMAL -> {
                    world.getBlockAt(sx, sy, sz).type = step.mat
                    if (idx % 3 == 0) world.getBlockAt(sx + 1, sy, sz).type = step.mat
                    if (idx % 5 == 0) world.getBlockAt(sx, sy - 1, sz).type = Material.GLOWSTONE
                }
            }
        }
    }

    private fun displayAltitude(tower: Int, worldY: Int): Int {
        return if (tower == 2) (315 + (worldY - STRAT_START_Y)).coerceAtLeast(315) else worldY
    }

    private fun placeLadder(x: Int, y: Int, z: Int, face: BlockFace) {
        val data = Bukkit.createBlockData(Material.LADDER) as Directional
        data.facing = face
        world.getBlockAt(x, y, z).setBlockData(data, false)
    }

    private fun spawnHolo(loc: Location, text: Component) {
        loc.chunk.load()
        val td = world.spawnEntity(loc, EntityType.TEXT_DISPLAY) as TextDisplay
        td.addScoreboardTag(HOLO_TAG)
        td.text(text)
        td.billboard = Display.Billboard.CENTER
        td.isShadowed = true
        td.lineWidth = 340
        td.backgroundColor = Color.fromARGB(165, 10, 14, 24)
        td.transformation = Transformation(Vector3f(0f, 0f, 0f), AxisAngle4f(), Vector3f(1.1f, 1.1f, 1.1f), AxisAngle4f())
    }

    fun startLoop() {
        val baseY = plugin.config.getInt("island-y", 100)
        val checkpoints = steps.filter { it.checkpointIndex in 1..15 }
        val portalStep = steps.first { it.style == StepStyle.PORTAL_TO_STRAT }
        val finish = steps.last()
        var tickCounter = 0

        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            tickCounter++
            val now = System.currentTimeMillis()
            for (p in world.players) {
                if (!isInParkourBounds(p.location)) {
                    activeRuns.remove(p.uniqueId)
                    continue
                }
                val l = p.location
                val bx = l.blockX
                val by = l.blockY
                val bz = l.blockZ
                val inStrat = isInStratosphere(l)

                // Slime & Mega-Slime trampoline launch!
                val belowKey = "$bx,${by - 1},$bz"
                if (slimePads.contains(belowKey) || megaSlimePads.contains(belowKey)) {
                    val cd = slimeBounceCd[p.uniqueId] ?: 0L
                    if (now >= cd) {
                        val isMega = megaSlimePads.contains(belowKey)
                        slimeBounceCd[p.uniqueId] = now + 700L
                        val dir = l.direction.setY(0.0)
                        val boost = if (dir.lengthSquared() > 0.01) dir.normalize().multiply(if (isMega) 0.28 else 0.32) else Vector(0.0, 0.0, 0.0)
                        p.velocity = Vector(boost.x, if (isMega) 1.32 else 1.05, boost.z)
                        p.playSound(l, Sound.ENTITY_SLIME_JUMP, 1.0f, if (isMega) 0.9f else 1.25f)
                        world.spawnParticle(if (isMega) Particle.DRAGON_BREATH else Particle.HAPPY_VILLAGER, l, 16, 0.4, 0.2, 0.4, 0.05)
                    }
                }

                var run = activeRuns[p.uniqueId]

                // 0. Portal at Top of Tower 1 (Y=314) -> ALWAYS works when stepping onto the Beacon (even after reload or OP test)!
                if (!inStrat
                    && kotlin.math.abs(bx - portalStep.x) <= 3
                    && kotlin.math.abs(bz - portalStep.z) <= 3
                    && kotlin.math.abs(by - (portalStep.y + 1)) <= 2
                ) {
                    val active = run ?: RunState(now, 10, 2, stratStartLocation).also { activeRuns[p.uniqueId] = it }
                    if (active.checkpoint < 10) active.checkpoint = 10
                    active.tower = 2
                    active.lastCheckLoc = stratStartLocation
                    p.fallDistance = 0f
                    p.teleport(stratStartLocation)
                    p.playSound(stratStartLocation, Sound.BLOCK_END_PORTAL_SPAWN, 0.9f, 1.1f)
                    val s1Cd = stage1RewardCd[p.uniqueId] ?: 0L
                    if (now >= s1Cd) {
                        stage1RewardCd[p.uniqueId] = now + REWARD_COOLDOWN_MS
                        economy.deposit(p.uniqueId, 50_000L)
                        p.sendMessage(
                            Component.text("🌌 [СТРАТОСФЕРА ОТКРЫТА!] ", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                                .append(Component.text("Вы преодолели потолок мира (315м)! Награда за Ярус I: ", NamedTextColor.WHITE))
                                .append(Component.text("+50,000 ⛃", NamedTextColor.GREEN, TextDecoration.BOLD))
                                .append(Component.text(". Впереди МЕГА-ХАРД до 680м!", NamedTextColor.RED, TextDecoration.BOLD)),
                        )
                        Bukkit.broadcast(
                            Component.text("🌌 [ONLY UP!] ", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)
                                .append(Component.text(p.name, NamedTextColor.YELLOW))
                                .append(Component.text(" пробил потолок неба (315м) и вошёл в МЕГА-ХАРД Стратосферу!", NamedTextColor.WHITE)),
                        )
                    } else {
                        p.sendMessage(Component.text("🌌 Вы вошли в МЕГА-ХАРД Стратосферу (315м → 680м)!", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD))
                    }
                    continue
                }

                // 1. Auto-start trigger: ONLY on Tower 1 start/climb OR Tower 2 bottom landing pad (NEVER on Finish platform!)
                if (run == null && (
                    (!inStrat && by >= baseY + 1 && ((kotlin.math.abs(bx) <= 2 && bz in 6..10 && by <= baseY + 3) || (by >= baseY + 2 && (bx * bx + bz * bz) >= 64)))
                    || (inStrat && by in (STRAT_START_Y + 1)..(STRAT_START_Y + 6))
                )) {
                    run = RunState(now, if (inStrat) 10 else 0, if (inStrat) 2 else 1, if (inStrat) stratStartLocation else startLocation)
                    activeRuns[p.uniqueId] = run
                    if (!p.isOp) {
                        p.isFlying = false
                        p.allowFlight = false
                    }
                    p.playSound(l, Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 1.4f)
                    p.sendActionBar(Component.text(if (inStrat) "🌌 СТРАТОСФЕРА [МЕГА-ХАРД] — к 680м!" else "🏔 ONLY UP! СТАРТ — 680м (2 яруса + Мега-Хард)!", NamedTextColor.GREEN, TextDecoration.BOLD))
                }

                // Fall off spawn/parkour without active run -> rescue to /spawn (NOT island!)
                if (run == null) {
                    val minFloor = if (inStrat) STRAT_START_Y - 10.0 else baseY - 12.0
                    if (l.y < minFloor) {
                        p.fallDistance = 0f
                        p.teleport(world.spawnLocation)
                        p.playSound(world.spawnLocation, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f)
                        p.sendActionBar(Component.text("✦ Возврат на /spawn", NamedTextColor.AQUA))
                    }
                    continue
                }

                // Live Only-Up Altitude HUD (101m -> 680m!)
                if (tickCounter % 5 == 0) {
                    val alt = displayAltitude(if (inStrat) 2 else 1, by)
                    val tag = if (inStrat) "🌌 СТРАТОСФЕРА [ХАРД] " else "🏔 ONLY UP "
                    p.sendActionBar(
                        Component.text(tag, if (inStrat) NamedTextColor.LIGHT_PURPLE else NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text("Высота: ${alt}м/680м ", NamedTextColor.AQUA))
                            .append(Component.text("• Чекпоинт ${run.checkpoint}/15 ", NamedTextColor.GREEN))
                            .append(Component.text("• ⏱ ${formatTime(now - run.startedAt)}", NamedTextColor.YELLOW)),
                    )
                }

                // 2. Anti-fly during parkour run
                if (!p.isOp && p.isFlying) {
                    p.isFlying = false
                    p.allowFlight = false
                    p.teleport(run.lastCheckLoc)
                    p.sendMessage(Component.text("✖ Полёт на трассе Only Up! запрещён! Возврат на чекпоинт.", NamedTextColor.RED))
                    continue
                }

                // 3. Auto fall-rescue: checkpoint 1..15 -> back to checkpoint; checkpoint 0 -> back to /spawn!
                val fallFloor = if (inStrat) STRAT_START_Y - 8.0 else baseY - 8.0
                if (l.y < run.lastCheckLoc.y - 9.0 || l.y < fallFloor) {
                    p.fallDistance = 0f
                    if (run.checkpoint >= 1) {
                        p.teleport(run.lastCheckLoc)
                        p.playSound(run.lastCheckLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.3f)
                        p.sendActionBar(Component.text("↺ Возврат на чекпоинт ${run.checkpoint}/15 · Выйти: /parkour leave", NamedTextColor.YELLOW))
                    } else {
                        activeRuns.remove(p.uniqueId)
                        p.teleport(world.spawnLocation)
                        p.playSound(world.spawnLocation, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f)
                        p.sendActionBar(Component.text("↺ Вы упали с паркура — возврат на /spawn!", NamedTextColor.YELLOW))
                    }
                    continue
                }

                // 4. Checkpoint checks (1..15)
                for (cp in checkpoints) {
                    if (run.checkpoint < cp.checkpointIndex
                        && kotlin.math.abs(bx - cp.x) <= 3
                        && kotlin.math.abs(bz - cp.z) <= 3
                        && kotlin.math.abs(by - (cp.y + 1)) <= 2
                    ) {
                        run.checkpoint = cp.checkpointIndex
                        run.tower = cp.tower
                        run.lastCheckLoc = Location(world, cp.x + 0.5, cp.y + 1.1, cp.z + 0.5, l.yaw, 0f)
                        p.playSound(l, Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.35f)
                        world.spawnParticle(Particle.TOTEM_OF_UNDYING, l.clone().add(0.0, 1.0, 0.0), 18, 0.5, 0.5, 0.5, 0.06)
                        val dispAlt = displayAltitude(cp.tower, cp.y)
                        p.sendMessage(
                            Component.text("★ [ONLY UP!] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                                .append(Component.text("Чекпоинт ${cp.checkpointIndex}/15 сохранён! ", NamedTextColor.GREEN))
                                .append(Component.text("Высота ${dispAlt}м • Время: ${formatTime(now - run.startedAt)}", NamedTextColor.AQUA)),
                        )
                    }
                }

                // 5. Grand Finish at Top of Stratosphere Tower 2 (680m!)
                val finCd = finishTriggerCd[p.uniqueId] ?: 0L
                if (inStrat && run.checkpoint >= 15 && now >= finCd
                    && kotlin.math.abs(bx - finish.x) <= 4
                    && kotlin.math.abs(bz - finish.z) <= 4
                    && kotlin.math.abs(by - (finish.y + 1)) <= 2
                ) {
                    activeRuns.remove(p.uniqueId)
                    finishTriggerCd[p.uniqueId] = now + 20_000L
                    val elapsed = (now - run.startedAt).coerceAtLeast(1000L)
                    val timeStr = formatTime(elapsed)

                    val prev = records[p.uniqueId.toString()]
                    val isNewRecord = elapsed >= 10_000L && (prev == null || elapsed < prev.bestMs)
                    if (isNewRecord) {
                        records[p.uniqueId.toString()] = ParkourRecord(p.name, elapsed)
                        save()
                    }

                    val cdUntil = rewardCooldowns[p.uniqueId] ?: 0L
                    if (now >= cdUntil) {
                        rewardCooldowns[p.uniqueId] = now + REWARD_COOLDOWN_MS
                        economy.deposit(p.uniqueId, 500_000L)
                        p.inventory.addItem(
                            ItemStack(Material.DIAMOND_BLOCK, 5),
                            ItemStack(Material.NETHERITE_INGOT, 1),
                            ItemStack(Material.TOTEM_OF_UNDYING, 2),
                        )
                        Bukkit.broadcast(
                            Component.text("👑 [ЛЕГЕНДА ONLY UP!] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                                .append(Component.text(p.name, NamedTextColor.YELLOW, TextDecoration.BOLD))
                                .append(Component.text(" ПРОШЁЛ МЕГА-ХАРД СТРАТОСФЕРУ (680м) за ", NamedTextColor.WHITE))
                                .append(Component.text(timeStr, NamedTextColor.AQUA, TextDecoration.BOLD))
                                .append(Component.text(" и забрал ", NamedTextColor.WHITE))
                                .append(Component.text("+500,000 ⛃ + 5 Алм. блоков + Незерит + 2 Тотема!", NamedTextColor.GREEN, TextDecoration.BOLD)),
                        )
                    } else {
                        economy.deposit(p.uniqueId, 15_000L)
                        p.sendMessage(
                            Component.text("👑 Вы снова покорили Стратосферу (680м) за $timeStr! ", NamedTextColor.GOLD)
                                .append(Component.text("+15,000 ⛃", NamedTextColor.GREEN))
                                .append(if (isNewRecord) Component.text(" (НОВЫЙ РЕКОРД!)", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD) else Component.empty()),
                        )
                    }

                    p.playSound(l, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f)
                    for (fx in listOf(-3, -1, 1, 3)) {
                        val fw = world.spawnEntity(l.clone().add(fx.toDouble(), 1.5, 0.0), EntityType.FIREWORK_ROCKET) as Firework
                        val fm = fw.fireworkMeta
                        fm.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR).withColor(Color.PURPLE, Color.YELLOW, Color.AQUA).trail(true).build())
                        fm.power = 0
                        fw.fireworkMeta = fm
                    }
                }
            }
        }, 10L, 4L)
    }

    @EventHandler
    fun onQuit(e: PlayerQuitEvent) {
        activeRuns.remove(e.player.uniqueId)
    }

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        val sub = args.getOrNull(0)?.lowercase() ?: "start"
        if (sub == "top") {
            val top = records.values.sortedBy { it.bestMs }.take(5)
            sender.sendMessage(Component.text("👑 Топ-5 покорителей ONLY UP! 680м (Мега-Хард):", NamedTextColor.GOLD, TextDecoration.BOLD))
            if (top.isEmpty()) {
                sender.sendMessage(Component.text("  Пока никто не покорил 680м — стань первым! (/parkour)", NamedTextColor.GRAY))
            } else {
                top.forEachIndexed { i, rec ->
                    sender.sendMessage(
                        Component.text("  #${i + 1} ", NamedTextColor.YELLOW)
                            .append(Component.text(rec.playerName, NamedTextColor.WHITE))
                            .append(Component.text(" — ${formatTime(rec.bestMs)}", NamedTextColor.AQUA)),
                    )
                }
            }
            return true
        }
        val player = sender as? Player ?: return true
        when (sub) {
            "leave", "exit" -> {
                activeRuns.remove(player.uniqueId)
                player.teleport(world.spawnLocation)
                player.sendMessage(Component.text("✦ Вы вышли с трассы Only Up!.", NamedTextColor.YELLOW))
            }
            "cp", "checkpoint" -> {
                val run = activeRuns[player.uniqueId]
                if (run != null) {
                    player.fallDistance = 0f
                    player.teleport(run.lastCheckLoc)
                    player.sendMessage(Component.text("↺ Телепортация на чекпоинт ${run.checkpoint}/15.", NamedTextColor.AQUA))
                } else {
                    player.fallDistance = 0f
                    player.teleport(startLocation)
                }
            }
            else -> {
                player.fallDistance = 0f
                player.teleport(startLocation)
                player.sendMessage(Component.text("🏔 Телепортация на старт ONLY UP! 680м (2 яруса + Мега-Хард Стратосфера)!", NamedTextColor.GREEN))
            }
        }
        return true
    }

    override fun onTabComplete(sender: CommandSender, command: Command, alias: String, args: Array<out String>): List<String> {
        if (args.size == 1) return listOf("start", "cp", "leave", "top").filter { it.startsWith(args[0].lowercase()) }
        return emptyList()
    }

    private fun formatTime(ms: Long): String {
        val totalSec = ms / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format("%02d:%02d", m, s)
    }
}
