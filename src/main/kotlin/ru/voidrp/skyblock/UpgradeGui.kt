package ru.voidrp.skyblock

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import kotlin.math.pow
import kotlin.math.roundToLong

class UpgradeGui(
    private val manager: IslandManager,
    private val economy: EconomyManager,
) : Listener {
    companion object {
        private val TITLE = Component.text("Прокачка острова · VoidRP", NamedTextColor.AQUA, TextDecoration.BOLD)

        fun costFor(base: Long, level: Int, growth: Double = 1.58): Long {
            val raw = base * growth.pow(level.coerceAtLeast(0))
            return ((raw / 50.0).roundToLong() * 50L).coerceAtLeast(base)
        }
    }

    fun open(player: Player, island: Island) {
        val inv = Bukkit.createInventory(null, 45, TITLE)
        fillGlass(inv)

        val u = island.upgrades
        // Row 1 (slots 10, 12, 14, 16)
        inv.setItem(
            10,
            upgradeCard(
                Material.STRUCTURE_VOID,
                "Границы острова",
                u.borderLevel, 15,
                costFor(1_000L, u.borderLevel - 1, 1.52),
                "Размер: ${island.radius * 2}×${island.radius * 2} блоков",
                "Расширяет приват острова до 768×768",
            ),
        )
        inv.setItem(
            12,
            upgradeCard(
                Material.ANCIENT_DEBRIS,
                "Генератор руд и удача",
                u.oreLevel, 20,
                costFor(1_200L, u.oreLevel - 1, 1.48),
                "Бонус руд/сундуков: +${(u.oreLevel - 1) * 20}%",
                "На 10+ ур. открывает Незерит и Алмазные блоки",
            ),
        )
        inv.setItem(
            14,
            upgradeCard(
                Material.PLAYER_HEAD,
                "Слоты коопа",
                u.coopLevel, 10,
                costFor(2_000L, u.coopLevel - 1, 1.65),
                "Макс. участников: ${u.maxMembers()} (сейчас ${island.members.size + 1})",
                "Расширяет команду острова до 20 игроков",
            ),
        )
        inv.setItem(
            16,
            upgradeCard(
                Material.BONE_MEAL,
                "Скорость роста ферм",
                u.growthLevel, 15,
                costFor(1_000L, u.growthLevel - 1, 1.50),
                "Ускорение тиков: +${(u.growthLevel - 1) * 20}%",
                "Ускоряет рост урожая, деревьев и тростника",
            ),
        )

        // Row 2 (slots 28, 30, 32, 34)
        val aura = u.safeAura()
        val auraStatus = when {
            aura >= 10 -> "Спешка II + Скорость II + Реген + /is fly!"
            aura >= 7 -> "Спешка II + Скорость II + Ночное зрение"
            aura >= 4 -> "Спешка I + Скорость I + Ночное зрение"
            aura >= 1 -> "Скорость I + Ночное зрение на острове"
            else -> "Нет активной ауры"
        }
        inv.setItem(
            28,
            upgradeCard(
                Material.ELYTRA,
                "Аура острова и Полёт",
                aura, 10,
                costFor(3_000L, aura, 1.72),
                auraStatus,
                "Пассивные бафы; на 10 ур. открывает /is fly!",
            ),
        )

        val trade = u.safeTrade()
        inv.setItem(
            30,
            upgradeCard(
                Material.EMERALD_BLOCK,
                "Торговая гильдия",
                trade, 15,
                costFor(2_500L, trade, 1.55),
                "Бонус к /shop и /sellall: +${trade * 3}%",
                "Увеличивает доход от продажи ресурсов до +45%",
            ),
        )

        val magnet = u.safeMagnet()
        val magnetDesc = when {
            magnet >= 5 -> "Магнит лута + Авто-переплавка руд!"
            magnet >= 1 -> "Магнит лута (шанс ${magnet * 25}%)"
            else -> "Выключен"
        }
        inv.setItem(
            32,
            upgradeCard(
                Material.BLAST_FURNACE,
                "Магнит и Авто-плавка",
                magnet, 5,
                costFor(5_000L, magnet, 2.15),
                magnetDesc,
                "Дроп летит в инвентарь; 5 ур. — авто-плавка руд",
            ),
        )

        val auc = u.safeAuction()
        inv.setItem(
            34,
            upgradeCard(
                Material.ENDER_CHEST,
                "Аукцион и Квесты",
                auc, 10,
                costFor(2_000L, auc, 1.62),
                "Слотов /ah: ${u.maxAuctionSlots()} · Квесты: +${auc * 5}%",
                "Больше лотов на /ah и повышенные награды /quests",
            ),
        )

        // Bottom info bar (slot 40)
        val wallet = economy.getBalance(player.uniqueId)
        val bank = island.safeBank()
        inv.setItem(
            40,
            ItemStack(Material.GOLD_INGOT).apply {
                editMeta { m ->
                    m.displayName(
                        Component.text("Баланс и Банк острова", NamedTextColor.GOLD, TextDecoration.BOLD)
                            .decoration(TextDecoration.ITALIC, false),
                    )
                    m.lore(
                        listOf(
                            Component.text("Банк острова: ${economy.format(bank)}", NamedTextColor.AQUA),
                            Component.text("Ваш кошелёк: ${economy.format(wallet)}", NamedTextColor.YELLOW),
                            Component.text("Сначала списывается из /is bank, затем с кошелька.", NamedTextColor.GRAY),
                        ).map { it.decoration(TextDecoration.ITALIC, false) },
                    )
                }
            },
        )
        player.openInventory(inv)
    }

    private fun upgradeCard(
        mat: Material,
        title: String,
        level: Int,
        maxLevel: Int,
        cost: Long,
        currentLine: String,
        desc: String,
    ): ItemStack {
        val isMax = level >= maxLevel
        val lore = listOf(
            Component.text("Уровень: $level / $maxLevel", NamedTextColor.YELLOW),
            Component.text(currentLine, NamedTextColor.AQUA),
            Component.text(desc, NamedTextColor.GRAY),
            Component.empty(),
            if (isMax) Component.text("✔ Максимальный уровень!", NamedTextColor.GREEN, TextDecoration.BOLD)
            else Component.text("▶ Улучшить за ${economy.format(cost)}", NamedTextColor.GOLD),
        )
        return ItemStack(mat).apply {
            editMeta { m ->
                m.displayName(Component.text(title, NamedTextColor.WHITE, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                m.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
            }
        }
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val player = e.whoClicked as? Player ?: return
        if (e.view.title() != TITLE) return
        e.isCancelled = true

        val island = manager.getIsland(player.uniqueId) ?: return
        if (island.ownerUuid != player.uniqueId.toString()) {
            player.sendMessage(Component.text("Улучшать остров может только владелец.", NamedTextColor.RED))
            return
        }

        val u = island.upgrades
        data class Choice(val cur: Int, val max: Int, val cost: Long, val apply: () -> Unit)
        val choice = when (e.rawSlot) {
            10 -> Choice(u.borderLevel, 15, costFor(1_000L, u.borderLevel - 1, 1.52)) {
                u.borderLevel++; island.radius = u.radiusForBorder()
            }
            12 -> Choice(u.oreLevel, 20, costFor(1_200L, u.oreLevel - 1, 1.48)) { u.oreLevel++ }
            14 -> Choice(u.coopLevel, 10, costFor(2_000L, u.coopLevel - 1, 1.65)) { u.coopLevel++ }
            16 -> Choice(u.growthLevel, 15, costFor(1_000L, u.growthLevel - 1, 1.50)) { u.growthLevel++ }
            28 -> Choice(u.safeAura(), 10, costFor(3_000L, u.safeAura(), 1.72)) { u.auraLevel = u.safeAura() + 1 }
            30 -> Choice(u.safeTrade(), 15, costFor(2_500L, u.safeTrade(), 1.55)) { u.tradeLevel = u.safeTrade() + 1 }
            32 -> Choice(u.safeMagnet(), 5, costFor(5_000L, u.safeMagnet(), 2.15)) { u.magnetLevel = u.safeMagnet() + 1 }
            34 -> Choice(u.safeAuction(), 10, costFor(2_000L, u.safeAuction(), 1.62)) { u.auctionLevel = u.safeAuction() + 1 }
            else -> return
        }

        if (choice.cur >= choice.max) {
            player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f)
            return
        }

        val bank = island.safeBank()
        val wallet = economy.getBalance(player.uniqueId)
        if (bank + wallet < choice.cost) {
            player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f)
            player.sendMessage(
                Component.text("Недостаточно монет! Нужно: ${economy.format(choice.cost)} (банк + кошелёк: ${economy.format(bank + wallet)})", NamedTextColor.RED),
            )
            return
        }

        val fromBank = minOf(bank, choice.cost)
        val fromWallet = choice.cost - fromBank
        if (fromBank > 0L) island.bankBalance = bank - fromBank
        if (fromWallet > 0L) economy.withdraw(player.uniqueId, fromWallet)

        choice.apply()
        manager.save()
        player.playSound(player.location, Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.25f)
        player.sendMessage(Component.text("✦ Улучшение острова куплено за ${economy.format(choice.cost)}!", NamedTextColor.GREEN))
        open(player, island)
    }

    private fun fillGlass(inv: Inventory) {
        val pane = ItemStack(Material.GRAY_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 0 until inv.size) inv.setItem(i, pane)
    }
}
