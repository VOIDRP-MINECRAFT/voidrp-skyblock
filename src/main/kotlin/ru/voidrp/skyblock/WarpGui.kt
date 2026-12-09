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
 * Public islands directory (/is warps) — browse & teleport to open islands in 1 click.
 */
class WarpGui(private val manager: IslandManager) : Listener {
    companion object {
        private val TITLE = Component.text("Каталог островов · VoidRP", NamedTextColor.AQUA, TextDecoration.BOLD)
    }

    private fun openIslands(): List<Island> {
        return manager.topIslands(45).filter { it.publicVisit }
    }

    fun open(player: Player) {
        val list = openIslands()
        val inv = Bukkit.createInventory(null, 54, TITLE)
        val filler = ItemStack(Material.GRAY_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 45 until 54) inv.setItem(i, filler)

        list.forEachIndexed { idx, isl ->
            val iconMat = if (isl.mode == IslandMode.ONEBLOCK) Material.GRASS_BLOCK else Material.OAK_SAPLING
            val cname = isl.customName.orEmpty()
            val title = if (cname.isNotBlank()) cname else "Остров ${isl.ownerName}"
            val lore = mutableListOf<Component>(
                Component.text("Владелец: ${isl.ownerName}", NamedTextColor.GRAY),
                Component.text("Режим: ${isl.mode.displayName}", NamedTextColor.AQUA),
                Component.text("Уровень: ${isl.level} · Участников: ${isl.members.size + 1}", NamedTextColor.YELLOW),
            )
            if (isl.pvpZone?.enabled == true) {
                lore.add(Component.text("⚔ Есть активная PvP-арена", NamedTextColor.RED))
            }
            lore.add(Component.empty())
            lore.add(Component.text("▶ Нажми, чтобы телепортироваться", NamedTextColor.GREEN))

            inv.setItem(
                idx,
                ItemStack(iconMat).apply {
                    editMeta { m ->
                        m.displayName(Component.text(title, NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                        m.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
                    }
                },
            )
        }

        inv.setItem(
            49,
            ItemStack(Material.COMPASS).apply {
                editMeta { m ->
                    m.displayName(Component.text("Открытых островов: ${list.size}", NamedTextColor.WHITE, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                }
            },
        )
        player.openInventory(inv)
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val player = e.whoClicked as? Player ?: return
        if (e.view.title() != TITLE) return
        e.isCancelled = true
        if (e.rawSlot !in 0..44) return

        val isl = openIslands().getOrNull(e.rawSlot) ?: return
        player.closeInventory()
        manager.teleportHome(player, isl)
        player.playSound(player.location, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f)
        player.sendMessage(Component.text("✦ Вы в гостях у ${isl.ownerName}!", NamedTextColor.AQUA))
    }
}
