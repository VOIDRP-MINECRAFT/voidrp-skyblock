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
    lateinit var questManager: QuestManager
        private set
    lateinit var auctionManager: AuctionManager
        private set
    lateinit var skyDropManager: SkyDropManager
        private set
    lateinit var eventFeed: EventFeedService
        private set
    lateinit var happyHour: HappyHourManager
        private set
    lateinit var parkourManager: SkyParkourManager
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

        val netherName = config.getString("nether-world-name", "skyblock_nether") ?: "skyblock_nether"
        // Unload legacy non-void skyblock_void_nether if it was created earlier
        Bukkit.getWorld("skyblock_void_nether")?.let { old ->
            for (p in old.players.toList()) {
                p.fallDistance = 0f
                p.teleport(world.spawnLocation)
            }
            Bukkit.unloadWorld(old, false)
        }
        val netherWorld = Bukkit.getWorld(netherName) ?: WorldCreator(netherName)
            .environment(World.Environment.NETHER)
            .generator(VoidChunkGenerator())
            .generateStructures(false)
            .createWorld()
            ?: error("Could not create SkyBlock Nether world '$netherName'")

        val islandY = config.getInt("island-y", 100)
        VoidChunkGenerator.ensureSpawnPlatform(world, islandY)

        economyManager = EconomyManager(this)
        economyManager.load()

        eventFeed = EventFeedService(this)
        happyHour = HappyHourManager(this)

        backendSync = BackendSyncService(this, economyManager)
        backendSync.loadConfig()

        islandManager = IslandManager(this, world, netherWorld)
        islandManager.load()

        questManager = QuestManager(this, economyManager, islandManager)
        questManager.load()

        auctionManager = AuctionManager(this, economyManager)
        auctionManager.load()

        skyDropManager = SkyDropManager(this, islandManager, economyManager)
        skyDropManager.startScheduler()

        happyHour.startScheduler()
        IslandAuraService(this, islandManager).start()

        parkourManager = SkyParkourManager(this, world, economyManager)
        parkourManager.load()
        parkourManager.buildCourse()
        parkourManager.startLoop()

        VoidChunkGenerator.updateTopHologram(world, islandManager.topIslands(5), islandY)

        val gui = IslandGui(islandManager)
        val shopGui = ShopGui(this, economyManager, questManager)
        val upgradeGui = UpgradeGui(islandManager, economyManager)
        val warpGui = WarpGui(islandManager)
        val permsGui = PermsGui(islandManager)
        val listener = IslandProtectionListener(this, islandManager, economyManager, gui, backendSync, questManager)
        val cmd = IslandCommand(this, islandManager, economyManager, gui, shopGui, upgradeGui, questManager, auctionManager, skyDropManager, warpGui, permsGui)

        server.pluginManager.registerEvents(listener, this)
        server.pluginManager.registerEvents(gui, this)
        server.pluginManager.registerEvents(shopGui, this)
        server.pluginManager.registerEvents(upgradeGui, this)
        server.pluginManager.registerEvents(warpGui, this)
        server.pluginManager.registerEvents(permsGui, this)
        server.pluginManager.registerEvents(questManager, this)
        server.pluginManager.registerEvents(auctionManager, this)
        server.pluginManager.registerEvents(skyDropManager, this)
        server.pluginManager.registerEvents(happyHour, this)
        server.pluginManager.registerEvents(parkourManager, this)

        for (cmdName in listOf("is", "spawn", "shop", "sellall", "bal", "pay", "eco", "quests", "ah", "skydrop", "sethome", "home", "delhome", "homes")) {
            getCommand(cmdName)?.apply {
                setExecutor(cmd)
                tabCompleter = cmd
            }
        }
        getCommand("event")?.apply {
            setExecutor(happyHour)
            tabCompleter = happyHour
        }
        getCommand("parkour")?.apply {
            setExecutor(parkourManager)
            tabCompleter = parkourManager
        }

        val autosaveTicks = config.getLong("autosave-seconds", 120L).coerceAtLeast(30L) * 20L
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, Runnable {
            islandManager.save()
            economyManager.save()
            questManager.save()
            auctionManager.save()
        }, autosaveTicks, autosaveTicks)

        // Initial web snapshot + refresh every 60s
        backendSync.writeLiveSnapshot(islandManager, auctionManager)
        Bukkit.getScheduler().runTaskTimer(this, Runnable {
            backendSync.tickOnlinePlaytimeMinute()
            backendSync.flushAsync()
            backendSync.writeLiveSnapshot(islandManager, auctionManager)
            VoidChunkGenerator.updateTopHologram(world, islandManager.topIslands(5), islandY)
        }, 1200L, 1200L)

        logger.info("VoidRpSkyblock 0.8.0 enabled on Paper 26.4+ (world=$worldName, nether=$netherName)")
    }

    override fun onDisable() {
        if (::happyHour.isInitialized) happyHour.shutdown()
        if (::backendSync.isInitialized) backendSync.flushBlocking()
        if (::islandManager.isInitialized) islandManager.save()
        if (::economyManager.isInitialized) economyManager.save()
        if (::questManager.isInitialized) questManager.save()
        if (::auctionManager.isInitialized) auctionManager.save()
        if (::parkourManager.isInitialized) parkourManager.save()
    }
}
