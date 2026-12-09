package ru.voidrp.skyblock

import com.google.gson.Gson
import org.bukkit.Bukkit
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentLinkedDeque

data class FeedEvent(
    val timestamp: Long,
    val type: String,
    val title: String,
    val text: String,
)

class EventFeedService(private val plugin: VoidRpSkyblockPlugin) {
    private val gson = Gson()
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
    private val recent = ConcurrentLinkedDeque<FeedEvent>()

    fun recentEvents(): List<FeedEvent> = recent.toList()

    fun publish(type: String, title: String, text: String, colorHex: Int = 0x10B981) {
        val ev = FeedEvent(System.currentTimeMillis(), type, title, text)
        recent.addFirst(ev)
        while (recent.size > 15) recent.pollLast()

        val discordUrl = plugin.config.getString("feed.discord-webhook-url", "")?.trim().orEmpty()
        val tgToken = plugin.config.getString("feed.telegram-bot-token", "")?.trim().orEmpty()
        val tgChat = plugin.config.getString("feed.telegram-chat-id", "")?.trim().orEmpty()

        if (discordUrl.isEmpty() && (tgToken.isEmpty() || tgChat.isEmpty())) return

        Bukkit.getScheduler().runTaskAsynchronously(plugin, Runnable {
            if (discordUrl.isNotEmpty()) sendDiscord(discordUrl, title, text, colorHex)
            if (tgToken.isNotEmpty() && tgChat.isNotEmpty()) sendTelegram(tgToken, tgChat, title, text)
        })
    }

    private fun sendDiscord(url: String, title: String, text: String, color: Int) {
        try {
            val payload = mapOf(
                "username" to "VoidRP: SkyBlock",
                "embeds" to listOf(
                    mapOf(
                        "title" to title,
                        "description" to text,
                        "color" to color,
                    )
                )
            )
            val req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(6))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(payload)))
                .build()
            http.send(req, HttpResponse.BodyHandlers.discarding())
        } catch (ex: Exception) {
            plugin.logger.warning("Discord feed send failed: ${ex.message}")
        }
    }

    private fun sendTelegram(token: String, chatId: String, title: String, text: String) {
        try {
            val body = mapOf(
                "chat_id" to chatId,
                "text" to "🏝 $title\n$text",
                "disable_web_page_preview" to true,
            )
            val req = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot$token/sendMessage"))
                .timeout(Duration.ofSeconds(6))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(gson.toJson(body)))
                .build()
            http.send(req, HttpResponse.BodyHandlers.discarding())
        } catch (ex: Exception) {
            plugin.logger.warning("Telegram feed send failed: ${ex.message}")
        }
    }
}
