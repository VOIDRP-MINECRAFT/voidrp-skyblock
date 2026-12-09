package ru.voidrp.skyblock

import org.bukkit.Bukkit
import org.bukkit.World
import org.bukkit.WorldCreator
import org.bukkit.generator.ChunkGenerator
import org.bukkit.plugin.java.JavaPlugin

class VoidRpSkyblockPlugin : JavaPlugin() {
    lateinit var islandManager: IslandManager
        private set
    lateinit var economyManager: EconomyManager
        private set
    lateinit var backendSync: BackendSyncService
        private set

    override fun getDefaultWorldGenerator(worldName: String, id: String?): ChunkGenerator {
        return VoidChunkGenerator()
    }

    override fun onEnable() {
        saveDefaultConfig()

        val worldName = config.getString("world-name", "skyblock_world") ?: "skyblock_world"
        val world = Bukkit.getWorld(worldName) ?: WorldCreator(worldName)
            .environment(World.Environment.NORMAL)
            .type(org.bukkit.WorldType.FLAT)
            .generatorSettings("{\"biome\":\"minecraft:the_void\",\"layers\":[{\"block\":\"minecraft:air\",\"height\":1}],\"features\":false,\"lakes\":false}")
            .generateStructures(false)
            .createWorld()
            ?: error("Could not create SkyBlock world '$worldName'")

        VoidChunkGenerator.ensureSpawnPlatform(world, config.getInt("island-y", 100))

        economyManager = EconomyManager(this)
        economyManager.load()

        backendSync = BackendSyncService(this, economyManager)
        backendSync.loadConfig()

        islandManager = IslandManager(this, world)
        islandManager.load()

        val gui = IslandGui(islandManager)
        val shopGui = ShopGui(economyManager)
        val upgradeGui = UpgradeGui(islandManager, economyManager)
        val listener = IslandProtectionListener(this, islandManager, economyManager, gui, backendSync)
        val cmd = IslandCommand(this, islandManager, economyManager, gui, shopGui, upgradeGui)

        server.pluginManager.registerEvents(listener, this)
        server.pluginManager.registerEvents(gui, this)
        server.pluginManager.registerEvents(shopGui, this)
        server.pluginManager.registerEvents(upgradeGui, this)

        for (cmdName in listOf("is", "spawn", "shop", "sellall", "bal", "pay", "eco")) {
            getCommand(cmdName)?.apply {
                setExecutor(cmd)
                tabCompleter = cmd
            }
        }

        val autosaveTicks = config.getLong("autosave-seconds", 120L).coerceAtLeast(30L) * 20L
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, Runnable {
            islandManager.save()
            economyManager.save()
        }, autosaveTicks, autosaveTicks)

        // Sync playtime + stats + local balance to VoidRP backend every 60 seconds
        Bukkit.getScheduler().runTaskTimer(this, Runnable {
            backendSync.tickOnlinePlaytimeMinute()
            backendSync.flushAsync()
        }, 1200L, 1200L)

        logger.info("VoidRpSkyblock 0.3.0 enabled on Paper 26.4+ (world=$worldName)")
    }

    override fun onDisable() {
        if (::backendSync.isInitialized) backendSync.flushBlocking()
        if (::islandManager.isInitialized) islandManager.save()
        if (::economyManager.isInitialized) economyManager.save()
    }
}
