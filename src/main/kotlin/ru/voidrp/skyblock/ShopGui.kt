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
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

data class ShopItem(
    val material: Material,
    val title: String,
    val buyPrice: Long?,   // null = cannot buy
    val sellPrice: Long?,  // null = cannot sell
)

data class ShopCategory(
    val id: String,
    val title: String,
    val icon: Material,
    val slot: Int,
    val items: List<ShopItem>,
)

class ShopGui(
    private val plugin: VoidRpSkyblockPlugin,
    private val economy: EconomyManager,
    private val quests: QuestManager,
) : Listener {
    companion object {
        private val MAIN_TITLE = Component.text("Магазин SkyBlock · VoidRP", NamedTextColor.GOLD, TextDecoration.BOLD)
        private const val CAT_PREFIX = "Магазин · "

        val CATEGORIES: List<ShopCategory> = listOf(
            ShopCategory(
                id = "blocks",
                title = "Блоки и стройка",
                icon = Material.GRASS_BLOCK,
                slot = 10,
                items = listOf(
                    ShopItem(Material.COBBLESTONE, "Булыжник", 4, 1),
                    ShopItem(Material.STONE, "Камень", 8, 2),
                    ShopItem(Material.DIRT, "Земля", 10, 2),
                    ShopItem(Material.GRASS_BLOCK, "Дёрн", 25, 5),
                    ShopItem(Material.SAND, "Песок", 14, 3),
                    ShopItem(Material.GRAVEL, "Гравий", 14, 3),
                    ShopItem(Material.CLAY_BALL, "Глина", 12, 3),
                    ShopItem(Material.ICE, "Лёд", 60, 10),
                    ShopItem(Material.OBSIDIAN, "Обсидиан", 180, 35),
                    ShopItem(Material.QUARTZ_BLOCK, "Кварцевый блок", 45, 10),
                    ShopItem(Material.AMETHYST_BLOCK, "Аметистовый блок", 90, 22),
                    ShopItem(Material.GLOWSTONE, "Светокамень", 75, 18),
                    ShopItem(Material.SEA_LANTERN, "Морской фонарь", 120, 28),
                    ShopItem(Material.END_STONE, "Эндерняк", 50, 12),
                ),
            ),
            ShopCategory(
                id = "farming",
                title = "Ферма и природа",
                icon = Material.WHEAT,
                slot = 12,
                items = listOf(
                    ShopItem(Material.OAK_SAPLING, "Саженец дуба", 25, 4),
                    ShopItem(Material.SPRUCE_SAPLING, "Саженец ели", 25, 4),
                    ShopItem(Material.BIRCH_SAPLING, "Саженец берёзы", 25, 4),
                    ShopItem(Material.JUNGLE_SAPLING, "Саженец тропич. дерева", 40, 6),
                    ShopItem(Material.WHEAT_SEEDS, "Семена пшеницы", 15, 2),
                    ShopItem(Material.WHEAT, "Пшеница", 20, 6),
                    ShopItem(Material.CARROT, "Морковь", 25, 6),
                    ShopItem(Material.POTATO, "Картофель", 25, 6),
                    ShopItem(Material.SUGAR_CANE, "Тростник", 30, 7),
                    ShopItem(Material.CACTUS, "Кактус", 35, 8),
                    ShopItem(Material.MELON_SLICE, "Ломтик арбуза", 15, 4),
                    ShopItem(Material.PUMPKIN, "Тыква", 40, 12),
                    ShopItem(Material.NETHER_WART, "Адский нарост", 65, 16),
                    ShopItem(Material.BONE_MEAL, "Костная мука", 18, 4),
                ),
            ),
            ShopCategory(
                id = "ores",
                title = "Руды и ресурсы",
                icon = Material.DIAMOND,
                slot = 14,
                items = listOf(
                    ShopItem(Material.COAL, "Уголь", 22, 7),
                    ShopItem(Material.COPPER_INGOT, "Медный слиток", 28, 9),
                    ShopItem(Material.IRON_INGOT, "Железный слиток", 55, 18),
                    ShopItem(Material.GOLD_INGOT, "Золотой слиток", 85, 28),
                    ShopItem(Material.REDSTONE, "Редстоун", 25, 8),
                    ShopItem(Material.LAPIS_LAZULI, "Лазурит", 30, 9),
                    ShopItem(Material.QUARTZ, "Кварц", 26, 8),
                    ShopItem(Material.DIAMOND, "Алмаз", 350, 120),
                    ShopItem(Material.EMERALD, "Изумруд", 280, 95),
                    ShopItem(Material.NETHERITE_SCRAP, "Незеритовый лом", 1400, 450),
                    ShopItem(Material.ENDER_PEARL, "Жемчуг Края", 120, 32),
                    ShopItem(Material.BLAZE_ROD, "Огненный стержень", 160, 45),
                    ShopItem(Material.SLIME_BALL, "Сгусток слизи", 90, 24),
                    ShopItem(Material.GUNPOWDER, "Порох", 65, 18),
                ),
            ),
            ShopCategory(
                id = "spawns",
                title = "Яйца призыва и редкое",
                icon = Material.VILLAGER_SPAWN_EGG,
                slot = 16,
                items = listOf(
                    ShopItem(Material.COW_SPAWN_EGG, "Яйцо коровы", 450, null),
                    ShopItem(Material.SHEEP_SPAWN_EGG, "Яйцо овцы", 400, null),
                    ShopItem(Material.PIG_SPAWN_EGG, "Яйцо свиньи", 400, null),
                    ShopItem(Material.CHICKEN_SPAWN_EGG, "Яйцо курицы", 350, null),
                    ShopItem(Material.BEE_SPAWN_EGG, "Яйцо пчелы", 600, null),
                    ShopItem(Material.VILLAGER_SPAWN_EGG, "Яйцо жителя", 1800, null),
                    ShopItem(Material.LAVA_BUCKET, "Ведро лавы", 250, null),
                    ShopItem(Material.WATER_BUCKET, "Ведро воды", 150, null),
                    ShopItem(Material.SPONGE, "Губка", 500, 100),
                    ShopItem(Material.NAME_TAG, "Бирка", 400, 80),
                    ShopItem(Material.EXPERIENCE_BOTTLE, "Пузырёк опыта", 80, 15),
                    ShopItem(Material.TOTEM_OF_UNDYING, "Тотем бессмертия", 3500, 600),
                ),
            ),
        )

        val SELL_PRICE_BY_MATERIAL: Map<Material, Long> = CATEGORIES
            .flatMap { it.items }
            .filter { it.sellPrice != null }
            .associate { it.material to it.sellPrice!! }
    }

    fun openMain(player: Player) {
        val inv = Bukkit.createInventory(null, 27, MAIN_TITLE)
        fillGlass(inv)

        for (cat in CATEGORIES) {
            inv.setItem(
                cat.slot,
                makeIcon(
                    cat.icon,
                    Component.text(cat.title, NamedTextColor.YELLOW, TextDecoration.BOLD),
                    listOf(
                        Component.text("Товаров: ${cat.items.size}", NamedTextColor.GRAY),
                        Component.empty(),
                        Component.text("▶ Нажми, чтобы открыть", NamedTextColor.GREEN),
                    ),
                ),
            )
        }

        inv.setItem(
            22,
            makeIcon(
                Material.HOPPER,
                Component.text("Продать всё из инвентаря", NamedTextColor.AQUA, TextDecoration.BOLD),
                listOf(
                    Component.text("Баланс: ${economy.format(economy.getBalance(player.uniqueId))}", NamedTextColor.GOLD),
                    Component.text("Мгновенно продаст все скупаемые ресурсы", NamedTextColor.GRAY),
                    Component.text("или используй команду /sellall", NamedTextColor.DARK_GRAY),
                ),
            ),
        )

        player.openInventory(inv)
    }

    fun openCategory(player: Player, category: ShopCategory) {
        val title = Component.text("$CAT_PREFIX${category.title}", NamedTextColor.GOLD, TextDecoration.BOLD)
        val inv = Bukkit.createInventory(null, 36, title)
        fillGlass(inv)

        category.items.forEachIndexed { idx, item ->
            if (idx < 27) {
                val lore = mutableListOf<Component>()
                if (item.buyPrice != null) {
                    lore.add(Component.text("Купить: ${economy.format(item.buyPrice)} (ЛКМ ×1 · Shift+ЛКМ ×16)", NamedTextColor.GREEN))
                }
                if (item.sellPrice != null) {
                    lore.add(Component.text("Продать: ${economy.format(item.sellPrice)} (ПКМ ×1 · Shift+ПКМ всё)", NamedTextColor.AQUA))
                }
                inv.setItem(idx, makeIcon(item.material, Component.text(item.title, NamedTextColor.WHITE, TextDecoration.BOLD), lore))
            }
        }

        inv.setItem(
            31,
            makeIcon(
                Material.ARROW,
                Component.text("← Назад в категории", NamedTextColor.YELLOW),
                listOf(Component.text("Баланс: ${economy.format(economy.getBalance(player.uniqueId))}", NamedTextColor.GOLD)),
            ),
        )
        player.openInventory(inv)
    }

    fun sellAllInventory(player: Player): Pair<Int, Long> {
        var totalItems = 0
        var totalCoins = 0L
        val inv = player.inventory
        for (slot in 0 until 36) {
            val stack = inv.getItem(slot) ?: continue
            val price = SELL_PRICE_BY_MATERIAL[stack.type] ?: continue
            totalItems += stack.amount
            totalCoins += price * stack.amount
            inv.setItem(slot, null)
        }
        if (totalCoins > 0L) {
            val boosted = plugin.happyHour.isSellBoostActive()
            val tradeMult = plugin.islandManager.getIsland(player.uniqueId)?.upgrades?.tradeMultiplier() ?: 1.0
            val withTrade = kotlin.math.round(totalCoins * tradeMult).toLong()
            val finalCoins = if (boosted) withTrade * 2L else withTrade
            economy.deposit(player.uniqueId, finalCoins)
            quests.addProgress(player, QuestType.EARN_SHOP, finalCoins)
            player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.25f)
            var msg = Component.text("✦ Продано $totalItems предм. на сумму ", NamedTextColor.GREEN)
                .append(Component.text(economy.format(finalCoins), NamedTextColor.GOLD, TextDecoration.BOLD))
            if (tradeMult > 1.0) {
                val pct = kotlin.math.round((tradeMult - 1.0) * 100.0).toInt()
                msg = msg.append(Component.text(" (+$pct% гильдия)", NamedTextColor.AQUA))
            }
            if (boosted) {
                msg = msg.append(Component.text(" (x2 Счастливый час!)", NamedTextColor.YELLOW))
            }
            player.sendMessage(msg)
            return totalItems to finalCoins
        } else {
            player.sendMessage(Component.text("В инвентаре нет ресурсов для продажи.", NamedTextColor.YELLOW))
        }
        return totalItems to totalCoins
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val player = e.whoClicked as? Player ?: return
        val title = e.view.title()
        if (title == MAIN_TITLE) {
            e.isCancelled = true
            val cat = CATEGORIES.firstOrNull { it.slot == e.rawSlot }
            if (cat != null) {
                openCategory(player, cat)
                return
            }
            if (e.rawSlot == 22) {
                sellAllInventory(player)
                openMain(player)
            }
            return
        }

        val plainTitle = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(title)
        if (!plainTitle.startsWith(CAT_PREFIX)) return
        e.isCancelled = true

        val catName = plainTitle.removePrefix(CAT_PREFIX)
        val cat = CATEGORIES.firstOrNull { it.title == catName } ?: return
        if (e.rawSlot == 31) {
            openMain(player)
            return
        }
        val item = cat.items.getOrNull(e.rawSlot) ?: return

        when (e.click) {
            ClickType.LEFT, ClickType.SHIFT_LEFT -> {
                val price = item.buyPrice ?: run {
                    player.sendMessage(Component.text("Этот предмет нельзя купить.", NamedTextColor.RED))
                    return
                }
                val qty = if (e.click == ClickType.SHIFT_LEFT) 16 else 1
                val cost = price * qty
                if (!economy.withdraw(player.uniqueId, cost)) {
                    player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f)
                    player.sendMessage(Component.text("Недостаточно монет! Нужно: ${economy.format(cost)}", NamedTextColor.RED))
                    return
                }
                val leftover = player.inventory.addItem(ItemStack(item.material, qty))
                if (leftover.isNotEmpty()) {
                    leftover.values.forEach { player.world.dropItemNaturally(player.location, it) }
                }
                player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.35f)
                player.sendActionBar(Component.text("Куплено ${item.title} ×$qty за ${economy.format(cost)}", NamedTextColor.GREEN))
                openCategory(player, cat)
            }
            ClickType.RIGHT, ClickType.SHIFT_RIGHT -> {
                val price = item.sellPrice ?: run {
                    player.sendMessage(Component.text("Этот предмет не скупается.", NamedTextColor.RED))
                    return
                }
                val want = if (e.click == ClickType.SHIFT_RIGHT) Int.MAX_VALUE else 1
                var sold = 0
                val inv = player.inventory
                for (slot in 0 until 36) {
                    if (sold >= want) break
                    val stack = inv.getItem(slot) ?: continue
                    if (stack.type != item.material) continue
                    val take = minOf(stack.amount, want - sold)
                    sold += take
                    if (take >= stack.amount) inv.setItem(slot, null) else stack.amount -= take
                }
                if (sold <= 0) {
                    player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f)
                    player.sendActionBar(Component.text("У вас нет предмета «${item.title}»", NamedTextColor.RED))
                    return
                }
                val earned = price * sold
                economy.deposit(player.uniqueId, earned)
                quests.addProgress(player, QuestType.EARN_SHOP, earned)
                player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.2f)
                player.sendActionBar(Component.text("Продано ${item.title} ×$sold за +${economy.format(earned)}", NamedTextColor.AQUA))
                openCategory(player, cat)
            }
            else -> {}
        }
    }

    private fun fillGlass(inv: Inventory) {
        val filler = ItemStack(Material.GRAY_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 0 until inv.size) inv.setItem(i, filler)
    }

    private fun makeIcon(material: Material, name: Component, lore: List<Component>): ItemStack {
        return ItemStack(material).apply {
            editMeta { meta ->
                meta.displayName(name.decoration(TextDecoration.ITALIC, false))
                meta.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
            }
        }
    }
}
