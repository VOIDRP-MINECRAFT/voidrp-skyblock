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
        if (cmdName in setOf("spawn", "shop", "sellall", "bal")) return emptyList()
        if (cmdName == "pay" && args.size == 1) {
            return Bukkit.getOnlinePlayers().map { it.name }.filter { it.startsWith(args[0], true) }
        }
        if (cmdName == "eco") {
            if (args.size == 1) return listOf("give", "take", "set").filter { it.startsWith(args[0].lowercase()) }
            if (args.size == 2) return Bukkit.getOnlinePlayers().map { it.name }.filter { it.startsWith(args[1], true) }
            return emptyList()
        }
        if (args.size == 1) {
            val subs = listOf("menu", "create", "home", "upgrade", "quests", "warps", "perms", "name", "pvp", "sethome", "level", "top", "invite", "accept", "kick", "leave", "visit", "reset", "delete")
            return subs.filter { it.startsWith(args[0].lowercase()) }
        }
        if (args.size == 2 && (args[0].equals("create", true) || args[0].equals("reset", true))) {
            return listOf("oneblock", "classic").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && args[0].equals("pvp", true)) {
            return listOf("pos1", "pos2", "toggle", "show", "clear").filter { it.startsWith(args[1].lowercase()) }
        }
        if (args.size == 2 && (args[0].equals("invite", true) || args[0].equals("visit", true))) {
            return Bukkit.getOnlinePlayers().map { it.name }.filter { it.startsWith(args[1], ignoreCase = true) }
        }
        return emptyList()
    }
}
