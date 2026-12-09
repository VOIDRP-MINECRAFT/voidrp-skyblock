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
import org.bukkit.inventory.ItemStack

/**
 * Guest permissions GUI (/is perms) — owner toggles what visitors can do on the island.
 */
class PermsGui(private val manager: IslandManager) : Listener {
    companion object {
        private val TITLE = Component.text("Права гостей · VoidRP", NamedTextColor.YELLOW, TextDecoration.BOLD)
    }

    fun open(player: Player, island: Island) {
        val inv = Bukkit.createInventory(null, 27, TITLE)
        val filler = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 0 until 27) inv.setItem(i, filler)

        val p = island.guestPerms ?: GuestPerms().also { island.guestPerms = it }
        inv.setItem(11, permIcon(Material.OAK_DOOR, "Двери, кнопки и рычаги", p.useDoorsButtons, "Гости могут открывать двери и нажимать кнопки"))
        inv.setItem(13, permIcon(Material.CHEST, "Сундуки и бочки", p.openContainers, "Гости могут открывать контейнеры на острове"))
        inv.setItem(15, permIcon(Material.IRON_SWORD, "Атака мобов", p.damageMobs, "Гости могут бить мобов на вашем острове"))
        player.openInventory(inv)
    }

    private fun permIcon(mat: Material, name: String, enabled: Boolean, desc: String): ItemStack {
        return ItemStack(mat).apply {
            editMeta { m ->
                m.displayName(Component.text(name, NamedTextColor.WHITE, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                m.lore(
                    listOf(
                        Component.text(desc, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                        Component.empty(),
                        Component.text(
                            if (enabled) "✔ РАЗРЕШЕНО (нажми, чтобы выключить)" else "✖ ЗАПРЕЩЕНО (нажми, чтобы включить)",
                            if (enabled) NamedTextColor.GREEN else NamedTextColor.RED,
                            TextDecoration.BOLD,
                        ).decoration(TextDecoration.ITALIC, false),
                    ),
                )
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
            player.sendMessage(Component.text("Настраивать права может только владелец острова.", NamedTextColor.RED))
            return
        }
        val p = island.guestPerms ?: GuestPerms().also { island.guestPerms = it }
        when (e.rawSlot) {
            11 -> p.useDoorsButtons = !p.useDoorsButtons
            13 -> p.openContainers = !p.openContainers
            15 -> p.damageMobs = !p.damageMobs
            else -> return
        }
        manager.save()
        player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.8f, 1.2f)
        open(player, island)
    }
}
