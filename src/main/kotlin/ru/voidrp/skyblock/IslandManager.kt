package ru.voidrp.skyblock

import com.google.gson.GsonBuilder
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Chest
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class IslandManager(
    private val plugin: VoidRpSkyblockPlugin,
    val world: World,
    val netherWorld: World,
) {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val dataFile = File(plugin.dataFolder, "islands.json")

    private var store = IslandStoreData()
    private val byId = ConcurrentHashMap<String, Island>()
    private val byMember = ConcurrentHashMap<String, Island>()
    private val pendingInvites = ConcurrentHashMap<UUID, Pair<String, Long>>() // invitee -> (islandId, expiresAt)

    private val spacing get() = plugin.config.getInt("island-spacing", 512)
    private val defaultRadius get() = plugin.config.getInt("default-radius", 64)
    private val islandY get() = plugin.config.getInt("island-y", 100)

    fun load() {
        if (!dataFile.exists()) {
            save()
            return
        }
        runCatching {
            val loaded = gson.fromJson(dataFile.readText(Charsets.UTF_8), IslandStoreData::class.java)
            if (loaded != null) {
                store = loaded
                rebuildIndex()
            }
        }.onFailure {
            plugin.logger.severe("Failed to load islands.json: ${it.message}")
        }
    }

    private fun rebuildIndex() {
        byId.clear()
        byMember.clear()
        for (isl in store.islands) {
            byId[isl.id] = isl
            byMember[isl.ownerUuid] = isl
            for (m in isl.members.keys) {
                byMember[m] = isl
            }
        }
    }

    @Synchronized
    fun save() {
        plugin.dataFolder.mkdirs()
        val tmp = File(plugin.dataFolder, "islands.json.tmp")
        tmp.writeText(gson.toJson(store), Charsets.UTF_8)
        Files.move(tmp.toPath(), dataFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun getIsland(uuid: UUID): Island? = byMember[uuid.toString()]

    fun getIslandById(id: String): Island? = byId[id]

    fun getIslandAt(x: Int, z: Int): Island? {
        for (isl in store.islands) {
            if (isl.contains(x, z)) return isl
        }
        return null
    }

    fun findByOwnerName(name: String): Island? {
        return store.islands.firstOrNull { it.ownerName.equals(name, ignoreCase = true) }
    }

    fun topIslands(limit: Int = 10): List<Island> {
        return store.islands.sortedWith(compareByDescending<Island> { it.level }.thenByDescending { it.blocksBroken }).take(limit)
    }

    fun createIsland(player: Player, mode: IslandMode): Island {
        val existing = getIsland(player.uniqueId)
        if (existing != null) return existing

        val slot = store.nextSlotIndex++
        val (gx, gz) = spiralCoord(slot)
        val cx = gx * spacing
        val cz = gz * spacing
        val cy = islandY

        val island = Island(
            id = UUID.randomUUID().toString().substring(0, 8),
            ownerUuid = player.uniqueId.toString(),
            ownerName = player.name,
            mode = mode,
            gridX = gx,
            gridZ = gz,
            centerX = cx,
            centerY = cy,
            centerZ = cz,
            homeX = cx + 0.5,
            homeY = (cy + 1).toDouble(),
            homeZ = cz + 0.5,
            radius = defaultRadius,
        )

        buildStarterStructure(island)
        store.islands.add(island)
        byId[island.id] = island
        byMember[island.ownerUuid] = island
        save()
        return island
    }

    private fun buildStarterStructure(island: Island) {
        val cx = island.centerX
        val cy = island.centerY
        val cz = island.centerZ

        // Clear small starter area first
        for (dx in -4..4) {
            for (dy in -4..7) {
                for (dz in -4..4) {
                    world.getBlockAt(cx + dx, cy + dy, cz + dz).type = Material.AIR
                }
            }
        }

        if (island.mode == IslandMode.ONEBLOCK) {
            // Single regenerating grass block at (cx, cy, cz)
            world.getBlockAt(cx, cy, cz).type = Material.GRASS_BLOCK
            island.homeX = cx + 0.5
            island.homeY = (cy + 1).toDouble()
            island.homeZ = cz + 0.5
        } else {
            // Classic SkyBlock L-shaped island + oak tree + starter chest
            for (dx in -1..1) {
                for (dz in -1..1) {
                    world.getBlockAt(cx + dx, cy, cz + dz).type = Material.GRASS_BLOCK
                    world.getBlockAt(cx + dx, cy - 1, cz + dz).type = Material.DIRT
                    world.getBlockAt(cx + dx, cy - 2, cz + dz).type = Material.DIRT
                }
            }
            world.getBlockAt(cx, cy - 3, cz).type = Material.BEDROCK

            // Side extension for tree
            for (dx in 2..3) {
                for (dz in -1..1) {
                    world.getBlockAt(cx + dx, cy, cz + dz).type = Material.GRASS_BLOCK
                    world.getBlockAt(cx + dx, cy - 1, cz + dz).type = Material.DIRT
                }
            }
            // Oak tree at (cx + 3, cy + 1, cz)
            for (dy in 1..4) {
                world.getBlockAt(cx + 3, cy + dy, cz).type = Material.OAK_LOG
            }
            for (lx in 2..4) {
                for (lz in -1..1) {
                    for (ly in 3..4) {
                        if (lx == 3 && lz == 0) continue
                        world.getBlockAt(cx + lx, cy + ly, cz + lz).type = Material.OAK_LEAVES
                    }
                }
            }
            world.getBlockAt(cx + 3, cy + 5, cz).type = Material.OAK_LEAVES

            // Starter chest at (cx - 1, cy + 1, cz)
            val chestBlock = world.getBlockAt(cx - 1, cy + 1, cz)
            chestBlock.type = Material.CHEST
            val chest = chestBlock.state as? Chest
            chest?.blockInventory?.addItem(
                ItemStack(Material.LAVA_BUCKET, 1),
                ItemStack(Material.ICE, 2),
                ItemStack(Material.OAK_SAPLING, 2),
                ItemStack(Material.WHEAT_SEEDS, 4),
                ItemStack(Material.BONE_MEAL, 6),
                ItemStack(Material.BREAD, 6),
                ItemStack(Material.TORCH, 8),
            )
            island.homeX = cx + 0.5
            island.homeY = (cy + 1).toDouble()
            island.homeZ = cz + 0.5
        }
    }

    fun homeLocation(island: Island): Location {
        return Location(world, island.homeX, island.homeY, island.homeZ, island.homeYaw, island.homePitch)
    }

    fun netherHomeLocation(island: Island): Location {
        return Location(netherWorld, island.centerX + 0.5, (island.centerY + 1).toDouble(), island.centerZ + 0.5, 90f, 0f)
    }

    /** Clears a newly generated vanilla Nether chunk to pure void AIR (workaround for Paper 26.4 NoiseBasedChunkGenerator delegate). */
    fun clearNetherChunkIfVanilla(chunk: org.bukkit.Chunk) {
        if (chunk.world.uid != netherWorld.uid) return
        if (chunk.getBlock(0, 127, 0).type != Material.BEDROCK && chunk.getBlock(0, 0, 0).type != Material.BEDROCK) return
        for (x in 0..15) {
            for (z in 0..15) {
                for (y in 0..127) {
                    val b = chunk.getBlock(x, y, z)
                    if (!b.type.isAir) b.setType(Material.AIR, false)
                }
            }
        }
    }

    /** Generates a SkyBlock-style Nether island on first visit at (centerX, centerY, centerZ) in skyblock_nether. */
    fun ensureNetherIsland(island: Island): Boolean {
        val cx = island.centerX
        val cy = island.centerY
        val cz = island.centerZ

        // Ensure surrounding 3x3 chunks are pure void before checking/building
        val chX = cx shr 4
        val chZ = cz shr 4
        for (dx in -2..2) {
            for (dz in -2..2) {
                clearNetherChunkIfVanilla(netherWorld.getChunkAt(chX + dx, chZ + dz))
            }
        }

        if (netherWorld.getBlockAt(cx, cy - 3, cz).type == Material.BEDROCK) {
            // Ensure standing blocks are safe even if players broke them
            if (netherWorld.getBlockAt(cx, cy, cz).type.isAir) {
                netherWorld.getBlockAt(cx, cy, cz).type = Material.NETHERRACK
            }
            return false
        }

        // Clear small volume first
        for (dx in -5..5) {
            for (dy in -4..7) {
                for (dz in -5..5) {
                    netherWorld.getBlockAt(cx + dx, cy + dy, cz + dz).type = Material.AIR
                }
            }
        }

        // Main rounded 7x7 Nether island crust + under-layers
        for (dx in -3..3) {
            for (dz in -3..3) {
                val dist2 = dx * dx + dz * dz
                if (dist2 > 13) continue
                val topMat = when {
                    dx == -2 && dz == -1 -> Material.SOUL_SAND
                    dx == -2 && dz == 0 -> Material.SOUL_SAND
                    dx == -2 && dz == 1 -> Material.SOUL_SOIL
                    dx <= -1 && dz >= 1 -> Material.CRIMSON_NYLIUM
                    dx <= -1 && dz <= -1 -> Material.WARPED_NYLIUM
                    dx == 0 && dz == 0 -> Material.POLISHED_BLACKSTONE
                    else -> Material.NETHERRACK
                }
                netherWorld.getBlockAt(cx + dx, cy, cz + dz).type = topMat

                if (dist2 <= 9) {
                    val midMat = when {
                        dx == 1 && dz == -1 -> Material.NETHER_QUARTZ_ORE
                        dx == -1 && dz == 1 -> Material.NETHER_QUARTZ_ORE
                        dx == 1 && dz == 1 -> Material.NETHER_GOLD_ORE
                        dx == -1 && dz == -1 -> Material.NETHER_GOLD_ORE
                        dx == 0 && dz == -2 -> Material.GLOWSTONE
                        else -> Material.NETHERRACK
                    }
                    netherWorld.getBlockAt(cx + dx, cy - 1, cz + dz).type = midMat
                }
                if (dist2 <= 4) {
                    val lowMat = when {
                        dx == 0 && dz == 1 -> Material.ANCIENT_DEBRIS
                        dx == 1 && dz == 0 -> Material.MAGMA_BLOCK
                        else -> Material.NETHERRACK
                    }
                    netherWorld.getBlockAt(cx + dx, cy - 2, cz + dz).type = lowMat
                }
            }
        }
        netherWorld.getBlockAt(cx, cy - 3, cz).type = Material.BEDROCK

        // Nether wart & fungi accents
        netherWorld.getBlockAt(cx - 2, cy + 1, cz - 1).type = Material.NETHER_WART
        netherWorld.getBlockAt(cx - 2, cy + 1, cz).type = Material.NETHER_WART
        netherWorld.getBlockAt(cx - 1, cy + 1, cz + 2).type = Material.CRIMSON_FUNGUS
        netherWorld.getBlockAt(cx - 1, cy + 1, cz - 2).type = Material.WARPED_FUNGUS
        netherWorld.getBlockAt(cx, cy + 1, cz - 2).type = Material.SOUL_LANTERN

        // Starter Nether chest at (cx - 1, cy + 1, cz)
        val chestBlock = netherWorld.getBlockAt(cx - 1, cy + 1, cz)
        chestBlock.type = Material.CHEST
        (chestBlock.state as? Chest)?.blockInventory?.addItem(
            ItemStack(Material.FLINT_AND_STEEL, 1),
            ItemStack(Material.SHROOMLIGHT, 2),
            ItemStack(Material.QUARTZ, 4),
            ItemStack(Material.NETHER_WART, 2),
            ItemStack(Material.BLAZE_ROD, 1),
            ItemStack(Material.GLOWSTONE_DUST, 4),
        )

        // Working return Nether Portal on east edge: x = cx + 3, z = cz - 1 .. cz + 2, y = cy + 1 .. cy + 5
        val px = cx + 3
        for (pz in (cz - 1)..(cz + 2)) {
            netherWorld.getBlockAt(px, cy, pz).type = Material.OBSIDIAN
            netherWorld.getBlockAt(px, cy + 5, pz).type = Material.OBSIDIAN
        }
        for (py in (cy + 1)..(cy + 4)) {
            netherWorld.getBlockAt(px, py, cz - 1).type = Material.OBSIDIAN
            netherWorld.getBlockAt(px, py, cz + 2).type = Material.OBSIDIAN
        }
        val portalData = org.bukkit.Bukkit.createBlockData(Material.NETHER_PORTAL) as org.bukkit.block.data.Orientable
        portalData.axis = org.bukkit.Axis.Z
        for (py in (cy + 1)..(cy + 4)) {
            netherWorld.getBlockAt(px, py, cz).setBlockData(portalData, false)
            netherWorld.getBlockAt(px, py, cz + 1).setBlockData(portalData, false)
        }
        return true
    }

    fun teleportHome(player: Player, island: Island) {
        // Ensure standing block exists for OneBlock safety
        if (island.mode == IslandMode.ONEBLOCK) {
            val core = world.getBlockAt(island.centerX, island.centerY, island.centerZ)
            if (core.type == Material.AIR) core.type = Material.GRASS_BLOCK
        }
        player.fallDistance = 0f
        player.teleport(homeLocation(island))
    }

    fun invite(island: Island, target: Player) {
        pendingInvites[target.uniqueId] = island.id to (System.currentTimeMillis() + 120_000L)
    }

    fun hasPendingInvite(player: Player): Island? {
        val entry = pendingInvites[player.uniqueId] ?: return null
        if (System.currentTimeMillis() > entry.second) {
            pendingInvites.remove(player.uniqueId)
            return null
        }
        return byId[entry.first]
    }

    fun deleteIsland(player: Player): Boolean {
        val old = getIsland(player.uniqueId) ?: return false
        if (old.ownerUuid != player.uniqueId.toString()) return false
        store.islands.remove(old)
        byId.remove(old.id)
        byMember.remove(old.ownerUuid)
        for (m in old.members.keys) byMember.remove(m)
        save()
        return true
    }

    fun acceptInvite(player: Player, replaceExisting: Boolean = false): Island? {
        val entry = pendingInvites[player.uniqueId] ?: return null
        if (System.currentTimeMillis() > entry.second) {
            pendingInvites.remove(player.uniqueId)
            return null
        }
        val targetIsland = byId[entry.first] ?: run {
            pendingInvites.remove(player.uniqueId)
            return null
        }
        val existing = getIsland(player.uniqueId)
        if (existing != null) {
            if (!replaceExisting) return null
            if (existing.ownerUuid == player.uniqueId.toString()) {
                deleteIsland(player)
            } else {
                leaveIsland(player)
            }
        }
        pendingInvites.remove(player.uniqueId)
        targetIsland.members[player.uniqueId.toString()] = player.name
        byMember[player.uniqueId.toString()] = targetIsland
        save()
        return targetIsland
    }

    fun kickMember(island: Island, memberName: String): Boolean {
        val entry = island.members.entries.firstOrNull { it.value.equals(memberName, ignoreCase = true) } ?: return false
        island.members.remove(entry.key)
        byMember.remove(entry.key)
        save()
        return true
    }

    fun leaveIsland(player: Player): Boolean {
        val island = getIsland(player.uniqueId) ?: return false
        if (island.ownerUuid == player.uniqueId.toString()) return false
        island.members.remove(player.uniqueId.toString())
        byMember.remove(player.uniqueId.toString())
        save()
        return true
    }

    fun resetIsland(player: Player, newMode: IslandMode): Island? {
        val old = getIsland(player.uniqueId) ?: return null
        if (old.ownerUuid != player.uniqueId.toString()) return null
        store.islands.remove(old)
        byId.remove(old.id)
        byMember.remove(old.ownerUuid)
        for (m in old.members.keys) byMember.remove(m)
        return createIsland(player, newMode)
    }

    /** Fast island level calculation sampling blocks around island core (radius up to 32 for instant response). */
    fun recalculateLevel(island: Island): Long {
        var score = 10L + island.blocksBroken / 10L
        val r = minOf(island.radius, 32)
        val minY = maxOf(world.minHeight, island.centerY - 24)
        val maxY = minOf(world.maxHeight - 1, island.centerY + 48)
        for (x in (island.centerX - r)..(island.centerX + r)) {
            for (z in (island.centerZ - r)..(island.centerZ + r)) {
                if (!world.isChunkLoaded(x shr 4, z shr 4)) continue
                for (y in minY..maxY) {
                    val mat = world.getBlockAt(x, y, z).type
                    if (mat == Material.AIR) continue
                    score += blockValue(mat)
                }
            }
        }
        island.level = maxOf(1L, score / 25L)
        return island.level
    }

    private fun blockValue(mat: Material): Long = when (mat) {
        Material.NETHERITE_BLOCK -> 500
        Material.BEACON -> 400
        Material.DIAMOND_BLOCK -> 200
        Material.EMERALD_BLOCK -> 180
        Material.GOLD_BLOCK -> 80
        Material.IRON_BLOCK -> 50
        Material.LAPIS_BLOCK, Material.REDSTONE_BLOCK -> 30
        Material.AMETHYST_BLOCK, Material.OBSIDIAN, Material.CRYING_OBSIDIAN -> 15
        Material.GLOWSTONE, Material.SEA_LANTERN, Material.END_STONE -> 8
        Material.COBBLESTONE, Material.STONE, Material.DIRT, Material.GRASS_BLOCK -> 1
        else -> 2
    }

    private fun spiralCoord(n: Int): Pair<Int, Int> {
        var x = 0
        var z = 0
        var dx = 0
        var dz = -1
        var step = 0
        var leg = 1
        var legDone = 0
        repeat(n) {
            x += dx
            z += dz
            step++
            if (step == leg) {
                step = 0
                val tmp = dx
                dx = -dz
                dz = tmp
                legDone++
                if (legDone == 2) {
                    legDone = 0
                    leg++
                }
            }
        }
        return x to z
    }
}
