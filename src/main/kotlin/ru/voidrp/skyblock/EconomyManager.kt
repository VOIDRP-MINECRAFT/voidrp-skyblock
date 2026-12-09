package ru.voidrp.skyblock

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Local SkyBlock server currency ("SkyCoins" / монеты) — separate from global VoidCoin.
 */
class EconomyManager(private val plugin: VoidRpSkyblockPlugin) {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val file = File(plugin.dataFolder, "economy.json")
    private val balances = ConcurrentHashMap<String, Long>()

    fun load() {
        if (!file.exists()) {
            save()
            return
        }
        runCatching {
            val type = object : TypeToken<Map<String, Long>>() {}.type
            val map: Map<String, Long>? = gson.fromJson(file.readText(Charsets.UTF_8), type)
            if (map != null) {
                balances.clear()
                balances.putAll(map)
            }
        }.onFailure {
            plugin.logger.severe("Failed to load economy.json: ${it.message}")
        }
    }

    @Synchronized
    fun save() {
        plugin.dataFolder.mkdirs()
        val tmp = File(plugin.dataFolder, "economy.json.tmp")
        tmp.writeText(gson.toJson(balances), Charsets.UTF_8)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun getBalance(uuid: UUID): Long = balances.getOrDefault(uuid.toString(), 250L)

    fun setBalance(uuid: UUID, amount: Long) {
        balances[uuid.toString()] = amount.coerceAtLeast(0L)
    }

    fun deposit(uuid: UUID, amount: Long): Long {
        if (amount <= 0L) return getBalance(uuid)
        val next = getBalance(uuid) + amount
        balances[uuid.toString()] = next
        return next
    }

    fun withdraw(uuid: UUID, amount: Long): Boolean {
        if (amount <= 0L) return true
        val cur = getBalance(uuid)
        if (cur < amount) return false
        balances[uuid.toString()] = cur - amount
        return true
    }

    fun format(amount: Long): String = String.format("%,d", amount).replace(',', ' ') + " ⛃"
}
