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
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

enum class QuestType {
    BREAK_BLOCKS,
    PLACE_BLOCKS,
    KILL_MOBS,
    EARN_SHOP,
    MINE_SPECIAL,
}

data class DailyQuestDef(
    val id: String,
    val title: String,
    val desc: String,
    val type: QuestType,
    val goal: Long,
    val reward: Long,
    val icon: Material,
    val slot: Int,
)

data class PlayerQuestState(
    var day: String = LocalDate.now().toString(),
    val progress: MutableMap<String, Long> = mutableMapOf(),
    val claimed: MutableSet<String> = mutableSetOf(),
    val milestonesClaimed: MutableSet<Int> = mutableSetOf(),
)

class QuestManager(
    private val plugin: VoidRpSkyblockPlugin,
    private val economy: EconomyManager,
    private val islandManager: IslandManager,
) : Listener {
    companion object {
        private val TITLE = Component.text("Задания и вехи · VoidRP", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD)

        val DAILY_QUESTS = listOf(
            DailyQuestDef("miner", "Шахтёр дня", "Сломай 120 любых блоков", QuestType.BREAK_BLOCKS, 120, 300, Material.IRON_PICKAXE, 10),
            DailyQuestDef("builder", "Строитель неба", "Поставь 80 блоков на острове", QuestType.PLACE_BLOCKS, 80, 250, Material.OAK_PLANKS, 11),
            DailyQuestDef("hunter", "Охотник островов", "Убей 15 любых мобов", QuestType.KILL_MOBS, 15, 350, Material.IRON_SWORD, 12),
            DailyQuestDef("trader", "Торговец дня", "Продай товаров в /shop на 500 ⛃", QuestType.EARN_SHOP, 500, 300, Material.GOLD_INGOT, 13),
            DailyQuestDef("pioneer", "Первопроходец", "Добудь 40 блоков OneBlock или руд", QuestType.MINE_SPECIAL, 40, 400, Material.DIAMOND, 14),
        )

        val MILESTONES = listOf(
            Triple(5, 500L, 19),
            Triple(20, 1500L, 21),
            Triple(50, 5000L, 23),
        )
    }

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val file = File(plugin.dataFolder, "quests.json")
    private val states = ConcurrentHashMap<String, PlayerQuestState>()

    fun load() {
        if (!file.exists()) {
            save()
            return
        }
        runCatching {
            val type = object : TypeToken<Map<String, PlayerQuestState>>() {}.type
            val map: Map<String, PlayerQuestState>? = gson.fromJson(file.readText(Charsets.UTF_8), type)
            if (map != null) {
                states.clear()
                states.putAll(map)
            }
        }.onFailure {
            plugin.logger.warning("Failed to load quests.json: ${it.message}")
        }
    }

    @Synchronized
    fun save() {
        plugin.dataFolder.mkdirs()
        val tmp = File(plugin.dataFolder, "quests.json.tmp")
        tmp.writeText(gson.toJson(states), Charsets.UTF_8)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun stateOf(uuid: UUID): PlayerQuestState {
        val today = LocalDate.now().toString()
        val st = states.computeIfAbsent(uuid.toString()) { PlayerQuestState(day = today) }
        if (st.day != today) {
            st.day = today
            st.progress.clear()
            st.claimed.clear()
        }
        return st
    }

    fun addProgress(player: Player, type: QuestType, amount: Long = 1L) {
        if (amount <= 0L) return
        val st = stateOf(player.uniqueId)
        for (q in DAILY_QUESTS) {
            if (q.type != type || st.claimed.contains(q.id)) continue
            val prev = st.progress.getOrDefault(q.id, 0L)
            val next = (prev + amount).coerceAtMost(q.goal)
            st.progress[q.id] = next
            if (prev < q.goal && next >= q.goal) {
                player.sendMessage(
                    Component.text("★ Задание выполнено: ", NamedTextColor.GREEN)
                        .append(Component.text(q.title, NamedTextColor.YELLOW, TextDecoration.BOLD))
                        .append(Component.text(" — забери награду в /is quests!", NamedTextColor.GRAY)),
                )
                player.playSound(player.location, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.3f)
            }
        }
    }

    fun openGui(player: Player) {
        val inv = Bukkit.createInventory(null, 36, TITLE)
        fillGlass(inv)
        val st = stateOf(player.uniqueId)

        for (q in DAILY_QUESTS) {
            val cur = st.progress.getOrDefault(q.id, 0L)
            val isClaimed = st.claimed.contains(q.id)
            val canClaim = !isClaimed && cur >= q.goal
            val statusLine = when {
                isClaimed -> Component.text("✔ Награда получена", NamedTextColor.DARK_GREEN)
                canClaim -> Component.text("▶ Нажми, чтобы забрать ${economy.format(q.reward)}!", NamedTextColor.GREEN, TextDecoration.BOLD)
                else -> Component.text("Прогресс: $cur / ${q.goal}", NamedTextColor.AQUA)
            }
            inv.setItem(
                q.slot,
                makeIcon(
                    if (isClaimed) Material.LIME_STAINED_GLASS_PANE else q.icon,
                    Component.text(q.title, if (canClaim) NamedTextColor.GREEN else NamedTextColor.YELLOW, TextDecoration.BOLD),
                    listOf(
                        Component.text(q.desc, NamedTextColor.GRAY),
                        Component.text("Награда: ${economy.format(q.reward)}", NamedTextColor.GOLD),
                        Component.empty(),
                        statusLine,
                    ),
                ),
            )
        }

        val islandLevel = islandManager.getIsland(player.uniqueId)?.level ?: 0L
        for ((lvlReq, reward, slot) in MILESTONES) {
            val claimed = st.milestonesClaimed.contains(lvlReq)
            val ready = !claimed && islandLevel >= lvlReq
            val status = when {
                claimed -> Component.text("✔ Веха получена", NamedTextColor.DARK_GREEN)
                ready -> Component.text("▶ Нажми, чтобы забрать ${economy.format(reward)}!", NamedTextColor.GREEN, TextDecoration.BOLD)
                else -> Component.text("Уровень острова: $islandLevel / $lvlReq", NamedTextColor.AQUA)
            }
            inv.setItem(
                slot,
                makeIcon(
                    if (claimed) Material.EMERALD_BLOCK else Material.NETHER_STAR,
                    Component.text("Веха: Остров $lvlReq ур.", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD),
                    listOf(
                        Component.text("Достигни $lvlReq уровня острова (/is level)", NamedTextColor.GRAY),
                        Component.text("Награда: ${economy.format(reward)}", NamedTextColor.GOLD),
                        Component.empty(),
                        status,
                    ),
                ),
            )
        }

        player.openInventory(inv)
    }

    @EventHandler
    fun onClick(e: InventoryClickEvent) {
        val player = e.whoClicked as? Player ?: return
        if (e.view.title() != TITLE) return
        e.isCancelled = true

        val st = stateOf(player.uniqueId)
        val q = DAILY_QUESTS.firstOrNull { it.slot == e.rawSlot }
        if (q != null) {
            if (st.claimed.contains(q.id)) return
            val cur = st.progress.getOrDefault(q.id, 0L)
            if (cur < q.goal) {
                player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f)
                return
            }
            st.claimed.add(q.id)
            economy.deposit(player.uniqueId, q.reward)
            save()
            economy.save()
            player.playSound(player.location, Sound.ENTITY_PLAYER_LEVELUP, 0.9f, 1.25f)
            player.sendMessage(Component.text("★ Вы получили ${economy.format(q.reward)} за задание «${q.title}»!", NamedTextColor.GREEN))
            openGui(player)
            return
        }

        val m = MILESTONES.firstOrNull { it.third == e.rawSlot }
        if (m != null) {
            val (lvlReq, reward, _) = m
            if (st.milestonesClaimed.contains(lvlReq)) return
            val islandLevel = islandManager.getIsland(player.uniqueId)?.level ?: 0L
            if (islandLevel < lvlReq) {
                player.playSound(player.location, Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f)
                return
            }
            st.milestonesClaimed.add(lvlReq)
            economy.deposit(player.uniqueId, reward)
            save()
            economy.save()
            player.playSound(player.location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.1f)
            player.sendMessage(Component.text("★ Веха «Остров $lvlReq ур.» выполнена: +${economy.format(reward)}!", NamedTextColor.GOLD))
            openGui(player)
        }
    }

    private fun fillGlass(inv: Inventory) {
        val filler = ItemStack(Material.BLACK_STAINED_GLASS_PANE).apply {
            editMeta { it.displayName(Component.text(" ")) }
        }
        for (i in 0 until inv.size) inv.setItem(i, filler)
    }

    private fun makeIcon(mat: Material, name: Component, lore: List<Component>): ItemStack {
        return ItemStack(mat).apply {
            editMeta { m ->
                m.displayName(name.decoration(TextDecoration.ITALIC, false))
                m.lore(lore.map { it.decoration(TextDecoration.ITALIC, false) })
            }
        }
    }
}
