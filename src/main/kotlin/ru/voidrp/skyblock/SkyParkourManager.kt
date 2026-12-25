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
    FENCE_RAIL,      // Narrow fence / iron bars / end rod railing jump
    LADDER_PILLAR,   // 3-block vertical pillar with ladders on all 4 sides
    SLIME_BOUNCE,    // Slime trampoline pad that launches player +4 blocks up
    TRAPDOOR_SHELF,  // Hanging chain + top trapdoor shelf
    ICE_RUNWAY,      // 3-block blue-ice sprint runway
    MINI_ARCH,       // Floating 3D Only-Up decorative arch / scaffold
    CHECKPOINT,
    FINISH,
}

data class ParkourStep(
    val x: Int,
    val y: Int,
    val z: Int,
    val mat: Material,
    val zoneName: String,
    val style: StepStyle,
    val checkpointIndex: Int = 0, // 0=normal, 1..10=checkpoint, 11=finish
)

data class ParkourRecord(
    val playerName: String,
    val bestMs: Long,
)

/**
 * Colossal "ONLY UP!" SkyBlock Spawn Mega-Parkour reaching the sky ceiling (Y=101 -> Y=310)
 * with 7 themed biomes, ladders, railings (fences/bars/end rods), hanging chains & trapdoors,
 * slime bounce pads, blue-ice runways, floating 3D arches, 10 golden checkpoints, live altitude HUD,
 * auto fall-rescue (to last checkpoint or /spawn), and grand prize (+100,000 coins + 2 Diamond Blocks + 2 Debris + Totem).
 */
class SkyParkourManager(
    private val plugin: VoidRpSkyblockPlugin,
    private val world: World,
    private val economy: EconomyManager,
) : Listener, CommandExecutor, TabCompleter {

    companion object {
        private const val HOLO_TAG = "voidrp_sky_parkour_holo"
        private const val REWARD_COOLDOWN_MS = 24L * 3600L * 1000L
    }

    private data class RunState(
        val startedAt: Long,
        var checkpoint: Int = 0,
        var lastCheckLoc: Location,
    )

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val recordsFile = File(plugin.dataFolder, "parkour_records.json")
    private val records = ConcurrentHashMap<String, ParkourRecord>()
    private val activeRuns = ConcurrentHashMap<UUID, RunState>()
    private val rewardCooldowns = ConcurrentHashMap<UUID, Long>()
    private val slimeBounceCd = ConcurrentHashMap<UUID, Long>()
    private val slimePads = ConcurrentHashMap.newKeySet<String>()

    val steps: List<ParkourStep> = generateOnlyUpCourse(plugin.config.getInt("island-y", 100))

    val startLocation: Location
        get() = Location(world, 0.5, (plugin.config.getInt("island-y", 100) + 1).toDouble(), 7.5, 0f, 0f)

    fun isInParkourBounds(loc: Location): Boolean {
        if (loc.world?.uid != world.uid) return false
        return kotlin.math.abs(loc.blockX) <= 72 && kotlin.math.abs(loc.blockZ) <= 72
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

    private fun generateOnlyUpCourse(baseY: Int): List<ParkourStep> {
        val list = mutableListOf<ParkourStep>()
        var angle = Math.PI / 2.0
        var curY = baseY
        var idx = 0

        while (curY < 309 && idx < 175) {
            idx++
            val progress = ((curY - baseY) / 210.0).coerceIn(0.0, 1.0)
            val r = 10.0 + 27.0 * sin(progress * Math.PI * 0.80)

            // Check if next step should be one of the 10 checkpoints (every ~20m altitude)
            val nextCpTarget = (list.count { it.checkpointIndex in 1..10 } + 1)
            val isCheckpoint = nextCpTarget <= 10 && curY >= baseY + nextCpTarget * 19

            val style = when {
                isCheckpoint -> StepStyle.CHECKPOINT
                idx % 11 == 0 && curY <= 303 -> StepStyle.SLIME_BOUNCE
                idx % 9 == 0 && curY <= 304 -> StepStyle.LADDER_PILLAR
                idx % 7 == 0 -> StepStyle.FENCE_RAIL
                idx % 6 == 0 -> StepStyle.TRAPDOOR_SHELF
                idx % 13 == 0 -> StepStyle.ICE_RUNWAY
                idx % 15 == 0 -> StepStyle.MINI_ARCH
                else -> StepStyle.NORMAL
            }

            // Fair horizontal step distance tailored to obstacle type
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

            val prevStyle = list.lastOrNull()?.style
            val dy = when (prevStyle) {
                StepStyle.SLIME_BOUNCE -> 3 // Slime launches player cleanly +3..4 blocks up!
                StepStyle.LADDER_PILLAR -> 3 // Climb 3-block ladder pillar!
                else -> 1
            }
            curY = (curY + dy).coerceAtMost(310)

            val (zoneName, mat) = zoneAndMat(curY - baseY, idx)
            val cpIdx = if (isCheckpoint) nextCpTarget else 0
            list.add(ParkourStep(x, curY, z, if (isCheckpoint) Material.GOLD_BLOCK else mat, zoneName, style, cpIdx))
        }

        // Final Grand Sky Crown at Y=310
        val last = list.last()
        val finAngle = angle + 3.0 / 22.0
        val fx = (cos(finAngle) * 22.0).roundToInt()
        val fz = (sin(finAngle) * 22.0).roundToInt()
        val fy = (last.y + 1).coerceAtMost(311)
        list.add(ParkourStep(fx, fy, fz, Material.DIAMOND_BLOCK, "⚡ Вершина Мира (Only Up!)", StepStyle.FINISH, 11))
        return list
    }

    private fun zoneAndMat(height: Int, i: Int): Pair<String, Material> = when {
        height <= 30 -> "🌿 Стройка в Лесу" to when (i % 4) {
            0 -> Material.OAK_PLANKS
            1 -> Material.STRIPPED_SPRUCE_LOG
            2 -> Material.MOSS_BLOCK
            else -> Material.EMERALD_BLOCK
        }
        height <= 60 -> "❄ Ледяные Пики" to when (i % 4) {
            0 -> Material.PACKED_ICE
            1 -> Material.SEA_LANTERN
            2 -> Material.SNOW_BLOCK
            else -> Material.LIGHT_BLUE_CONCRETE
        }
        height <= 90 -> "🔥 Адские Леса" to when (i % 4) {
            0 -> Material.NETHER_BRICKS
            1 -> Material.GILDED_BLACKSTONE
            2 -> Material.SHROOMLIGHT
            else -> Material.ORANGE_CONCRETE
        }
        height <= 120 -> "🌊 Обломки Атлантиды" to when (i % 4) {
            0 -> Material.PRISMARINE_BRICKS
            1 -> Material.DARK_PRISMARINE
            2 -> Material.SEA_LANTERN
            else -> Material.CYAN_CONCRETE
        }
        height <= 150 -> "🔮 Кристаллы Эфира" to when (i % 4) {
            0 -> Material.AMETHYST_BLOCK
            1 -> Material.PURPUR_BLOCK
            2 -> Material.END_STONE_BRICKS
            else -> Material.MAGENTA_CONCRETE
        }
        height <= 180 -> "👁 Руины Скалка" to when (i % 4) {
            0 -> Material.DEEPSLATE_TILES
            1 -> Material.SCULK_CATALYST
            2 -> Material.SCULK
            else -> Material.BLUE_CONCRETE
        }
        else -> "⚡ Небесный Трон Богов" to when (i % 4) {
            0 -> Material.DIAMOND_BLOCK
            1 -> Material.CRYING_OBSIDIAN
            2 -> Material.GOLD_BLOCK
            else -> Material.NETHERITE_BLOCK
        }
    }

    private fun clearPreviousCourse(baseY: Int) {
        slimePads.clear()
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
    }

    fun buildCourse() {
        val baseY = plugin.config.getInt("island-y", 100)
        clearPreviousCourse(baseY)

        for (ent in world.entities) {
            if (ent is TextDisplay && ent.scoreboardTags.contains(HOLO_TAG)) {
                ent.remove()
            }
        }

        // 1. Start Bridge & Arch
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
            Location(world, 0.5, baseY + 3.2, 7.5),
            Component.text("🏔 ONLY UP! МЕГА-ПАРКУР ДО НЕБА (Y=101 → 310) 🏔\n", NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(Component.text("Лестницы • Перила • Цепи • Батуты • Лёд • 10 Чекпоинтов!\n", NamedTextColor.AQUA))
                .append(Component.text("Приз на вершине: ", NamedTextColor.YELLOW))
                .append(Component.text("+100,000 ⛃ + 2 Алм. блока + 2 Обломка + Тотем!\n", NamedTextColor.GOLD, TextDecoration.BOLD))
                .append(Component.text("Команды: /parkour · /parkour cp · /parkour top", NamedTextColor.GRAY)),
        )

        // 2. Build all Only Up! 3D obstacles
        for ((idx, step) in steps.withIndex()) {
            val sx = step.x
            val sy = step.y
            val sz = step.z

            when (step.style) {
                StepStyle.CHECKPOINT -> {
                    for (dx in -1..1) {
                        for (dz in -1..1) {
                            val m = if (dx == 0 && dz == 0) Material.EMERALD_BLOCK else Material.GOLD_BLOCK
                            world.getBlockAt(sx + dx, sy, sz + dz).type = m
                        }
                    }
                    world.getBlockAt(sx - 1, sy + 1, sz - 1).type = Material.SOUL_LANTERN
                    world.getBlockAt(sx + 1, sy + 1, sz + 1).type = Material.SOUL_LANTERN
                    world.getBlockAt(sx, sy + 1, sz).type = Material.LIGHT_WEIGHTED_PRESSURE_PLATE
                    spawnHolo(
                        Location(world, sx + 0.5, sy + 2.8, sz + 0.5),
                        Component.text("★ ЧЕКПОИНТ ${step.checkpointIndex}/10 ★ (Высота ${sy}м)\n", NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text("Зона: ", NamedTextColor.GRAY))
                            .append(Component.text(steps.getOrNull(idx + 1)?.zoneName ?: step.zoneName, NamedTextColor.AQUA)),
                    )
                }
                StepStyle.FINISH -> {
                    for (dx in -4..4) {
                        for (dz in -4..4) {
                            val d2 = dx * dx + dz * dz
                            if (d2 > 20) continue
                            val m = when {
                                dx == 0 && dz == 0 -> Material.BEACON
                                kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dz) <= 1 -> Material.DIAMOND_BLOCK
                                d2 >= 15 -> Material.OBSIDIAN
                                else -> Material.GOLD_BLOCK
                            }
                            world.getBlockAt(sx + dx, sy, sz + dz).type = m
                            if (kotlin.math.abs(dx) <= 1 && kotlin.math.abs(dz) <= 1) {
                                world.getBlockAt(sx + dx, sy - 1, sz + dz).type = Material.IRON_BLOCK
                            }
                        }
                    }
                    for (px in listOf(-3, 3)) {
                        for (pz in listOf(-3, 3)) {
                            for (py in 1..5) {
                                world.getBlockAt(sx + px, sy + py, sz + pz).type = Material.QUARTZ_PILLAR
                            }
                            world.getBlockAt(sx + px, sy + 6, sz + pz).type = Material.SEA_LANTERN
                        }
                    }
                    spawnHolo(
                        Location(world, sx + 0.5, sy + 3.6, sz + 0.5),
                        Component.text("🏆 ONLY UP! ВЕРШИНА МИРА (Y=$sy)! 🏆\n", NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text("Наступи на алмазный маяк и забери главный приз:\n", NamedTextColor.WHITE))
                            .append(Component.text("+100,000 ⛃ • 2 Алм. блока • 2 Древних обломка • Тотем!", NamedTextColor.GREEN, TextDecoration.BOLD)),
                    )
                }
                StepStyle.LADDER_PILLAR -> {
                    // 3-block vertical pillar with ladders on all 4 sides!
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
                    // Narrow Only-Up railing beam (3 blocks of fences / iron bars / end rods!)
                    val railMat = when {
                        sy <= 160 -> Material.OAK_FENCE
                        sy <= 220 -> Material.IRON_BARS
                        sy <= 270 -> Material.NETHER_BRICK_FENCE
                        else -> Material.END_ROD
                    }
                    world.getBlockAt(sx, sy, sz).type = railMat
                    world.getBlockAt(sx + 1, sy, sz).type = railMat
                    world.getBlockAt(sx, sy - 1, sz).type = step.mat
                }
                StepStyle.SLIME_BOUNCE -> {
                    // Slime trampoline pad with glowing border!
                    world.getBlockAt(sx, sy, sz).type = Material.SLIME_BLOCK
                    world.getBlockAt(sx + 1, sy, sz).type = Material.YELLOW_CONCRETE
                    world.getBlockAt(sx - 1, sy, sz).type = Material.YELLOW_CONCRETE
                    world.getBlockAt(sx, sy, sz + 1).type = Material.BLACK_CONCRETE
                    world.getBlockAt(sx, sy, sz - 1).type = Material.BLACK_CONCRETE
                    world.getBlockAt(sx, sy - 1, sz).type = Material.EMERALD_BLOCK
                    slimePads.add("$sx,$sy,$sz")
                }
                StepStyle.TRAPDOOR_SHELF -> {
                    // Hanging chain from above + top trapdoor ledge!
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
                    // 3-block Blue Ice speedrun jump pad!
                    world.getBlockAt(sx, sy, sz).type = Material.BLUE_ICE
                    world.getBlockAt(sx + 1, sy, sz).type = Material.BLUE_ICE
                    world.getBlockAt(sx, sy, sz + 1).type = Material.PACKED_ICE
                    world.getBlockAt(sx, sy - 1, sz).type = Material.SEA_LANTERN
                }
                StepStyle.MINI_ARCH -> {
                    // Decorative 3D Only-Up floating arch/scaffold you jump across!
                    for (dx in -1..1) {
                        world.getBlockAt(sx + dx, sy, sz).type = step.mat
                    }
                    for (dy in 1..3) {
                        world.getBlockAt(sx - 1, sy + dy, sz).type = Material.OAK_FENCE
                        world.getBlockAt(sx + 1, sy + dy, sz).type = Material.OAK_FENCE
                    }
                    for (dx in -1..1) {
                        world.getBlockAt(sx + dx, sy + 4, sz).type = Material.POLISHED_DEEPSLATE_SLAB
                    }
                    world.getBlockAt(sx, sy + 3, sz).type = Material.LANTERN
                }
                StepStyle.NORMAL -> {
                    world.getBlockAt(sx, sy, sz).type = step.mat
                    if (idx % 3 == 0) {
                        world.getBlockAt(sx + 1, sy, sz).type = step.mat
                    }
                    if (idx % 5 == 0) {
                        world.getBlockAt(sx, sy - 1, sz).type = Material.GLOWSTONE
                    }
                }
            }
        }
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
        td.backgroundColor = Color.fromARGB(165, 10, 14, 24)
        td.transformation = Transformation(Vector3f(0f, 0f, 0f), AxisAngle4f(), Vector3f(1.1f, 1.1f, 1.1f), AxisAngle4f())
    }

    fun startLoop() {
        val baseY = plugin.config.getInt("island-y", 100)
        val checkpoints = steps.filter { it.checkpointIndex in 1..10 }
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

                // Slime trampoline launch!
                val belowKey = "$bx,${by - 1},$bz"
                if (slimePads.contains(belowKey)) {
                    val cd = slimeBounceCd[p.uniqueId] ?: 0L
                    if (now >= cd) {
                        slimeBounceCd[p.uniqueId] = now + 700L
                        val dir = l.direction.setY(0.0)
                        val boost = if (dir.lengthSquared() > 0.01) dir.normalize().multiply(0.32) else Vector(0.0, 0.0, 0.0)
                        p.velocity = Vector(boost.x, 1.05, boost.z)
                        p.playSound(l, Sound.ENTITY_SLIME_JUMP, 1.0f, 1.25f)
                        world.spawnParticle(Particle.HAPPY_VILLAGER, l, 12, 0.4, 0.2, 0.4, 0.04)
                    }
                }

                val run = activeRuns[p.uniqueId]

                // 1. Auto-start trigger
                if (run == null && by >= baseY + 1 && ((kotlin.math.abs(bx) <= 2 && bz in 6..10 && by <= baseY + 3) || (by >= baseY + 2 && (bx * bx + bz * bz) >= 64))) {
                    activeRuns[p.uniqueId] = RunState(now, 0, startLocation)
                    if (!p.isOp) {
                        p.isFlying = false
                        p.allowFlight = false
                    }
                    p.playSound(l, Sound.BLOCK_NOTE_BLOCK_PLING, 0.9f, 1.4f)
                    p.sendActionBar(Component.text("🏔 ONLY UP! СТАРТ — поднимись до Y=310 (10 чекпоинтов)!", NamedTextColor.GREEN, TextDecoration.BOLD))
                    continue
                }

                // Fall off spawn/parkour without active run -> rescue to /spawn (NOT island!)
                if (run == null) {
                    if (l.y < baseY - 12.0) {
                        p.fallDistance = 0f
                        p.teleport(world.spawnLocation)
                        p.playSound(world.spawnLocation, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f)
                        p.sendActionBar(Component.text("✦ Вы упали на спавне — возврат на /spawn", NamedTextColor.AQUA))
                    }
                    continue
                }

                // Live Only-Up Altitude HUD every 1s (5 ticks of 4-tick loop)
                if (tickCounter % 5 == 0) {
                    val alt = by.coerceIn(baseY, finish.y)
                    p.sendActionBar(
                        Component.text("🏔 ONLY UP ", NamedTextColor.GOLD, TextDecoration.BOLD)
                            .append(Component.text("Высота: ${alt}м/${finish.y}м ", NamedTextColor.AQUA))
                            .append(Component.text("• Чекпоинт ${run.checkpoint}/10 ", NamedTextColor.GREEN))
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

                // 3. Auto fall-rescue: checkpoint 1..10 -> back to checkpoint; checkpoint 0 -> back to /spawn!
                if (l.y < run.lastCheckLoc.y - 8.5 || l.y < baseY - 8.0) {
                    p.fallDistance = 0f
                    if (run.checkpoint >= 1) {
                        p.teleport(run.lastCheckLoc)
                        p.playSound(run.lastCheckLoc, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.3f)
                        p.sendActionBar(Component.text("↺ Возврат на чекпоинт ${run.checkpoint}/10 · Выйти: /parkour leave", NamedTextColor.YELLOW))
                    } else {
                        activeRuns.remove(p.uniqueId)
                        p.teleport(world.spawnLocation)
                        p.playSound(world.spawnLocation, Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.2f)
                        p.sendActionBar(Component.text("↺ Вы упали с паркура — возврат на /spawn!", NamedTextColor.YELLOW))
                    }
                    continue
                }

                // 4. Checkpoint checks (1..10)
                for (cp in checkpoints) {
                    if (run.checkpoint < cp.checkpointIndex
                        && kotlin.math.abs(bx - cp.x) <= 3
                        && kotlin.math.abs(bz - cp.z) <= 3
                        && kotlin.math.abs(by - (cp.y + 1)) <= 2
                    ) {
                        run.checkpoint = cp.checkpointIndex
                        run.lastCheckLoc = Location(world, cp.x + 0.5, cp.y + 1.1, cp.z + 0.5, l.yaw, 0f)
                        p.playSound(l, Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.35f)
                        world.spawnParticle(Particle.TOTEM_OF_UNDYING, l.clone().add(0.0, 1.0, 0.0), 18, 0.5, 0.5, 0.5, 0.06)
                        p.sendMessage(
                            Component.text("★ [ONLY UP!] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                                .append(Component.text("Чекпоинт ${cp.checkpointIndex}/10 сохранён! ", NamedTextColor.GREEN))
                                .append(Component.text("Высота Y=${cp.y}м • Время: ${formatTime(now - run.startedAt)}", NamedTextColor.AQUA)),
                        )
                    }
                }

                // 5. Finish check at Y=310!
                if (run.checkpoint >= 10
                    && kotlin.math.abs(bx - finish.x) <= 4
                    && kotlin.math.abs(bz - finish.z) <= 4
                    && kotlin.math.abs(by - (finish.y + 1)) <= 2
                ) {
                    activeRuns.remove(p.uniqueId)
                    val elapsed = now - run.startedAt
                    val timeStr = formatTime(elapsed)

                    val prev = records[p.uniqueId.toString()]
                    val isNewRecord = prev == null || elapsed < prev.bestMs
                    if (isNewRecord) {
                        records[p.uniqueId.toString()] = ParkourRecord(p.name, elapsed)
                        save()
                    }

                    val cdUntil = rewardCooldowns[p.uniqueId] ?: 0L
                    if (now >= cdUntil) {
                        rewardCooldowns[p.uniqueId] = now + REWARD_COOLDOWN_MS
                        economy.deposit(p.uniqueId, 100_000L)
                        p.inventory.addItem(
                            ItemStack(Material.DIAMOND_BLOCK, 2),
                            ItemStack(Material.ANCIENT_DEBRIS, 2),
                            ItemStack(Material.TOTEM_OF_UNDYING, 1),
                        )
                        Bukkit.broadcast(
                            Component.text("🏆 [ONLY UP! SKYBLOCK] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                                .append(Component.text(p.name, NamedTextColor.YELLOW, TextDecoration.BOLD))
                                .append(Component.text(" покорил ВЕРШИНУ МИРА (Y=${finish.y}м) за ", NamedTextColor.WHITE))
                                .append(Component.text(timeStr, NamedTextColor.AQUA, TextDecoration.BOLD))
                                .append(Component.text(" и получил ", NamedTextColor.WHITE))
                                .append(Component.text("+100,000 ⛃ + 2 Алм. блока + 2 Обломка + Тотем!", NamedTextColor.GREEN, TextDecoration.BOLD)),
                        )
                    } else {
                        economy.deposit(p.uniqueId, 5_000L)
                        p.sendMessage(
                            Component.text("🏆 Вы снова покорили Only Up! за $timeStr! ", NamedTextColor.GOLD)
                                .append(Component.text("+5,000 ⛃", NamedTextColor.GREEN))
                                .append(if (isNewRecord) Component.text(" (НОВЫЙ РЕКОРД!)", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD) else Component.empty()),
                        )
                    }

                    p.playSound(l, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f)
                    for (fx in listOf(-2, 0, 2)) {
                        val fw = world.spawnEntity(l.clone().add(fx.toDouble(), 1.5, 0.0), EntityType.FIREWORK_ROCKET) as Firework
                        val fm = fw.fireworkMeta
                        fm.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR).withColor(Color.YELLOW, Color.AQUA, Color.FUCHSIA).trail(true).build())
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
            sender.sendMessage(Component.text("🏆 Топ-5 покорителей ONLY UP! (Y=101 → 310):", NamedTextColor.GOLD, TextDecoration.BOLD))
            if (top.isEmpty()) {
                sender.sendMessage(Component.text("  Пока никто не дошёл до вершины — стань первым! (/parkour)", NamedTextColor.GRAY))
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
                    player.sendMessage(Component.text("↺ Телепортация на чекпоинт ${run.checkpoint}/10.", NamedTextColor.AQUA))
                } else {
                    player.fallDistance = 0f
                    player.teleport(startLocation)
                }
            }
            else -> {
                player.fallDistance = 0f
                player.teleport(startLocation)
                player.sendMessage(Component.text("🏔 Телепортация на старт ONLY UP! (лестницы, перила, батуты до Y=310)!", NamedTextColor.GREEN))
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
