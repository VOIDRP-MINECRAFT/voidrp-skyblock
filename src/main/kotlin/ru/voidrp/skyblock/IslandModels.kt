package ru.voidrp.skyblock

import java.util.UUID

enum class IslandMode(val displayName: String) {
    ONEBLOCK("OneBlock"),
    CLASSIC("Классический SkyBlock"),
}

data class PrestigeRankDef(
    val rank: Int,
    val badge: String,
    val title: String,
    val reqLevel: Long,
    val reqBlocks: Long,
    val cost: Long,
    val perkDesc: String,
)

object PrestigeRanks {
    val ALL: List<PrestigeRankDef> = listOf(
        PrestigeRankDef(0, "", "Новичок", 0L, 0L, 0L, "Стартовый ранг острова"),
        PrestigeRankDef(1, "✦ I", "Пионер", 10L, 500L, 5_000L, "Значок ранга + доступ к /is weather"),
        PrestigeRankDef(2, "✦ II", "Строитель", 25L, 2_000L, 15_000L, "Доступ к /is time (вечный день/закат)"),
        PrestigeRankDef(3, "✦ III", "Архитектор", 50L, 5_000L, 40_000L, "Доступ к /is biome (вишня, снег, лес)"),
        PrestigeRankDef(4, "★ IV", "Магнат", 100L, 12_000L, 100_000L, "+10% к очкам уровня острова"),
        PrestigeRankDef(5, "★ V", "Лорд Неба", 200L, 25_000L, 250_000L, "Редкие биомы (Грибной, Незер, Энд)"),
        PrestigeRankDef(6, "❖ VI", "Титан", 350L, 50_000L, 500_000L, "+20% к очкам уровня острова"),
        PrestigeRankDef(7, "❖ VII", "Хранитель Пустоты", 550L, 100_000L, 1_000_000L, "+30% к очкам уровня острова"),
        PrestigeRankDef(8, "♛ VIII", "Владыка Эфира", 850L, 200_000L, 2_500_000L, "+45% к очкам уровня острова"),
        PrestigeRankDef(9, "♛ IX", "Легенда VoidRP", 1_500L, 500_000L, 5_000_000L, "+60% к очкам уровня и золотой статус в топе"),
    )

    fun of(rank: Int): PrestigeRankDef = ALL[rank.coerceIn(0, ALL.lastIndex)]
    fun next(rank: Int): PrestigeRankDef? = ALL.getOrNull(rank + 1)

    fun levelMultiplier(rank: Int): Double = when (rank) {
        4, 5 -> 1.10
        6 -> 1.20
        7 -> 1.30
        8 -> 1.45
        9 -> 1.60
        else -> 1.0
    }
}

data class PvpZone(
    var minX: Int,
    var minY: Int,
    var minZ: Int,
    var maxX: Int,
    var maxY: Int,
    var maxZ: Int,
    var enabled: Boolean = false,
) {
    fun contains(x: Int, y: Int, z: Int): Boolean {
        return x in minX..maxX && y in minY..maxY && z in minZ..maxZ
    }
}

data class SavedHome(
    val worldName: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
)

data class GuestPerms(
    var useDoorsButtons: Boolean = true,
    var openContainers: Boolean = false,
    var damageMobs: Boolean = false,
)

data class IslandUpgrades(
    var borderLevel: Int = 1,     // 1..15 -> radius 64..384 (128x128..768x768)
    var oreLevel: Int = 1,        // 1..20 -> ore / chest chance boost, 10+ unlocks ancient debris
    var coopLevel: Int = 1,       // 1..10 -> max members 2..20
    var growthLevel: Int = 1,     // 1..15 -> bonus crop growth chance
    var auraLevel: Int? = 0,      // 0..10 -> island passive buffs, 10 unlocks /is fly
    var tradeLevel: Int? = 0,     // 0..15 -> +3% per level to /shop & /sellall (up to +45%)
    var magnetLevel: Int? = 0,    // 0..5 -> 1..4 auto-pickup drops, 5 auto-smelt ores
    var auctionLevel: Int? = 0,   // 0..10 -> max /ah slots 5..15 + quest reward bonus
) {
    fun safeAura(): Int = (auraLevel ?: 0).coerceIn(0, 10)
    fun safeTrade(): Int = (tradeLevel ?: 0).coerceIn(0, 15)
    fun safeMagnet(): Int = (magnetLevel ?: 0).coerceIn(0, 5)
    fun safeAuction(): Int = (auctionLevel ?: 0).coerceIn(0, 10)

    fun radiusForBorder(): Int {
        val lvl = borderLevel.coerceIn(1, 15)
        return (64 + (lvl - 1) * 24).coerceAtMost(384)
    }

    fun maxMembers(): Int {
        val lvl = coopLevel.coerceIn(1, 10)
        return 2 + (lvl - 1) * 2
    }

    /** Personal /sethome slots per island member (scales with island border upgrade 1..10). */
    fun maxHomes(): Int = borderLevel.coerceIn(1, 10)

    fun tradeMultiplier(): Double = 1.0 + safeTrade() * 0.03
    fun maxAuctionSlots(): Int = 5 + safeAuction()
    fun questRewardMultiplier(): Double = 1.0 + safeAuction() * 0.05
}

data class Island(
    val id: String,
    val ownerUuid: String,
    var ownerName: String,
    val mode: IslandMode,
    val gridX: Int,
    val gridZ: Int,
    val centerX: Int,
    val centerY: Int,
    val centerZ: Int,
    var homeX: Double,
    var homeY: Double,
    var homeZ: Double,
    var homeYaw: Float = 0f,
    var homePitch: Float = 0f,
    var radius: Int = 64,
    var blocksBroken: Long = 0L,
    var phaseIndex: Int = 0,
    var level: Long = 1L,
    var publicVisit: Boolean = true,
    var customName: String? = "",
    val members: MutableMap<String, String> = mutableMapOf(),
    val upgrades: IslandUpgrades = IslandUpgrades(),
    var guestPerms: GuestPerms? = GuestPerms(),
    var pvpZone: PvpZone? = null,
    var bankBalance: Long? = 0L,
    var prestigeRank: Int? = 0,
    var customBiome: String? = "",
    var customTime: Long? = null,
    var customWeather: String? = "",
    var flyEnabled: Boolean? = false,
    var playerHomes: MutableMap<String, MutableMap<String, SavedHome>>? = mutableMapOf(),
    val createdAt: Long = System.currentTimeMillis(),
) {
    fun homesFor(uuid: UUID): MutableMap<String, SavedHome> {
        val map = playerHomes ?: mutableMapOf<String, MutableMap<String, SavedHome>>().also { playerHomes = it }
        return map.getOrPut(uuid.toString()) { mutableMapOf() }
    }
    fun safeBank(): Long = (bankBalance ?: 0L).coerceAtLeast(0L)
    fun safePrestige(): Int = (prestigeRank ?: 0).coerceIn(0, PrestigeRanks.ALL.lastIndex)
    fun safeFlyEnabled(): Boolean = flyEnabled == true

    fun displayTitle(): String {
        val base = customName?.takeIf { it.isNotBlank() } ?: "Остров $ownerName"
        val badge = PrestigeRanks.of(safePrestige()).badge
        return if (badge.isNotEmpty()) "$badge $base" else base
    }

    fun isMember(uuid: UUID): Boolean {
        val key = uuid.toString()
        return ownerUuid == key || members.containsKey(key)
    }

    fun contains(x: Int, z: Int): Boolean {
        return kotlin.math.abs(x - centerX) <= radius && kotlin.math.abs(z - centerZ) <= radius
    }

    fun isOneBlockCore(x: Int, y: Int, z: Int): Boolean {
        return mode == IslandMode.ONEBLOCK && x == centerX && y == centerY && z == centerZ
    }
}

data class IslandStoreData(
    var nextSlotIndex: Int = 1,
    val islands: MutableList<Island> = mutableListOf(),
)
