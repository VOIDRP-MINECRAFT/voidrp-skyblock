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

class IslandGui(
    private val manager: IslandManager,
) : Listener {
    companion object {
        private val CREATE_TITLE = Component.text("Выбор режима острова · VoidRP", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD)
        private val MENU_TITLE = Component.text("Управление островом · VoidRP", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD)
    }

    fun openCreateMenu(player: Player) {
        val inv = Bukkit.createInventory(null, 27, CREATE_TITLE)
        fillGlass(inv)

        inv.setItem(
            11,
            icon(
                Material.GRASS_BLOCK,
                Component.text("OneBlock", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD),
                listOf(
                    Component.text("Один бесконечный блок с 8 фазами:", NamedTextColor.GRAY),
                    Component.text("Лес → Пещеры → Пустыня → Незер → Энд → Эфир", NamedTextColor.AQUA),
                    Component.text("Сундуки-сюрпризы, мобы и BossBar-прогресс.", NamedTextColor.GRAY),
                    Component.empty(),
                    Component.text("▶ Нажми, чтобы создать OneBlock", NamedTextColor.GREEN),
                ),
            ),
        )

        inv.setItem(
            15,
            icon(
                Material.OAK_SAPLING,
                Component.text("Классический SkyBlock", NamedTextColor.GOLD, TextDecoration.BOLD),
                listOf(
                    Component.text("Уютный стартовый остров с деревом,", NamedTextColor.GRAY),
                    Component.text("сундуком, лавой и льдом.", NamedTextColor.GRAY),
                    Component.text("Прокачиваемый генератор руд по уровню!", NamedTextColor.AQUA),
                    Component.empty(),
                    Component.text("▶ Нажми, чтобы создать SkyBlock", NamedTextColor.GREEN),
                ),
            ),
        )

        player.openInventory(inv)
    }

    fun openMainMenu(player: Player, island: Island) {
        val inv = Bukkit.createInventory(null, 27, MENU_TITLE)
        fillGlass(inv)

        val (_, phase) = OneBlockPhases.phaseFor(island.blocksBroken)
        inv.setItem(
            10,
            icon(
                Material.ENDER_PEARL,
                Component.text("Телепорт на остров", NamedTextColor.GREEN, TextDecoration.BOLD),
                listOf(Component.text("Вернуться на точку дома (/is home)", NamedTextColor.GRAY)),
            ),
        )

        inv.setItem(
            12,
            icon(
                if (island.mode == IslandMode.ONEBLOCK) Material.AMETHYST_CLUSTER else Material.DIAMOND_PICKAXE,
                Component.text("Уровень острова: ${island.level}", NamedTextColor.AQUA, TextDecoration.BOLD),
                listOf(
                    Component.text("Режим: ${island.mode.displayName}", NamedTextColor.GRAY),
                    if (island.mode == IslandMode.ONEBLOCK) {
                        Component.text("Фаза: ${phase.title} (${island.blocksBroken} бл.)", NamedTextColor.LIGHT_PURPLE)
                    } else {
                        Component.text("Границы: ${island.radius * 2}x${island.radius * 2}", NamedTextColor.GRAY)
                    },
                    Component.text("Участников: ${island.members.size + 1}", NamedTextColor.GRAY),
                    Component.empty(),
                    Component.text("▶ Нажми, чтобы пересчитать уровень", NamedTextColor.YELLOW),
                ),
            ),
        )

        inv.setItem(
            14,
            icon(
                Material.ANVIL,
                Component.text("Прокачка острова", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD),
                listOf(Component.text("Границы, генератор руд, кооп, рост (/is upgrade)", NamedTextColor.GRAY)),
            ),
        )

        inv.setItem(
            15,
            icon(
                Material.EMERALD,
                Component.text("Магазин SkyBlock", NamedTextColor.GREEN, TextDecoration.BOLD),
                listOf(Component.text("Покупка и продажа ресурсов (/shop)", NamedTextColor.GRAY)),
            ),
        )

        inv.setItem(
            16,
            icon(
                if (island.publicVisit) Material.LIME_DYE else Material.RED_DYE,
                Component.text(
                    if (island.publicVisit) "Визиты: ОТКРЫТЫ" else "Визиты: ЗАКРЫТЫ",
                    if (island.publicVisit) NamedTextColor.GREEN else NamedTextColor.RED,
                    TextDecoration.BOLD,
                ),
                listOf(Component.text("Нажми, чтобы переключить /is visit", NamedTextColor.GRAY)),
            ),
        )

        inv.setItem(
            22,
            icon(
                Material.GOLD_INGOT,
                Component.text("Топ островов", NamedTextColor.GOLD, TextDecoration.BOLD),
                listOf(Component.text("Показать рейтинг лучших островов (/is top)", NamedTextColor.GRAY)),
            ),
        )

        player.openInventory(inv)
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val player = e.whoClicked as? Player ?: return
        val title = e.view.title()
        if (title != CREATE_TITLE && title != MENU_TITLE) return
        e.isCancelled = true

        if (title == CREATE_TITLE) {
            when (e.rawSlot) {
                11 -> {
                    player.closeInventory()
                    val isl = manager.createIsland(player, IslandMode.ONEBLOCK)
                    manager.teleportHome(player, isl)
                    player.playSound(player.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.1f)
                    player.sendMessage(Component.text("★ Остров OneBlock создан! Ломай блок под ногами.", NamedTextColor.LIGHT_PURPLE))
                }
                15 -> {
                    player.closeInventory()
                    val isl = manager.createIsland(player, IslandMode.CLASSIC)
                    manager.teleportHome(player, isl)
                    player.playSound(player.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.1f)
                    player.sendMessage(Component.text("★ Классический SkyBlock создан! Загляни в сундук.", NamedTextColor.GOLD))
                }
            }
            return
        }

        val island = manager.getIsland(player.uniqueId) ?: return
        when (e.rawSlot) {
            10 -> {
                player.closeInventory()
                manager.teleportHome(player, island)
            }
            12 -> {
                val lvl = manager.recalculateLevel(island)
                manager.save()
                player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f)
                player.sendMessage(Component.text("✦ Уровень вашего острова: $lvl", NamedTextColor.AQUA))
                openMainMenu(player, island)
            }
            14 -> {
                player.closeInventory()
                player.performCommand("is upgrade")
            }
            15 -> {
                player.closeInventory()
                player.performCommand("shop")
            }
            22 -> {
                player.closeInventory()
                player.performCommand("is top")
            }
            16 -> {
                if (island.ownerUuid == player.uniqueId.toString()) {
                    island.publicVisit = !island.publicVisit
                    manager.save()
                    player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.7f, 1.2f)
                    openMainMenu(player, island)
                } else {
                    player.sendMessage(Component.text("Только владелец острова может менять доступ.", NamedTextColor.RED))
                }
            }
        }
    }

    private fun fillGlass(inv: Inventory) {
        val filler = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 0 until inv.size) inv.setItem(i, filler)
    }

    private fun icon(material: Material, name: Component, lore: List<Component>): ItemStack {
        return ItemStack(material).apply {
            editMeta { meta ->
                meta.displayName(name.decoration(TextDecoration.ITALIC, false))
                meta.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
            }
        }
    }
}
