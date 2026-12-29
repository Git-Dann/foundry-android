package uk.co.gitwork.foundry.core.model

/**
 * Everything one client needs you for, the most pressing first. A hundred separate items say
 * nothing; who needs you, and for what first, does.
 */
data class NeedsYouGroup(
    /** The client, or null for what isn't about one. */
    val clientName: String?,
    val items: List<NeedsYouItem>,
) {
    val key: String get() = key(clientName)
    val first: NeedsYouItem get() = items.first()

    companion object {
        fun key(clientName: String?): String = clientName?.trim()?.lowercase().orEmpty()
    }
}

/**
 * What's open, a group for each client. Something broken now comes before a date that slipped months
 * ago, though Foundry calls both critical; after that, whoever has the most waiting.
 */
val NeedsYou.groups: List<NeedsYouGroup> get() = open.groupBy { NeedsYouGroup.key(it.clientName) }.values
    .map { items -> items.sortedBy(NeedsYouItem::rank).let { NeedsYouGroup(it.first().clientName?.takeIf(String::isNotBlank), it) } }
    .sortedWith(compareBy({ it.first.rank }, { -it.items.size }))

private val NeedsYouItem.rank: Int get() = when {
    source == "monitors" && severity == NeedsYouItem.Severity.CRITICAL -> 0
    source in setOf("care", "requests", "slack") -> if (severity == NeedsYouItem.Severity.INFO) 3 else 1
    severity == NeedsYouItem.Severity.CRITICAL -> 2
    severity == NeedsYouItem.Severity.WARN -> 3
    else -> 4
}
