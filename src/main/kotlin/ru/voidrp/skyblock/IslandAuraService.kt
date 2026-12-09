package ru.voidrp.skyblock

import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.WeatherType
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

class IslandAuraService(
    private val plugin: VoidRpSkyblockPlugin,
    private val manager: IslandManager,
) {
    fun start() {
        Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            for (player in Bukkit.getOnlinePlayers()) {
                val loc = player.location
                val isSkyWorld = loc.world?.name == manager.world.name
                val island = if (isSkyWorld) manager.getIslandAt(loc.blockX, loc.blockZ) else null
                val isMemberHere = island != null && island.isMember(player.uniqueId)

                // 1. Passive aura buffs on own island
                if (isMemberHere && island != null) {
                    val aura = island.upgrades.safeAura()
                    if (aura >= 1) {
                        val speedAmp = if (aura >= 7) 1 else 0
                        player.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 100, speedAmp, true, false, false))
                        player.addPotionEffect(PotionEffect(PotionEffectType.NIGHT_VISION, 300, 0, true, false, false))
                    }
                    if (aura >= 4) {
                        val hasteAmp = if (aura >= 7) 1 else 0
                        player.addPotionEffect(PotionEffect(PotionEffectType.HASTE, 100, hasteAmp, true, false, false))
                    }
                    if (aura >= 10) {
                        player.addPotionEffect(PotionEffect(PotionEffectType.REGENERATION, 100, 0, true, false, false))
                    }
                }

                // 2. Island flight (/is fly) — only on own island with auraLevel >= 10
                if (player.gameMode == GameMode.SURVIVAL || player.gameMode == GameMode.ADVENTURE) {
                    val canFlyHere = isMemberHere && island != null && island.upgrades.safeAura() >= 10 && island.safeFlyEnabled()
                    if (canFlyHere) {
                        if (!player.allowFlight) player.allowFlight = true
                    } else {
                        if (player.allowFlight) {
                            player.isFlying = false
                            player.allowFlight = false
                        }
                    }
                }

                // 3. Per-island personal time & weather
                if (island != null) {
                    val cTime = island.customTime
                    if (cTime != null) {
                        player.setPlayerTime(cTime, false)
                    } else if (!player.isPlayerTimeRelative) {
                        player.resetPlayerTime()
                    }
                    when (island.customWeather?.lowercase()) {
                        "clear" -> player.setPlayerWeather(WeatherType.CLEAR)
                        "rain" -> player.setPlayerWeather(WeatherType.DOWNFALL)
                        else -> if (player.playerWeather != null) player.resetPlayerWeather()
                    }
                } else {
                    if (!player.isPlayerTimeRelative) player.resetPlayerTime()
                    if (player.playerWeather != null) player.resetPlayerWeather()
                }
            }
        }, 40L, 40L)
    }
}
