package uk.co.gitwork.foundry.notifications

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.datastore.preferences.core.stringPreferencesKey
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.toBitmap
import coil3.transform.CircleCropTransformation
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import uk.co.gitwork.foundry.R
import uk.co.gitwork.foundry.core.model.News
import uk.co.gitwork.foundry.core.model.NewsKind
import uk.co.gitwork.foundry.core.model.NoticeAction
import uk.co.gitwork.foundry.core.model.NoticeButton
import uk.co.gitwork.foundry.core.model.NoticeCategory
import uk.co.gitwork.foundry.core.model.ShownNews
import uk.co.gitwork.foundry.foundry
import uk.co.gitwork.foundry.shell.AppRequest
import java.time.Instant

/**
 * Foundry's notifications on this phone. A push and the check for news both come through [show], so
 * they look the same, carry the same buttons, and never say the same thing twice.
 */
object Notices {
    /** One notification's number. Its tag is the news's key, so the bell row and the notification go together. */
    const val ID = 1
    private const val SUMMARY = 2
    private val SHOWN = stringPreferencesKey("news.shown")
    private val lock = Mutex()

    private class Channel(val id: String, val name: String, val about: String, val importance: Int)

    private val NewsKind.channel get() = when (this) {
        NewsKind.FOR_YOU -> Channel("for-you", "For you", "Requests, mentions and work that\u2019s yours", NotificationManager.IMPORTANCE_DEFAULT)
        NewsKind.MESSAGE -> Channel("messages", "Messages", "Messages from your team", NotificationManager.IMPORTANCE_HIGH)
        NewsKind.OUTAGE -> Channel("outages", "Service outages", "When a client\u2019s service stops working", NotificationManager.IMPORTANCE_HIGH)
        NewsKind.DIGEST -> Channel("digests", "Quiet digests", "Round-ups to read when you like", NotificationManager.IMPORTANCE_LOW)
    }

    /** A client is only ever told about their own work, so that's the only channel they have. */
    fun start(context: Context, isClient: Boolean) {
        val kinds = if (isClient) listOf(NewsKind.FOR_YOU) else NewsKind.entries
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(kinds.map { kind ->
            val channel = kind.channel
            NotificationChannel(channel.id, channel.name, channel.importance)
                .apply { description = if (isClient) "Replies, and work that\u2019s ready for you" else channel.about }
        })
    }

    /** Shows it, unless it's been shown already or the person has notifications off. */
    suspend fun show(context: Context, news: News) = lock.withLock {
        val prefs = context.foundry.prefs
        val shown = ShownNews.parse(prefs.get(SHOWN))
        if (shown.covers(news)) return@withLock
        prefs.set(SHOWN, shown.adding(news, Instant.now()).toString())
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) post(context, news.key, build(context, news, photo(context, news.senderPhoto)))
    }

    /** Buttons go and it says what's happening, until Foundry has answered. */
    fun working(context: Context, key: String, says: String) {
        val shown = active(context).firstOrNull { it.tag == key && it.id == ID }?.notification ?: return
        post(context, key, NotificationCompat.Builder(context, shown)
            .clearActions().setSubText(says).setProgress(0, 0, true).setOnlyAlertOnce(true).setSilent(true).build())
    }

    /** What the server said, in its words. [typed] comes back with it, so a reply is never lost. */
    fun failed(context: Context, key: String, button: NoticeButton, why: String, typed: String?, about: String?, path: String?) {
        val text = if (typed.isNullOrBlank()) why else "$why\nYou wrote: $typed"
        post(context, key, NotificationCompat.Builder(context, NewsKind.FOR_YOU.channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(button.failed).setContentText(why).setSubText(about)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(context, key, path, null)).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }

    fun cancel(context: Context, key: String) {
        NotificationManagerCompat.from(context).cancel(key, ID)
        NewsKind.entries.forEach { summarise(context, it.channel.group, without = key) }
    }

    @SuppressLint("MissingPermission") // areNotificationsEnabled covers it.
    private fun post(context: Context, key: String, notification: Notification) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return
        manager.notify(key, ID, notification)
        notification.group?.let { summarise(context, it, with = key to notification) }
    }

    internal fun build(context: Context, news: News, photo: Bitmap?): Notification {
        val channel = news.kind.channel
        val builder = NotificationCompat.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(news.title).setContentText(news.body)
            .setWhen(news.at.toEpochMilli()).setShowWhen(true)
            .setContentIntent(open(context, news.key, news.path, news.requestId))
            .setAutoCancel(true)
            .setGroup(channel.group).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            // A locked screen that hides private content says only that Foundry has something.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        val sender = news.senderName
        when {
            sender != null && news.body != null && news.isSaid -> converse(context, builder, news, sender, photo)
            else -> builder.setStyle(NotificationCompat.BigTextStyle().bigText(news.body)).setLargeIcon(photo)
        }
        news.action?.let { action -> action.buttons.forEach { builder.addAction(NoticeActionReceiver.button(context, news, action, it)) } }
        return builder.build()
    }

    /** Somebody's own words, so it's drawn as something they said. A message is a conversation Android can keep at the top. */
    private fun converse(context: Context, builder: NotificationCompat.Builder, news: News, name: String, photo: Bitmap?) {
        val who = "from:${name.lowercase()}"
        val icon = photo?.let(IconCompat::createWithBitmap)
        val person = Person.Builder().setName(name).setKey(who).setIcon(icon).build()
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
            .addMessage(news.body, news.at.toEpochMilli(), person)
        if (news.kind == NewsKind.MESSAGE) {
            ShortcutManagerCompat.pushDynamicShortcut(context, ShortcutInfoCompat.Builder(context, who)
                .setShortLabel(name).setLongLived(true).setPerson(person).setLocusId(LocusIdCompat(who))
                .setIcon(icon ?: IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setIntent(AppRequest.messages(context)).setRank(9)
                .setExcludedFromSurfaces(ShortcutInfoCompat.SURFACE_LAUNCHER).build())
            builder.setShortcutId(who).setLocusId(LocusIdCompat(who)).setCategory(NotificationCompat.CATEGORY_MESSAGE)
        } else style.setConversationTitle(news.title).setGroupConversation(true)
        builder.setStyle(style)
    }

    /** Written by the sender, rather than about something they did. */
    private val News.isSaid get() = kind == NewsKind.MESSAGE || action?.category in setOf(
        NoticeCategory.TASK, NoticeCategory.REQUEST, NoticeCategory.REQUEST_REPLY, NoticeCategory.CLIENT_REQUEST, NoticeCategory.CLIENT_CARD,
    )

    private val Channel.group get() = "news:$id"

    private fun active(context: Context) = context.getSystemService(NotificationManager::class.java).activeNotifications.orEmpty()

    /** Two or more on one channel fold together. [with] is on its way and [without] is going: Android lists them late. */
    @SuppressLint("MissingPermission")
    private fun summarise(context: Context, group: String, with: Pair<String, Notification>? = null, without: String? = null) {
        val manager = NotificationManagerCompat.from(context)
        val others = active(context).filter { it.id == ID && it.notification.group == group && it.tag != without && it.tag != with?.first }
        val members = listOfNotNull(with?.second) + others.map { it.notification }
        if (members.isEmpty()) return manager.cancel(group, SUMMARY)
        // Taking the summary away takes what's under it too, so the last one keeps it: Android shows it on its own.
        if (members.size == 1 && manager.activeNotifications.none { it.tag == group && it.id == SUMMARY }) return
        val lines = NotificationCompat.InboxStyle()
        members.take(5).forEach { lines.addLine(it.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: it.extras.getCharSequence(Notification.EXTRA_TITLE)) }
        manager.notify(group, SUMMARY, NotificationCompat.Builder(context, members.first().channelId)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle("${members.size} new").setStyle(lines)
            .setGroup(group).setGroupSummary(true).setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setContentIntent(PendingIntent.getActivity(context, group.hashCode(), AppRequest.notifications(context), FLAGS)).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
    }

    private fun open(context: Context, key: String, path: String?, requestId: String?): PendingIntent = PendingIntent.getActivity(
        context, key.hashCode(), if (path == null && requestId != null) AppRequest.portalRequest(context, requestId) else AppRequest.open(context, path ?: "/app"), FLAGS,
    )

    /** Fetched as every picture is: the person's token goes only to Foundry's own address. */
    private suspend fun photo(context: Context, address: String?): Bitmap? {
        if (address == null) return null
        val request = ImageRequest.Builder(context).data(address).size(192).allowHardware(false).transformations(CircleCropTransformation()).build()
        return withTimeoutOrNull(5_000) { (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap() }
    }

    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
}
