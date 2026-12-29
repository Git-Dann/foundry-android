package uk.co.gitwork.foundry.core.model

import java.time.Instant

/** How loudly something arrives, and so which of Android's channels it goes in. */
enum class NewsKind { FOR_YOU, MESSAGE, OUTAGE, DIGEST }

/**
 * One notification, however it reached the phone: pushed by Foundry, or found by asking. Both become
 * this first, so they look and behave the same.
 */
data class News(
    /** The bell row it is, when there is one. */
    val id: String?,
    val event: String,
    val title: String,
    val body: String?,
    val path: String?,
    val action: NoticeAction?,
    val senderName: String?,
    /** Always https. */
    val senderPhoto: String?,
    val kind: NewsKind,
    val at: Instant,
    /** A client's own request, when that's what it's about and there's no [path]. */
    val requestId: String? = null,
) {
    /** One notification per thing: news about the same thing takes the place of the last. */
    val key: String get() = id ?: action?.let { "${it.category}:${it.id}" } ?: requestId?.let { "request:$it" } ?: "$event:${title.hashCode()}"

    companion object {
        /** From a push message's data, where everything is text. Null when it isn't news for the person. */
        fun of(data: Map<String, String>, sent: Instant): News? {
            fun field(name: String) = data[name]?.trim()?.ifEmpty { null }
            val title = field("title") ?: return null
            val event = field("event") ?: field("kind").orEmpty()
            val action = NoticeAction.of(field("category"), field("targetType"), field("targetId"), field("clientSlug"))
            return News(
                field("notificationId"), event, words(title), field("body"), field("path")?.takeIf { NotificationRoute.of(it) != null }, action,
                field("senderName"), field("senderAvatarUrl")?.takeIf { it.startsWith("https://") }, kind(event, action, field("level")), sent, field("requestId"),
            )
        }

        fun of(row: FoundryNotification) =
            News(row.id, row.event, row.words, row.body?.ifBlank { null }, row.actionUrl, row.action, null, null, kind(row.event, row.action, null), row.updatedAt)

        private fun kind(event: String, action: NoticeAction?, level: String?) = when {
            level == "time-sensitive" -> NewsKind.OUTAGE
            level == "passive" || event.endsWith("digest") -> NewsKind.DIGEST
            action?.category == NoticeCategory.MESSAGE || event == "team.message" -> NewsKind.MESSAGE
            // Asked for rather than pushed, it has no level, and only an outage reaches For you.
            level == null && event == "clients.monitor_alert" -> NewsKind.OUTAGE
            else -> NewsKind.FOR_YOU
        }

        /** Some titles start with a coloured circle, which is for Slack. */
        internal fun words(title: String): String {
            if (title.isEmpty()) return title
            val first = title.codePointAt(0)
            if (Character.getType(first) != Character.OTHER_SYMBOL.toInt()) return title
            return title.drop(Character.charCount(first)).trimStart('\uFE0F').trim()
        }
    }
}

/**
 * What has already been shown, so a push and the check for news never say the same thing twice. A row
 * that happens again is news again: only what was true when it was shown counts.
 */
data class ShownNews(private val times: Map<String, Long> = emptyMap()) {
    fun covers(news: News): Boolean = names(news).any { name -> times[name]?.let { news.at.toEpochMilli() <= it } == true }

    /** [now] covers the clock of a phone that runs behind Foundry's. */
    fun adding(news: News, now: Instant): ShownNews {
        val at = maxOf(news.at, now).toEpochMilli()
        val new = listOfNotNull(news.key, "about:${news.event}".takeIf { news.id == null })
        val kept = (times - new.toSet()).entries.sortedByDescending { it.value }.take(MAX - new.size).associate { it.key to it.value }
        return ShownNews(kept + new.associateWith { at })
    }

    /** A push with no bell row of its own may be one of several a row covers, so that row finds it by its event. */
    private fun names(news: News) = listOfNotNull(news.key, news.id?.let { "about:${news.event}" })

    override fun toString(): String = times.entries.joinToString("\n") { "${it.value} ${it.key}" }

    companion object {
        private const val MAX = 100

        fun parse(text: String?): ShownNews = ShownNews(
            text.orEmpty().lines().mapNotNull { line -> line.substringBefore(' ').toLongOrNull()?.let { line.substringAfter(' ') to it } }.toMap(),
        )
    }
}
