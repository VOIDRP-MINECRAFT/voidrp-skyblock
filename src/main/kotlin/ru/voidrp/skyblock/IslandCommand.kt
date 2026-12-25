package ru.voidrp.skyblock

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.bukkit.command.TabCompleter
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class IslandCommand(
    private val plugin: VoidRpSkyblockPlugin,
    private val manager: IslandManager,
    private val economy: EconomyManager,
    private val gui: IslandGui,
    private val shopGui: ShopGui,
    private val upgradeGui: UpgradeGui,
    private val quests: QuestManager,
    private val auction: AuctionManager,
    private val skyDrop: SkyDropManager,
    private val warpGui: WarpGui,
    private val permsGui: PermsGui,
) : CommandExecutor, TabCompleter {

    private val pvpPos1 = ConcurrentHashMap<UUID, Triple<Int, Int, Int>>()
    private val pvpPos2 = ConcurrentHashMap<UUID, Triple<Int, Int, Int>>()
    private val resetCooldowns = ConcurrentHashMap<UUID, Long>()

    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<out String>): Boolean {
        val cmdName = command.name.lowercase()

        // Admin /skydrop start works from console too
        if (cmdName == "skydrop") {
            if (!sender.hasPermission("voidrp.skyblock.admin")) {
                sender.sendMessage(Component.text("Нет прав.", NamedTextColor.RED))
                return true
            }
            skyDrop.spawnSkyDrop()
            sender.sendMessage(Component.text("✦ Небесный сундук заспавнен на спавне!", NamedTextColor.GREEN))
            return true
        }

        if (cmdName in setOf("sethome", "home", "delhome", "homes")) {
            val player = sender as? Player ?: run {
                sender.sendMessage(Component.text("Команда только для игроков.", NamedTextColor.RED))
                return true
            }
            handlePersonalHomeCommand(player, cmdName, args)
            return true
        }

        // Admin /eco works from console too
        if (cmdName == "eco") {
            if (!sender.hasPermission("voidrp.skyblock.admin")) {
                sender.sendMessage(Component.text("Нет прав.", NamedTextColor.RED))
                return true
            }
            val op = args.getOrNull(0)?.lowercase()
            val targetName = args.getOrNull(1)
            val amount = args.getOrNull(2)?.toLongOrNull()
            if (op == null || targetName == null || amount == null || amount < 0) {
                sender.sendMessage(Component.text("Использование: /eco <give|take|set> <ник> <сумма>", NamedTextColor.YELLOW))
                return true
            }
            val target = Bukkit.getPlayerExact(targetName) ?: run {
                sender.sendMessage(Component.text("Игрок $targetName должен быть в сети.", NamedTextColor.RED))
                return true
            }
            when (op) {
                "give" -> economy.deposit(target.uniqueId, amount)
                "take" -> economy.withdraw(target.uniqueId, amount)
                "set" -> economy.setBalance(target.uniqueId, amount)
                else -> {
                    sender.sendMessage(Component.text("Операции: give | take | set", NamedTextColor.YELLOW))
                    return true
                }
            }
            economy.save()
            sender.sendMessage(Component.text("✦ Баланс ${target.name}: ${economy.format(economy.getBalance(target.uniqueId))}", NamedTextColor.GREEN))
            return true
        }

        val player = sender as? Player ?: run {
            sender.sendMessage("Команда доступна только игрокам.")
            return true
        }

        when (cmdName) {
            "spawn" -> {
                player.fallDistance = 0f
                player.teleport(manager.world.spawnLocation)
                player.sendMessage(Component.text("✦ Вы телепортированы на спавн SkyBlock.", NamedTextColor.AQUA))
                return true
            }
            "shop" -> {
                shopGui.openMain(player)
                return true
            }
            "quests" -> {
                quests.openGui(player)
                return true
            }
            "ah" -> {
                if (args.getOrNull(0).equals("sell", ignoreCase = true)) {
                    val price = args.getOrNull(1)?.toLongOrNull()
                    if (price == null) {
                        player.sendMessage(Component.text("Использование: /ah sell <цена>", NamedTextColor.YELLOW))
                    } else {
                        auction.listHandItem(player, price)
                    }
                } else {
                    auction.openGui(player)
                }
                return true
            }
            "sellall" -> {
                shopGui.sellAllInventory(player)
                return true
            }
            "bal" -> {
                val bal = economy.getBalance(player.uniqueId)
                player.sendMessage(
                    Component.text("✦ Ваш баланс SkyBlock: ", NamedTextColor.GRAY)
                        .append(Component.text(economy.format(bal), NamedTextColor.GOLD, TextDecoration.BOLD)),
                )
                return true
            }
            "pay" -> {
                val targetName = args.getOrNull(0)
                val amount = args.getOrNull(1)?.toLongOrNull()
                if (targetName == null || amount == null || amount <= 0L) {
                    player.sendMessage(Component.text("Использование: /pay <ник> <сумма>", NamedTextColor.YELLOW))
                    return true
                }
                val target = Bukkit.getPlayerExact(targetName) ?: run {
                    player.sendMessage(Component.text("Игрок $targetName не в сети.", NamedTextColor.RED))
                    return true
                }
                if (target.uniqueId == player.uniqueId) {
                    player.sendMessage(Component.text("Нельзя перевести монеты самому себе.", NamedTextColor.RED))
                    return true
                }
                if (!economy.withdraw(player.uniqueId, amount)) {
                    player.sendMessage(Component.text("Недостаточно монет!", NamedTextColor.RED))
                    return true
                }
                economy.deposit(target.uniqueId, amount)
                player.sendMessage(Component.text("✦ Вы перевели ${economy.format(amount)} игроку ${target.name}.", NamedTextColor.GREEN))
                target.sendMessage(Component.text("✦ Вы получили ${economy.format(amount)} от ${player.name}.", NamedTextColor.GOLD))
                return true
            }
        }

        val sub = args.firstOrNull()?.lowercase() ?: "menu"
        val island = manager.getIsland(player.uniqueId)

        when (sub) {
            "menu", "gui" -> {
                if (island == null) gui.openCreateMenu(player) else gui.openMainMenu(player, island)
            }
            "upgrade", "upgrades" -> {
                if (island == null) {
                    gui.openCreateMenu(player)
                } else {
                    upgradeGui.open(player, island)
                }
            }
            "quests", "quest" -> quests.openGui(player)
            "warps", "warp" -> warpGui.open(player)
            "perms", "perm" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Настраивать права гостей может только владелец острова.", NamedTextColor.RED))
                } else {
                    permsGui.open(player, island)
                }
            }
            "name" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Переименовать остров может только владелец.", NamedTextColor.RED))
                    return true
                }
                val newName = args.drop(1).joinToString(" ").trim().take(24)
                if (newName.length < 2) {
                    player.sendMessage(Component.text("Использование: /is name <название от 2 до 24 символов>", NamedTextColor.YELLOW))
                    return true
                }
                island.customName = newName
                manager.save()
                VoidChunkGenerator.updateTopHologram(manager.world, manager.topIslands(5), plugin.config.getInt("island-y", 100))
                player.sendMessage(Component.text("★ Новое название острова: $newName", NamedTextColor.GOLD))
            }
            "pvp" -> handlePvpCommand(player, island, args.getOrNull(1)?.lowercase())
            "bank" -> handleBankCommand(player, island, args)
            "fly" -> handleFlyCommand(player, island)
            "prestige", "rank" -> handlePrestigeCommand(player, island, args.getOrNull(1)?.lowercase())
            "time" -> handleTimeCommand(player, island, args.getOrNull(1)?.lowercase())
            "weather" -> handleWeatherCommand(player, island, args.getOrNull(1)?.lowercase())
            "biome" -> handleBiomeCommand(player, island, args.getOrNull(1)?.lowercase())
            "create" -> {
                if (island != null) {
                    player.sendMessage(Component.text("У вас уже есть остров! Используйте /is home.", NamedTextColor.YELLOW))
                } else {
                    when (args.getOrNull(1)?.lowercase()) {
                        "oneblock", "ob" -> {
                            val created = manager.createIsland(player, IslandMode.ONEBLOCK)
                            manager.teleportHome(player, created)
                            player.sendMessage(Component.text("★ Остров OneBlock создан!", NamedTextColor.LIGHT_PURPLE))
                        }
                        "classic", "skyblock", "sb" -> {
                            val created = manager.createIsland(player, IslandMode.CLASSIC)
                            manager.teleportHome(player, created)
                            player.sendMessage(Component.text("★ Классический SkyBlock создан!", NamedTextColor.GOLD))
                        }
                        else -> gui.openCreateMenu(player)
                    }
                }
            }
            "home", "go" -> {
                if (island == null) {
                    gui.openCreateMenu(player)
                } else {
                    manager.teleportHome(player, island)
                    player.sendMessage(Component.text("✦ Телепортация на остров...", NamedTextColor.GREEN))
                }
            }
            "sethome" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Только владелец острова может менять точку дома.", NamedTextColor.RED))
                    return true
                }
                val loc = player.location
                if (loc.world?.uid != manager.world.uid || !island.contains(loc.blockX, loc.blockZ)) {
                    player.sendMessage(Component.text("Точка дома должна находиться внутри вашего острова.", NamedTextColor.RED))
                    return true
                }
                island.homeX = loc.x
                island.homeY = loc.y
                island.homeZ = loc.z
                island.homeYaw = loc.yaw
                island.homePitch = loc.pitch
                manager.save()
                player.sendMessage(Component.text("✦ Новая точка дома острова сохранена!", NamedTextColor.GREEN))
            }
            "level", "lvl" -> {
                if (island == null) {
                    player.sendMessage(Component.text("Сначала создайте остров: /is create", NamedTextColor.YELLOW))
                    return true
                }
                val lvl = manager.recalculateLevel(island)
                manager.save()
                player.sendMessage(Component.text("✦ Уровень вашего острова: $lvl (блоков OneBlock: ${island.blocksBroken})", NamedTextColor.AQUA))
            }
            "top" -> {
                val top = manager.topIslands(10)
                player.sendMessage(Component.text("═══ Топ островов VoidRP SkyBlock ═══", NamedTextColor.GOLD, TextDecoration.BOLD))
                if (top.isEmpty()) {
                    player.sendMessage(Component.text("Островов пока нет. Создай первый через /is!", NamedTextColor.GRAY))
                } else {
                    top.forEachIndexed { idx, isl ->
                        val teamTag = if (isl.members.isNotEmpty()) " (+${isl.members.size})" else ""
                        val cname = isl.customName.orEmpty()
                        val namePrefix = if (cname.isNotBlank()) "$cname · " else ""
                        player.sendMessage(
                            Component.text("#${idx + 1} ", NamedTextColor.YELLOW)
                                .append(Component.text("$namePrefix${isl.ownerName}$teamTag", NamedTextColor.WHITE, TextDecoration.BOLD))
                                .append(Component.text(" · Ур. ${isl.level}", NamedTextColor.AQUA))
                                .append(Component.text(" (${isl.mode.displayName})", NamedTextColor.GRAY)),
                        )
                    }
                }
            }
            "invite" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Приглашать может только владелец острова.", NamedTextColor.RED))
                    return true
                }
                if (island.members.size + 1 >= island.upgrades.maxMembers()) {
                    player.sendMessage(Component.text("Лимит участников (${island.upgrades.maxMembers()}) достигнут! Увеличьте в /is upgrade.", NamedTextColor.RED))
                    return true
                }
                val targetName = args.getOrNull(1) ?: run {
                    player.sendMessage(Component.text("Использование: /is invite <ник>", NamedTextColor.YELLOW))
                    return true
                }
                val target = Bukkit.getPlayerExact(targetName) ?: run {
                    player.sendMessage(Component.text("Игрок $targetName не в сети.", NamedTextColor.RED))
                    return true
                }
                if (island.isMember(target.uniqueId)) {
                    player.sendMessage(Component.text("Игрок ${target.name} уже состоит на вашем острове.", NamedTextColor.RED))
                    return true
                }
                manager.invite(island, target)
                player.sendMessage(Component.text("✦ Приглашение отправлено игроку ${target.name}.", NamedTextColor.GREEN))
                val targetHasIsland = manager.getIsland(target.uniqueId) != null
                target.sendMessage(
                    Component.text("✦ ${player.name} приглашает вас на свой остров! ", NamedTextColor.AQUA)
                        .append(
                            Component.text(if (targetHasIsland) "[Принять (удалит ваш остров)]" else "[Принять /is accept]", NamedTextColor.GREEN, TextDecoration.BOLD)
                                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand(if (targetHasIsland) "/is accept" else "/is accept")),
                        ),
                )
                if (targetHasIsland) {
                    target.sendMessage(Component.text("⚠ У вас уже есть остров — при подтверждении (/is accept confirm) он будет удалён.", NamedTextColor.YELLOW))
                }
            }
            "accept" -> {
                val pending = manager.hasPendingInvite(player)
                if (pending == null) {
                    player.sendMessage(Component.text("Нет активных приглашений.", NamedTextColor.RED))
                    return true
                }
                val confirm = args.getOrNull(1).equals("confirm", ignoreCase = true)
                if (island != null && !confirm) {
                    val warn = if (island.ownerUuid == player.uniqueId.toString()) {
                        "⚠ Внимание! У вас уже есть свой остров. Если вы присоединитесь к ${pending.ownerName}, ваш текущий остров будет УДАЛЁН!"
                    } else {
                        "⚠ Вы состоите на острове ${island.ownerName}. При принятии вы покинете его и перейдёте к ${pending.ownerName}."
                    }
                    player.sendMessage(Component.text(warn, NamedTextColor.RED))
                    player.sendMessage(
                        Component.text("Нажмите, чтобы подтвердить: ", NamedTextColor.YELLOW)
                            .append(
                                Component.text("[✔ Подтвердить /is accept confirm]", NamedTextColor.GREEN, TextDecoration.BOLD)
                                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/is accept confirm")),
                            ),
                    )
                    return true
                }
                val joined = manager.acceptInvite(player, replaceExisting = confirm)
                if (joined == null) {
                    player.sendMessage(Component.text("Не удалось принять приглашение.", NamedTextColor.RED))
                } else {
                    manager.teleportHome(player, joined)
                    player.sendMessage(Component.text("★ Вы присоединились к острову игрока ${joined.ownerName}!", NamedTextColor.GREEN))
                }
            }
            "delete" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Удалить остров может только его владелец.", NamedTextColor.RED))
                    return true
                }
                if (!args.getOrNull(1).equals("confirm", ignoreCase = true)) {
                    player.sendMessage(
                        Component.text("⚠ Вы уверены, что хотите удалить свой остров? ", NamedTextColor.RED)
                            .append(
                                Component.text("[Подтвердить /is delete confirm]", NamedTextColor.GOLD, TextDecoration.BOLD)
                                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/is delete confirm")),
                            ),
                    )
                    return true
                }
                if (manager.deleteIsland(player)) {
                    player.teleport(manager.world.spawnLocation)
                    player.sendMessage(Component.text("✦ Ваш остров удалён. Можно создать новый (/is) или принять приглашение.", NamedTextColor.YELLOW))
                }
            }
            "kick" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Исключать может только владелец острова.", NamedTextColor.RED))
                    return true
                }
                val targetName = args.getOrNull(1) ?: run {
                    player.sendMessage(Component.text("Использование: /is kick <ник>", NamedTextColor.YELLOW))
                    return true
                }
                if (manager.kickMember(island, targetName)) {
                    player.sendMessage(Component.text("✦ Игрок $targetName исключён с острова.", NamedTextColor.YELLOW))
                } else {
                    player.sendMessage(Component.text("Игрок $targetName не состоит на вашем острове.", NamedTextColor.RED))
                }
            }
            "leave" -> {
                if (manager.leaveIsland(player)) {
                    player.teleport(manager.world.spawnLocation)
                    player.sendMessage(Component.text("✦ Вы покинули остров.", NamedTextColor.YELLOW))
                } else {
                    player.sendMessage(Component.text("Владелец не может покинуть остров (используйте /is reset).", NamedTextColor.RED))
                }
            }
            "visit" -> {
                val ownerName = args.getOrNull(1) ?: run {
                    player.sendMessage(Component.text("Использование: /is visit <ник>", NamedTextColor.YELLOW))
                    return true
                }
                val targetIsland = manager.findByOwnerName(ownerName)
                if (targetIsland == null) {
                    player.sendMessage(Component.text("Остров игрока $ownerName не найден.", NamedTextColor.RED))
                } else if (!targetIsland.publicVisit && !targetIsland.isMember(player.uniqueId)) {
                    player.sendMessage(Component.text("Остров игрока ${targetIsland.ownerName} закрыт для визитов.", NamedTextColor.RED))
                } else {
                    manager.teleportHome(player, targetIsland)
                    player.sendMessage(Component.text("✦ Вы в гостях у ${targetIsland.ownerName}.", NamedTextColor.AQUA))
                }
            }
            "reset" -> {
                if (island == null || island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Сбросить остров может только его владелец.", NamedTextColor.RED))
                    return true
                }
                val modeArg = args.getOrNull(1)?.lowercase()
                val newMode = when (modeArg) {
                    "oneblock", "ob" -> IslandMode.ONEBLOCK
                    "classic", "skyblock", "sb" -> IslandMode.CLASSIC
                    else -> {
                        player.sendMessage(Component.text("Подтвердите сброс: /is reset oneblock или /is reset classic", NamedTextColor.YELLOW))
                        return true
                    }
                }
                val now = System.currentTimeMillis()
                val nextAllowed = resetCooldowns[player.uniqueId] ?: 0L
                if (!player.hasPermission("voidrp.skyblock.admin") && now < nextAllowed) {
                    val leftMin = ((nextAllowed - now) / 60_000L) + 1L
                    player.sendMessage(Component.text("Сбросить остров повторно можно через $leftMin мин.", NamedTextColor.RED))
                    return true
                }
                val recreated = manager.resetIsland(player, newMode)
                if (recreated != null) {
                    resetCooldowns[player.uniqueId] = now + 15 * 60_000L
                    player.inventory.clear()
                    manager.teleportHome(player, recreated)
                    player.sendMessage(Component.text("★ Остров пересоздан в режиме ${newMode.displayName}! Инвентарь очищен.", NamedTextColor.GOLD))
                }
            }
            else -> {
                player.sendMessage(
                    Component.text("Команды: ", NamedTextColor.GOLD)
                        .append(Component.text("/is [menu|create|home|upgrade|pvp|sethome|level|top|invite|accept|kick|leave|visit|reset], /shop, /sellall, /bal, /pay", NamedTextColor.WHITE)),
                )
            }
        }
        return true
    }

    private fun handlePvpCommand(player: Player, island: Island?, action: String?) {
        if (island == null || island.ownerUuid != player.uniqueId.toString()) {
            player.sendMessage(Component.text("Настраивать PvP-зону может только владелец острова.", NamedTextColor.RED))
            return
        }
        val loc = player.location
        when (action) {
            "pos1" -> {
                if (loc.world?.uid != manager.world.uid || !island.contains(loc.blockX, loc.blockZ)) {
                    player.sendMessage(Component.text("Точка должна быть внутри границ вашего острова!", NamedTextColor.RED))
                    return
                }
                pvpPos1[player.uniqueId] = Triple(loc.blockX, loc.blockY, loc.blockZ)
                player.sendMessage(Component.text("✦ Точка 1 PvP-зоны установлена (${loc.blockX}, ${loc.blockY}, ${loc.blockZ}).", NamedTextColor.GREEN))
                tryFinalizePvpZone(player, island)
            }
            "pos2" -> {
                if (loc.world?.uid != manager.world.uid || !island.contains(loc.blockX, loc.blockZ)) {
                    player.sendMessage(Component.text("Точка должна быть внутри границ вашего острова!", NamedTextColor.RED))
                    return
                }
                pvpPos2[player.uniqueId] = Triple(loc.blockX, loc.blockY, loc.blockZ)
                player.sendMessage(Component.text("✦ Точка 2 PvP-зоны установлена (${loc.blockX}, ${loc.blockY}, ${loc.blockZ}).", NamedTextColor.GREEN))
                tryFinalizePvpZone(player, island)
            }
            "toggle", "on", "off" -> {
                val zone = island.pvpZone
                if (zone == null) {
                    player.sendMessage(Component.text("Сначала выделите отдельную PvP-зону: /is pvp pos1 и /is pvp pos2!", NamedTextColor.RED))
                    return
                }
                zone.enabled = when (action) {
                    "on" -> true
                    "off" -> false
                    else -> !zone.enabled
                }
                manager.save()
                val status = if (zone.enabled) "ВКЛЮЧЕНО" else "ВЫКЛЮЧЕНО"
                player.sendMessage(Component.text("⚔ PvP в выделенной зоне: $status.", if (zone.enabled) NamedTextColor.RED else NamedTextColor.GREEN))
                if (zone.enabled) showZoneParticles(player, zone)
            }
            "show" -> {
                val zone = island.pvpZone
                if (zone == null) {
                    player.sendMessage(Component.text("PvP-зона не задана (/is pvp pos1 и /is pvp pos2).", NamedTextColor.YELLOW))
                    return
                }
                showZoneParticles(player, zone)
                player.sendMessage(Component.text("✦ Границы PvP-зоны подсвечены на 12 секунд.", NamedTextColor.AQUA))
            }
            "clear" -> {
                island.pvpZone = null
                pvpPos1.remove(player.uniqueId)
                pvpPos2.remove(player.uniqueId)
                manager.save()
                player.sendMessage(Component.text("✦ PvP-зона удалена.", NamedTextColor.YELLOW))
            }
            else -> {
                val zone = island.pvpZone
                val state = if (zone == null) "не задана" else if (zone.enabled) "ВКЛ" else "ВЫКЛ"
                player.sendMessage(Component.text("⚔ PvP-зона острова ($state): /is pvp <pos1|pos2|toggle|show|clear>", NamedTextColor.GOLD))
            }
        }
    }

    private fun tryFinalizePvpZone(player: Player, island: Island) {
        val p1 = pvpPos1[player.uniqueId] ?: return
        val p2 = pvpPos2[player.uniqueId] ?: return
        val minX = minOf(p1.first, p2.first)
        val maxX = maxOf(p1.first, p2.first)
        val minY = minOf(p1.second, p2.second) - 1
        val maxY = maxOf(p1.second, p2.second) + 6
        val minZ = minOf(p1.third, p2.third)
        val maxZ = maxOf(p1.third, p2.third)

        val sizeX = maxX - minX + 1
        val sizeZ = maxZ - minZ + 1
        if (sizeX < 5 || sizeZ < 5 || sizeX > 40 || sizeZ > 40) {
            player.sendMessage(Component.text("Размер PvP-зоны должен быть от 5×5 до 40×40 (сейчас ${sizeX}×${sizeZ}).", NamedTextColor.RED))
            return
        }
        val zone = PvpZone(minX, minY, minZ, maxX, maxY, maxZ, enabled = island.pvpZone?.enabled ?: false)
        island.pvpZone = zone
        manager.save()
        player.sendMessage(Component.text("★ PvP-зона (${sizeX}×${sizeZ}) сохранена! Включите её командой /is pvp toggle.", NamedTextColor.GOLD))
        showZoneParticles(player, zone)
    }

    private fun showZoneParticles(player: Player, zone: PvpZone) {
        val dust = Particle.DustOptions(Color.fromRGB(255, 65, 65), 1.4f)
        val y = (zone.minY + 2).toDouble()
        for (tick in 0..12) {
            Bukkit.getScheduler().runTaskLater(plugin, Runnable {
                if (!player.isOnline) return@Runnable
                for (x in zone.minX..zone.maxX step 2) {
                    player.spawnParticle(Particle.DUST, Location(manager.world, x + 0.5, y, zone.minZ + 0.5), 1, dust)
                    player.spawnParticle(Particle.DUST, Location(manager.world, x + 0.5, y, zone.maxZ + 0.5), 1, dust)
                }
                for (z in zone.minZ..zone.maxZ step 2) {
                    player.spawnParticle(Particle.DUST, Location(manager.world, zone.minX + 0.5, y, z + 0.5), 1, dust)
                    player.spawnParticle(Particle.DUST, Location(manager.world, zone.maxX + 0.5, y, z + 0.5), 1, dust)
                }
            }, tick * 20L)
        }
    }

    override fun onTabComplete(sender: CommandSender, command: Command, alias: String, args: Array<out String>): List<String> {
        val cmdName = command.name.lowercase()
        if (cmdName in setOf("spawn", "shop", "sellall", "bal", "homes")) return emptyList()
        if (cmdName in setOf("home", "delhome") && args.size == 1 && sender is Player) {
            val isl = manager.getIsland(sender.uniqueId) ?: return emptyList()
            return isl.homesFor(sender.uniqueId).keys.filter { it.startsWith(args[0].lowercase()) }
        }
        if (cmdName == "pay" && args.size == 1) {
            return Bukkit.getOnlinePlayers().map { it.name }.filter { it.startsWith(args[0], true) }
        }
        if (cmdName == "eco") {
            if (args.size == 1) return listOf("give", "take", "set").filter { it.startsWith(args[0].lowercase()) }
            if (args.size == 2) return Bukkit.getOnlinePlayers().map { it.name }.filter { it.startsWith(args[1], true) }
            return emptyList()
        }
        if (args.size == 1) {
            val subs = listOf("menu", "create", "home", "upgrade", "bank", "fly", "prestige", "biome", "time", "weather", "quests", "warps", "perms", "name", "pvp", "sethome", "level", "top", "invite", "accept", "kick", "leave", "visit", "reset", "delete")
            return subs.filter { it.startsWith(args[0].lowercase()) }
        }
        if (args.size == 2 && (args[0].equals("create", true) || args[0].equals("reset", true))) {
            return listOf("oneblock", "classic").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && args[0].equals("pvp", true)) {
            return listOf("pos1", "pos2", "toggle", "show", "clear").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && args[0].equals("bank", true)) {
            return listOf("deposit", "withdraw").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && (args[0].equals("prestige", true) || args[0].equals("rank", true))) {
            return listOf("up").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && args[0].equals("time", true)) {
            return listOf("day", "noon", "sunset", "night", "reset").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && args[0].equals("weather", true)) {
            return listOf("clear", "rain", "reset").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && args[0].equals("biome", true)) {
            return listOf("plains", "cherry", "snow", "forest", "mushroom", "nether", "end").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && (args[0].equals("invite", true) || args[0].equals("visit", true))) {
            return Bukkit.getOnlinePlayers().map { it.name }.filter { it.startsWith(args[1], ignoreCase = true) }
        }
        return emptyList()
    }

    private fun handleBankCommand(player: Player, island: Island?, args: Array<out String>) {
        if (island == null) {
            player.sendMessage(Component.text("У вас ещё нет острова.", NamedTextColor.RED))
            return
        }
        val action = args.getOrNull(1)?.lowercase()
        val amount = args.getOrNull(2)?.toLongOrNull()
        when (action) {
            "deposit", "dep", "put" -> {
                if (amount == null || amount <= 0L) {
                    player.sendMessage(Component.text("Использование: /is bank deposit <сумма>", NamedTextColor.YELLOW))
                    return
                }
                if (!economy.withdraw(player.uniqueId, amount)) {
                    player.sendMessage(Component.text("Недостаточно монет в кошельке.", NamedTextColor.RED))
                    return
                }
                island.bankBalance = island.safeBank() + amount
                manager.save()
                player.sendMessage(
                    Component.text("✦ В банк острова внесено ${economy.format(amount)}. ", NamedTextColor.GREEN)
                        .append(Component.text("Всего в банке: ${economy.format(island.safeBank())}", NamedTextColor.GOLD)),
                )
            }
            "withdraw", "take" -> {
                if (island.ownerUuid != player.uniqueId.toString()) {
                    player.sendMessage(Component.text("Снимать из банка может только владелец острова.", NamedTextColor.RED))
                    return
                }
                if (amount == null || amount <= 0L) {
                    player.sendMessage(Component.text("Использование: /is bank withdraw <сумма>", NamedTextColor.YELLOW))
                    return
                }
                if (island.safeBank() < amount) {
                    player.sendMessage(Component.text("В банке острова недостаточно монет.", NamedTextColor.RED))
                    return
                }
                island.bankBalance = island.safeBank() - amount
                economy.deposit(player.uniqueId, amount)
                manager.save()
                player.sendMessage(
                    Component.text("✦ Снято ${economy.format(amount)} из банка острова. ", NamedTextColor.GREEN)
                        .append(Component.text("Остаток: ${economy.format(island.safeBank())}", NamedTextColor.GOLD)),
                )
            }
            else -> {
                player.sendMessage(
                    Component.text("★ Банк острова: ", NamedTextColor.GOLD, TextDecoration.BOLD)
                        .append(Component.text(economy.format(island.safeBank()), NamedTextColor.YELLOW)),
                )
                player.sendMessage(Component.text("  /is bank deposit <сумма> · /is bank withdraw <сумма>", NamedTextColor.GRAY))
            }
        }
    }

    private fun handleFlyCommand(player: Player, island: Island?) {
        if (island == null) {
            player.sendMessage(Component.text("У вас ещё нет острова.", NamedTextColor.RED))
            return
        }
        if (island.upgrades.safeAura() < 10) {
            player.sendMessage(Component.text("Полёт на острове открывается на 10 уровне ветки «Аура острова» (/is upgrade).", NamedTextColor.YELLOW))
            return
        }
        val next = !island.safeFlyEnabled()
        island.flyEnabled = next
        manager.save()
        player.sendMessage(
            Component.text(
                if (next) "✦ Полёт на вашем острове ВКЛЮЧЁН! (работает в границах острова)"
                else "✦ Полёт на вашем острове выключен.",
                if (next) NamedTextColor.GREEN else NamedTextColor.YELLOW,
            ),
        )
    }

    private fun handlePrestigeCommand(player: Player, island: Island?, sub: String?) {
        if (island == null) {
            player.sendMessage(Component.text("У вас ещё нет острова.", NamedTextColor.RED))
            return
        }
        val cur = PrestigeRanks.of(island.safePrestige())
        val nxt = PrestigeRanks.next(island.safePrestige())
        if (sub == "up") {
            if (island.ownerUuid != player.uniqueId.toString()) {
                player.sendMessage(Component.text("Повышать ранг может только владелец острова.", NamedTextColor.RED))
                return
            }
            if (nxt == null) {
                player.sendMessage(Component.text("✔ У вашего острова уже максимальный ранг — ${cur.title}!", NamedTextColor.GOLD))
                return
            }
            if (island.level < nxt.reqLevel || island.blocksBroken < nxt.reqBlocks) {
                player.sendMessage(
                    Component.text("Требования для ранга «${nxt.title}»: уровень ${nxt.reqLevel} (сейчас ${island.level}), блоков ${nxt.reqBlocks} (сейчас ${island.blocksBroken}).", NamedTextColor.RED),
                )
                return
            }
            val bank = island.safeBank()
            val wallet = economy.getBalance(player.uniqueId)
            if (bank + wallet < nxt.cost) {
                player.sendMessage(Component.text("Недостаточно монет! Нужно ${economy.format(nxt.cost)} (банк + кошелёк).", NamedTextColor.RED))
                return
            }
            val fromBank = minOf(bank, nxt.cost)
            val fromWallet = nxt.cost - fromBank
            if (fromBank > 0L) island.bankBalance = bank - fromBank
            if (fromWallet > 0L) economy.withdraw(player.uniqueId, fromWallet)

            island.prestigeRank = nxt.rank
            manager.save()
            Bukkit.broadcast(
                Component.text("♛ [Престиж] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("Остров ${island.displayTitle()} достиг ранга «${nxt.title}»!", NamedTextColor.YELLOW)),
            )
            plugin.eventFeed.publish(
                type = "prestige",
                title = "♛ Новый ранг престижа: ${nxt.title}",
                text = "Остров ${island.displayTitle()} (владелец ${island.ownerName}) поднял ранг до ${nxt.badge} ${nxt.title}!",
                colorHex = 0xF59E0B,
            )
            return
        }

        player.sendMessage(
            Component.text("♛ Ранг острова: ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("${cur.badge} ${cur.title}".trim(), NamedTextColor.YELLOW))
                .append(Component.text(" (${cur.perkDesc})", NamedTextColor.GRAY)),
        )
        if (nxt != null) {
            player.sendMessage(
                Component.text("  Следующий: ${nxt.badge} ${nxt.title} — ур.${nxt.reqLevel}, блоков ${nxt.reqBlocks}, цена ${economy.format(nxt.cost)}", NamedTextColor.AQUA),
            )
            player.sendMessage(Component.text("  Награда: ${nxt.perkDesc} · Повысить: /is prestige up", NamedTextColor.GREEN))
        } else {
            player.sendMessage(Component.text("  ✔ Максимальный ранг престижа достигнут!", NamedTextColor.GREEN))
        }
    }

    private fun handleTimeCommand(player: Player, island: Island?, arg: String?) {
        if (island == null || island.ownerUuid != player.uniqueId.toString()) {
            player.sendMessage(Component.text("Менять время может только владелец острова.", NamedTextColor.RED))
            return
        }
        if (island.safePrestige() < 2) {
            player.sendMessage(Component.text("Команда /is time открывается со II ранга престижа (/is prestige).", NamedTextColor.YELLOW))
            return
        }
        when (arg) {
            "day" -> { island.customTime = 1000L; manager.save(); player.sendMessage(Component.text("✦ Время на острове: День.", NamedTextColor.GREEN)) }
            "noon" -> { island.customTime = 6000L; manager.save(); player.sendMessage(Component.text("✦ Время на острове: Полдень.", NamedTextColor.GREEN)) }
            "sunset" -> { island.customTime = 12500L; manager.save(); player.sendMessage(Component.text("✦ Время на острове: Закат.", NamedTextColor.GREEN)) }
            "night" -> { island.customTime = 18000L; manager.save(); player.sendMessage(Component.text("✦ Время на острове: Ночь.", NamedTextColor.GREEN)) }
            "reset" -> { island.customTime = null; manager.save(); player.sendMessage(Component.text("✦ Время на острове синхронизировано с сервером.", NamedTextColor.GREEN)) }
            else -> player.sendMessage(Component.text("Использование: /is time <day|noon|sunset|night|reset>", NamedTextColor.YELLOW))
        }
    }

    private fun handleWeatherCommand(player: Player, island: Island?, arg: String?) {
        if (island == null || island.ownerUuid != player.uniqueId.toString()) {
            player.sendMessage(Component.text("Менять погоду может только владелец острова.", NamedTextColor.RED))
            return
        }
        if (island.safePrestige() < 1) {
            player.sendMessage(Component.text("Команда /is weather открывается с I ранга престижа (/is prestige).", NamedTextColor.YELLOW))
            return
        }
        when (arg) {
            "clear" -> { island.customWeather = "clear"; manager.save(); player.sendMessage(Component.text("✦ Погода на острове: Ясно.", NamedTextColor.GREEN)) }
            "rain" -> { island.customWeather = "rain"; manager.save(); player.sendMessage(Component.text("✦ Погода на острове: Дождь.", NamedTextColor.GREEN)) }
            "reset" -> { island.customWeather = ""; manager.save(); player.sendMessage(Component.text("✦ Погода на острове синхронизирована с сервером.", NamedTextColor.GREEN)) }
            else -> player.sendMessage(Component.text("Использование: /is weather <clear|rain|reset>", NamedTextColor.YELLOW))
        }
    }

    private fun handleBiomeCommand(player: Player, island: Island?, arg: String?) {
        if (island == null || island.ownerUuid != player.uniqueId.toString()) {
            player.sendMessage(Component.text("Менять биом может только владелец острова.", NamedTextColor.RED))
            return
        }
        val rank = island.safePrestige()
        if (rank < 3) {
            player.sendMessage(Component.text("Команда /is biome открывается с III ранга престижа (/is prestige).", NamedTextColor.YELLOW))
            return
        }
        val (biome, reqRank) = when (arg) {
            "plains" -> org.bukkit.block.Biome.PLAINS to 3
            "cherry" -> org.bukkit.block.Biome.CHERRY_GROVE to 3
            "snow" -> org.bukkit.block.Biome.SNOWY_PLAINS to 3
            "forest" -> org.bukkit.block.Biome.FOREST to 3
            "mushroom" -> org.bukkit.block.Biome.MUSHROOM_FIELDS to 5
            "nether" -> org.bukkit.block.Biome.CRIMSON_FOREST to 5
            "end" -> org.bukkit.block.Biome.THE_END to 5
            else -> {
                player.sendMessage(Component.text("Биомы: plains, cherry, snow, forest (III ранг) · mushroom, nether, end (V ранг)", NamedTextColor.YELLOW))
                return
            }
        }
        if (rank < reqRank) {
            player.sendMessage(Component.text("Этот редкий биом открывается с V ранга престижа.", NamedTextColor.RED))
            return
        }
        val r = island.radius.coerceAtMost(96)
        val w = manager.world
        for (x in (island.centerX - r)..(island.centerX + r) step 4) {
            for (z in (island.centerZ - r)..(island.centerZ + r) step 4) {
                w.setBiome(x, island.centerY, z, biome)
            }
        }
        island.customBiome = arg
        manager.save()
        player.sendMessage(Component.text("✦ Биом острова изменён на $arg! Перезайдите в чанк для обновления цветов.", NamedTextColor.GREEN))
    }

    private fun handlePersonalHomeCommand(player: Player, cmdName: String, args: Array<out String>) {
        val island = manager.getIsland(player.uniqueId)
        if (island == null) {
            player.sendMessage(Component.text("Сначала создайте или вступите на остров (/is)!", NamedTextColor.RED))
            return
        }
        val homes = island.homesFor(player.uniqueId)
        val maxHomes = island.upgrades.maxHomes()

        when (cmdName) {
            "homes" -> {
                if (homes.isEmpty()) {
                    player.sendMessage(
                        Component.text("У вас пока нет точек дома (0/$maxHomes). ", NamedTextColor.GRAY)
                            .append(Component.text("Поставить: /sethome [название]", NamedTextColor.AQUA)),
                    )
                } else {
                    val list = homes.keys.sorted().joinToString(", ")
                    player.sendMessage(
                        Component.text("✦ Ваши точки дома (${homes.size}/$maxHomes): ", NamedTextColor.GOLD)
                            .append(Component.text(list, NamedTextColor.WHITE))
                            .append(Component.text(" · Увеличить лимит: /is upgrade", NamedTextColor.GRAY)),
                    )
                }
            }
            "sethome" -> {
                val loc = player.location
                val inManagedWorld = loc.world?.uid == manager.world.uid || loc.world?.uid == manager.netherWorld.uid
                if (!inManagedWorld || !island.contains(loc.blockX, loc.blockZ)) {
                    player.sendMessage(Component.text("Ставить /sethome можно только внутри границ своего острова (или своего Незер-острова)!", NamedTextColor.RED))
                    return
                }
                val name = (args.getOrNull(0) ?: "home").lowercase().replace(Regex("[^a-zа-я0-9_-]"), "").take(16)
                if (name.isEmpty()) {
                    player.sendMessage(Component.text("Укажите корректное название точки дома.", NamedTextColor.RED))
                    return
                }
                if (!homes.containsKey(name) && homes.size >= maxHomes) {
                    player.sendMessage(
                        Component.text("Достигнут лимит точек дома (${homes.size}/$maxHomes)! ", NamedTextColor.RED)
                            .append(Component.text("Прокачайте «Границы острова» в /is upgrade, чтобы открыть до 10 хомов!", NamedTextColor.YELLOW)),
                    )
                    return
                }
                homes[name] = SavedHome(loc.world!!.name, loc.x, loc.y, loc.z, loc.yaw, loc.pitch)
                manager.save()
                val worldTag = if (loc.world?.uid == manager.netherWorld.uid) " (Ад)" else ""
                player.sendMessage(
                    Component.text("✦ Точка дома ", NamedTextColor.GREEN)
                        .append(Component.text(name, NamedTextColor.AQUA, TextDecoration.BOLD))
                        .append(Component.text("$worldTag сохранена (${homes.size}/$maxHomes)! Телепорт: /home $name", NamedTextColor.GREEN)),
                )
            }
            "delhome" -> {
                val name = (args.getOrNull(0) ?: "home").lowercase()
                if (homes.remove(name) != null) {
                    manager.save()
                    player.sendMessage(Component.text("✦ Точка дома '$name' удалена.", NamedTextColor.YELLOW))
                } else {
                    player.sendMessage(Component.text("Точка дома '$name' не найдена. Список: /homes", NamedTextColor.RED))
                }
            }
            "home" -> {
                val req = args.getOrNull(0)?.lowercase()
                val saved = when {
                    req != null -> homes[req]
                    homes.containsKey("home") -> homes["home"]
                    homes.size == 1 -> homes.values.first()
                    else -> null
                }
                if (saved == null) {
                    if (req != null) {
                        player.sendMessage(Component.text("Точка дома '$req' не найдена. Ваши хомы: /homes", NamedTextColor.RED))
                    } else {
                        manager.teleportHome(player, island)
                        player.sendMessage(Component.text("✦ Телепортация на остров...", NamedTextColor.GREEN))
                    }
                    return
                }
                val targetWorld = Bukkit.getWorld(saved.worldName) ?: manager.world
                player.fallDistance = 0f
                player.teleport(Location(targetWorld, saved.x, saved.y, saved.z, saved.yaw, saved.pitch))
                player.sendMessage(Component.text("✦ Телепортация на точку дома '${req ?: "home"}'...", NamedTextColor.GREEN))
            }
        }
    }
}
