package ru.voidrp.skyblock

import java.util.UUID

enum class IslandMode(val displayName: String) {
    ONEBLOCK("OneBlock"),
    CLASSIC("Классический SkyBlock"),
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

data class GuestPerms(
    var useDoorsButtons: Boolean = true,
    var openContainers: Boolean = false,
    var damageMobs: Boolean = false,
)

data class IslandUpgrades(
    var borderLevel: Int = 1,   // 1..5 -> radius 64, 96, 128, 160, 192
    var oreLevel: Int = 1,      // 1..5 -> ore / chest chance boost
    var coopLevel: Int = 1,     // 1..5 -> max members 2, 4, 6, 8, 12
    var growthLevel: Int = 1,   // 1..5 -> bonus crop growth chance
) {
    fun radiusForBorder(): Int = when (borderLevel.coerceIn(1, 5)) {
        1 -> 64
        2 -> 96
        3 -> 128
        4 -> 160
        else -> 192
    }

    fun maxMembers(): Int = when (coopLevel.coerceIn(1, 5)) {
        1 -> 2
        2 -> 4
        3 -> 6
        4 -> 8
        else -> 12
    }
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
    val createdAt: Long = System.currentTimeMillis(),
) {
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
