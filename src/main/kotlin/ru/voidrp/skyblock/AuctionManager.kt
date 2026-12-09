package ru.voidrp.skyblock

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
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
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

data class AuctionListing(
    val id: String,
    val sellerUuid: String,
    val sellerName: String,
    val price: Long,
    val itemBase64: String,
    val createdAt: Long = System.currentTimeMillis(),
)

class AuctionManager(
    private val plugin: VoidRpSkyblockPlugin,
    private val economy: EconomyManager,
) : Listener {
    companion object {
        private val TITLE = Component.text("Аукцион игроков · VoidRP", NamedTextColor.GOLD, TextDecoration.BOLD)
        private const val MAX_PER_PLAYER = 5
        private const val MAX_PRICE = 1_000_000L
    }

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val file = File(plugin.dataFolder, "auction.json")
    private val listings = CopyOnWriteArrayList<AuctionListing>()

    fun load() {
        if (!file.exists()) {
            save()
            return
        }
        runCatching {
            val type = object : TypeToken<List<AuctionListing>>() {}.type
            val loaded: List<AuctionListing>? = gson.fromJson(file.readText(Charsets.UTF_8), type)
            if (loaded != null) {
                listings.clear()
                listings.addAll(loaded)
            }
        }.onFailure {
            plugin.logger.warning("Failed to load auction.json: ${it.message}")
        }
    }

    @Synchronized
    fun save() {
        plugin.dataFolder.mkdirs()
        val tmp = File(plugin.dataFolder, "auction.json.tmp")
        tmp.writeText(gson.toJson(listings), Charsets.UTF_8)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun snapshotForWeb(limit: Int = 50): List<Map<String, Any>> {
        return listings.take(limit).mapNotNull { l ->
            val stack = runCatching {
                ItemStack.deserializeBytes(Base64.getDecoder().decode(l.itemBase64))
            }.getOrNull() ?: return@mapNotNull null
            val enchants = stack.enchantments.entries.map { "${it.key.key.key} ${it.value}" }
            mapOf(
                "id" to l.id,
                "seller" to l.sellerName,
                "price" to l.price,
                "material" to stack.type.name.lowercase(),
                "amount" to stack.amount,
                "enchantments" to enchants,
                "created_at" to l.createdAt,
            )
        }
    }

    fun listHandItem(player: Player, price: Long) {
        if (price <= 0L || price > MAX_PRICE) {
            player.sendMessage(Component.text("Цена должна быть от 1 до $MAX_PRICE ⛃.", NamedTextColor.RED))
            return
        }
        val activeMine = listings.count { it.sellerUuid == player.uniqueId.toString() }
        if (activeMine >= MAX_PER_PLAYER) {
            player.sendMessage(Component.text("У вас уже $MAX_PER_PLAYER активных лотов на аукционе.", NamedTextColor.RED))
            return
        }
        val hand = player.inventory.itemInMainHand
        if (hand.type == Material.AIR || hand.amount <= 0) {
            player.sendMessage(Component.text("Возьмите предмет в правую руку!", NamedTextColor.RED))
            return
        }
        val copy = hand.clone()
        val b64 = Base64.getEncoder().encodeToString(copy.serializeAsBytes())
        player.inventory.setItemInMainHand(null)

        val listing = AuctionListing(
            id = UUID.randomUUID().toString().substring(0, 8),
            sellerUuid = player.uniqueId.toString(),
            sellerName = player.name,
            price = price,
            itemBase64 = b64,
        )
        listings.add(0, listing)
        save()
        player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f)
        player.sendMessage(Component.text("★ Предмет выставлен на /ah за ${economy.format(price)}!", NamedTextColor.GREEN))
    }

    fun openGui(player: Player) {
        val inv = Bukkit.createInventory(null, 54, TITLE)
        val filler = ItemStack(Material.GRAY_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 45 until 54) inv.setItem(i, filler)

        listings.take(45).forEachIndexed { idx, l ->
            val item = runCatching {
                ItemStack.deserializeBytes(Base64.getDecoder().decode(l.itemBase64))
            }.getOrNull() ?: return@forEachIndexed
            val isMine = l.sellerUuid == player.uniqueId.toString()
            item.editMeta { meta ->
                val lore = (meta.lore() ?: mutableListOf()).toMutableList()
                lore.add(Component.empty())
                lore.add(Component.text("Продавец: ${l.sellerName}", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false))
                lore.add(Component.text("Цена: ${economy.format(l.price)}", NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                lore.add(
                    Component.text(
                        if (isMine) "▶ Нажми, чтобы снять с продажи" else "▶ Нажми, чтобы купить",
                        if (isMine) NamedTextColor.YELLOW else NamedTextColor.GREEN,
                    ).decoration(TextDecoration.ITALIC, false),
                )
                meta.lore(lore)
            }
            inv.setItem(idx, item)
        }

        inv.setItem(
            49,
            ItemStack(Material.GOLD_INGOT).apply {
                editMeta { m ->
                    m.displayName(Component.text("Баланс: ${economy.format(economy.getBalance(player.uniqueId))}", NamedTextColor.GOLD, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false))
                    m.lore(listOf(Component.text("Выставить предмет: /ah sell <цена>", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)))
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

        val listing = listings.getOrNull(e.rawSlot) ?: return
        if (!listings.remove(listing)) return

        val rawItem = runCatching {
            ItemStack.deserializeBytes(Base64.getDecoder().decode(listing.itemBase64))
        }.getOrNull() ?: return

        val isMine = listing.sellerUuid == player.uniqueId.toString()
        if (isMine) {
            save()
            val leftover = player.inventory.addItem(rawItem)
            leftover.values.forEach { player.world.dropItemNaturally(player.location, it) }
            player.playSound(player.location, Sound.UI_BUTTON_CLICK, 0.8f, 1.1f)
            player.sendMessage(Component.text("✦ Лот снят с аукциона и возвращён в инвентарь.", NamedTextColor.YELLOW))
            openGui(player)
            return
        }

        if (!economy.withdraw(player.uniqueId, listing.price)) {
            // Put listing back
            listings.add(minOf(e.rawSlot, listings.size), listing)
            player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f)
            player.sendMessage(Component.text("Недостаточно монет! Нужно: ${economy.format(listing.price)}", NamedTextColor.RED))
            return
        }

        val sellerUuid = runCatching { UUID.fromString(listing.sellerUuid) }.getOrNull()
        if (sellerUuid != null) {
            economy.deposit(sellerUuid, listing.price)
            Bukkit.getPlayer(sellerUuid)?.sendMessage(
                Component.text("★ Ваш лот на аукционе купил ${player.name} за +${economy.format(listing.price)}!", NamedTextColor.GREEN),
            )
        }
        save()
        economy.save()

        val leftover = player.inventory.addItem(rawItem)
        leftover.values.forEach { player.world.dropItemNaturally(player.location, it) }
        player.playSound(player.location, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.3f)
        player.sendMessage(Component.text("★ Вы купили лот у ${listing.sellerName} за ${economy.format(listing.price)}!", NamedTextColor.GREEN))
        openGui(player)
    }
}
