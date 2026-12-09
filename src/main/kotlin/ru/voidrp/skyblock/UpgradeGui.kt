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

class UpgradeGui(
    private val manager: IslandManager,
    private val economy: EconomyManager,
) : Listener {
    companion object {
        private val TITLE = Component.text("Прокачка острова · VoidRP", NamedTextColor.AQUA, TextDecoration.BOLD)
        private val COSTS = longArrayOf(0L, 1000L, 3500L, 9000L, 20000L) // cost to upgrade from lvl 1->2, 2->3, 3->4, 4->5
    }

    fun open(player: Player, island: Island) {
        val inv = Bukkit.createInventory(null, 27, TITLE)
        fillGlass(inv)

        val u = island.upgrades
        inv.setItem(
            10,
            upgradeCard(
                Material.STRUCTURE_VOID,
                "Границы острова",
                u.borderLevel,
                "Текущий размер: ${island.radius * 2}×${island.radius * 2}",
                "Расширяет приват острова до 384×384",
            ),
        )
        inv.setItem(
            12,
            upgradeCard(
                Material.DIAMOND_ORE,
                "Генератор руд и удача",
                u.oreLevel,
                "Бонус редких руд и сундуков: +${(u.oreLevel - 1) * 25}%",
                "Улучшает генератор булыжника и сундуки OneBlock",
            ),
        )
        inv.setItem(
            14,
            upgradeCard(
                Material.PLAYER_HEAD,
                "Слоты коопа",
                u.coopLevel,
                "Макс. участников: ${u.maxMembers()} (сейчас ${island.members.size + 1})",
                "Позволяет пригласить больше друзей на остров",
            ),
        )
        inv.setItem(
            16,
            upgradeCard(
                Material.BONE_MEAL,
                "Скорость роста",
                u.growthLevel,
                "Бонусный тик урожая: +${(u.growthLevel - 1) * 20}%",
                "Ускоряет рост пшеницы, овощей и саженцев",
            ),
        )
        inv.setItem(
            22,
            ItemStack(Material.GOLD_INGOT).apply {
                editMeta { m ->
                    m.displayName(Component.text("Ваш баланс: ${economy.format(economy.getBalance(player.uniqueId))}", NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                }
            },
        )
        player.openInventory(inv)
    }

    private fun upgradeCard(mat: Material, title: String, level: Int, currentLine: String, desc: String): ItemStack {
        val isMax = level >= 5
        val cost = if (isMax) 0L else COSTS[level]
        val lore = listOf(
            Component.text("Уровень: $level / 5", NamedTextColor.YELLOW),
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
        val (curLevel, apply) = when (e.rawSlot) {
            10 -> u.borderLevel to { u.borderLevel++; island.radius = u.radiusForBorder() }
            12 -> u.oreLevel to { u.oreLevel++ }
            14 -> u.coopLevel to { u.coopLevel++ }
            16 -> u.growthLevel to { u.growthLevel++ }
            else -> return
        }

        if (curLevel >= 5) {
            player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f)
            return
        }
        val cost = COSTS[curLevel]
        if (!economy.withdraw(player.uniqueId, cost)) {
            player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f)
            player.sendMessage(Component.text("Недостаточно монет! Нужно: ${economy.format(cost)}", NamedTextColor.RED))
            return
        }

        apply()
        manager.save()
        economy.save()
        player.playSound(player.location, Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.2f)
        player.sendMessage(Component.text("★ Улучшение острова успешно куплено за ${economy.format(cost)}!", NamedTextColor.GREEN))
        open(player, island)
    }

    private fun fillGlass(inv: Inventory) {
        val filler = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 0 until inv.size) inv.setItem(i, filler)
    }
}
