package ru.voidrp.skyblock

import net.kyori.adventure.bossbar.BossBar
import org.bukkit.Material
import org.bukkit.entity.EntityType
import org.bukkit.inventory.ItemStack
import kotlin.random.Random

data class WeightedBlock(val material: Material, val weight: Int)

data class OneBlockPhase(
    val id: String,
    val title: String,
    val requiredBlocks: Long,
    val barColor: BossBar.Color,
    val blocks: List<WeightedBlock>,
    val mobs: List<EntityType>,
    val chestLoot: List<Pair<Material, IntRange>>,
    val chestChance: Double = 0.045,
    val mobChance: Double = 0.035,
) {
    private val totalWeight: Int = blocks.sumOf { it.weight }

    fun pickBlock(rng: Random = Random.Default): Material {
        var roll = rng.nextInt(totalWeight)
        for (wb in blocks) {
            roll -= wb.weight
            if (roll < 0) return wb.material
        }
        return blocks.first().material
    }

    fun generateChestLoot(rng: Random = Random.Default): List<ItemStack> {
        val count = rng.nextInt(3, 6)
        return List(count) {
            val (mat, range) = chestLoot[rng.nextInt(chestLoot.size)]
            ItemStack(mat, rng.nextInt(range.first, range.last + 1))
        }
    }
}

object OneBlockPhases {
    val ALL: List<OneBlockPhase> = listOf(
        OneBlockPhase(
            id = "forest",
            title = "I. Лесная долина",
            requiredBlocks = 0L,
            barColor = BossBar.Color.GREEN,
            blocks = listOf(
                WeightedBlock(Material.GRASS_BLOCK, 30),
                WeightedBlock(Material.DIRT, 20),
                WeightedBlock(Material.OAK_LOG, 18),
                WeightedBlock(Material.BIRCH_LOG, 10),
                WeightedBlock(Material.CLAY, 8),
                WeightedBlock(Material.COBBLESTONE, 10),
                WeightedBlock(Material.MELON, 4),
            ),
            mobs = listOf(EntityType.COW, EntityType.SHEEP, EntityType.PIG, EntityType.CHICKEN),
            chestLoot = listOf(
                Material.OAK_SAPLING to 2..4,
                Material.APPLE to 2..5,
                Material.WHEAT_SEEDS to 3..6,
                Material.BONE_MEAL to 4..8,
                Material.TORCH to 4..8,
                Material.WATER_BUCKET to 1..1,
            ),
        ),
        OneBlockPhase(
            id = "caves",
            title = "II. Каменные пещеры",
            requiredBlocks = 150L,
            barColor = BossBar.Color.WHITE,
            blocks = listOf(
                WeightedBlock(Material.STONE, 28),
                WeightedBlock(Material.COBBLESTONE, 18),
                WeightedBlock(Material.COAL_ORE, 18),
                WeightedBlock(Material.IRON_ORE, 14),
                WeightedBlock(Material.COPPER_ORE, 10),
                WeightedBlock(Material.GRAVEL, 6),
                WeightedBlock(Material.ANDESITE, 6),
            ),
            mobs = listOf(EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.BAT),
            chestLoot = listOf(
                Material.COAL to 6..12,
                Material.RAW_IRON to 3..6,
                Material.BREAD to 3..6,
                Material.TORCH to 8..16,
                Material.LAVA_BUCKET to 1..1,
                Material.STRING to 2..5,
            ),
        ),
        OneBlockPhase(
            id = "desert",
            title = "III. Знойная пустыня",
            requiredBlocks = 400L,
            barColor = BossBar.Color.YELLOW,
            blocks = listOf(
                WeightedBlock(Material.SAND, 30),
                WeightedBlock(Material.SANDSTONE, 24),
                WeightedBlock(Material.TERRACOTTA, 14),
                WeightedBlock(Material.GOLD_ORE, 10),
                WeightedBlock(Material.RED_SAND, 10),
                WeightedBlock(Material.DEAD_BUSH, 4),
                WeightedBlock(Material.LAPIS_ORE, 8),
            ),
            mobs = listOf(EntityType.HUSK, EntityType.RABBIT, EntityType.CAMEL),
            chestLoot = listOf(
                Material.CACTUS to 2..4,
                Material.SUGAR_CANE to 2..4,
                Material.GOLD_INGOT to 2..5,
                Material.GLASS to 6..12,
                Material.GUNPOWDER to 2..5,
            ),
        ),
        OneBlockPhase(
            id = "jungle",
            title = "IV. Заросшие джунгли",
            requiredBlocks = 750L,
            barColor = BossBar.Color.GREEN,
            blocks = listOf(
                WeightedBlock(Material.JUNGLE_LOG, 22),
                WeightedBlock(Material.MOSS_BLOCK, 22),
                WeightedBlock(Material.PODZOL, 14),
                WeightedBlock(Material.MUD, 12),
                WeightedBlock(Material.EMERALD_ORE, 8),
                WeightedBlock(Material.REDSTONE_ORE, 12),
                WeightedBlock(Material.MELON, 10),
            ),
            mobs = listOf(EntityType.PANDA, EntityType.PARROT, EntityType.OCELOT, EntityType.SLIME),
            chestLoot = listOf(
                Material.BAMBOO to 4..8,
                Material.COCOA_BEANS to 3..6,
                Material.JUNGLE_SAPLING to 2..4,
                Material.EMERALD to 2..5,
                Material.SLIME_BALL to 2..4,
            ),
        ),
        OneBlockPhase(
            id = "frost",
            title = "V. Снежные пики",
            requiredBlocks = 1200L,
            barColor = BossBar.Color.BLUE,
            blocks = listOf(
                WeightedBlock(Material.SNOW_BLOCK, 24),
                WeightedBlock(Material.PACKED_ICE, 20),
                WeightedBlock(Material.SPRUCE_LOG, 18),
                WeightedBlock(Material.DEEPSLATE_IRON_ORE, 14),
                WeightedBlock(Material.DEEPSLATE_DIAMOND_ORE, 8),
                WeightedBlock(Material.BLUE_ICE, 6),
                WeightedBlock(Material.AMETHYST_BLOCK, 10),
            ),
            mobs = listOf(EntityType.STRAY, EntityType.POLAR_BEAR, EntityType.FOX, EntityType.GOAT),
            chestLoot = listOf(
                Material.DIAMOND to 1..3,
                Material.AMETHYST_SHARD to 4..8,
                Material.SPRUCE_SAPLING to 2..4,
                Material.SWEET_BERRIES to 4..8,
                Material.IRON_INGOT to 4..8,
            ),
        ),
        OneBlockPhase(
            id = "nether",
            title = "VI. Багровый Незер",
            requiredBlocks = 1800L,
            barColor = BossBar.Color.RED,
            blocks = listOf(
                WeightedBlock(Material.NETHERRACK, 26),
                WeightedBlock(Material.BLACKSTONE, 16),
                WeightedBlock(Material.NETHER_QUARTZ_ORE, 18),
                WeightedBlock(Material.NETHER_GOLD_ORE, 14),
                WeightedBlock(Material.GLOWSTONE, 10),
                WeightedBlock(Material.CRIMSON_STEM, 10),
                WeightedBlock(Material.ANCIENT_DEBRIS, 3),
                WeightedBlock(Material.SOUL_SAND, 3),
            ),
            mobs = listOf(EntityType.PIGLIN, EntityType.BLAZE, EntityType.MAGMA_CUBE, EntityType.ZOMBIFIED_PIGLIN),
            chestLoot = listOf(
                Material.NETHER_WART to 3..6,
                Material.BLAZE_ROD to 1..3,
                Material.QUARTZ to 6..12,
                Material.GOLDEN_APPLE to 1..2,
                Material.OBSIDIAN to 3..6,
            ),
        ),
        OneBlockPhase(
            id = "end",
            title = "VII. Пустота Энда",
            requiredBlocks = 2600L,
            barColor = BossBar.Color.PURPLE,
            blocks = listOf(
                WeightedBlock(Material.END_STONE, 32),
                WeightedBlock(Material.PURPUR_BLOCK, 18),
                WeightedBlock(Material.OBSIDIAN, 16),
                WeightedBlock(Material.CRYING_OBSIDIAN, 10),
                WeightedBlock(Material.DEEPSLATE_DIAMOND_ORE, 12),
                WeightedBlock(Material.DEEPSLATE_EMERALD_ORE, 8),
                WeightedBlock(Material.ANCIENT_DEBRIS, 4),
            ),
            mobs = listOf(EntityType.ENDERMAN, EntityType.SHULKER),
            chestLoot = listOf(
                Material.ENDER_PEARL to 2..5,
                Material.CHORUS_FRUIT to 4..8,
                Material.DIAMOND to 2..4,
                Material.EXPERIENCE_BOTTLE to 6..12,
                Material.SHULKER_SHELL to 1..2,
            ),
        ),
        OneBlockPhase(
            id = "voidrp",
            title = "VIII. Эфир VoidRP",
            requiredBlocks = 3600L,
            barColor = BossBar.Color.PINK,
            blocks = listOf(
                WeightedBlock(Material.AMETHYST_BLOCK, 18),
                WeightedBlock(Material.DEEPSLATE_DIAMOND_ORE, 18),
                WeightedBlock(Material.DEEPSLATE_EMERALD_ORE, 14),
                WeightedBlock(Material.GOLD_BLOCK, 10),
                WeightedBlock(Material.IRON_BLOCK, 14),
                WeightedBlock(Material.ANCIENT_DEBRIS, 8),
                WeightedBlock(Material.CRYING_OBSIDIAN, 10),
                WeightedBlock(Material.SEA_LANTERN, 8),
            ),
            mobs = listOf(EntityType.ALLAY, EntityType.BLAZE, EntityType.ENDERMAN),
            chestLoot = listOf(
                Material.NETHERITE_SCRAP to 1..2,
                Material.DIAMOND to 3..6,
                Material.ENCHANTED_GOLDEN_APPLE to 1..1,
                Material.EXPERIENCE_BOTTLE to 10..20,
                Material.TOTEM_OF_UNDYING to 1..1,
            ),
        ),
    )

    fun phaseFor(blocksBroken: Long): Pair<Int, OneBlockPhase> {
        var idx = 0
        for (i in ALL.indices) {
            if (blocksBroken >= ALL[i].requiredBlocks) idx = i
        }
        return idx to ALL[idx]
    }

    fun nextPhase(index: Int): OneBlockPhase? = ALL.getOrNull(index + 1)
}
