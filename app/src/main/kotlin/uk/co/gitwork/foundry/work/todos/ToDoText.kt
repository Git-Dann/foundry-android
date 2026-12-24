package uk.co.gitwork.foundry.work.todos

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import uk.co.gitwork.foundry.mywork.CalendarDay
import uk.co.gitwork.foundry.mywork.MyWorkDraft
import uk.co.gitwork.foundry.mywork.MyWorkList
import uk.co.gitwork.foundry.mywork.MyWorkPlace
import uk.co.gitwork.foundry.mywork.MyWorkRepeat
import uk.co.gitwork.foundry.mywork.QuickAdd

/** "3pm", or "15:00" on a phone set to the 24-hour clock. */
@Composable
internal fun timeLabel(time: String): String = CalendarDay.timeLabel(time, DateFormat.is24HourFormat(LocalContext.current))

/** Friday · 3pm · Every week · Hiring */
@Composable
internal fun whenAndWhere(day: String?, time: String?, repeats: MyWorkRepeat?, list: String?): String =
    listOfNotNull(day?.let { CalendarDay.label(it) }, time?.let { timeLabel(it) }, repeats?.label, list).joinToString(" \u00B7 ")

/**
 * What one typed line would add in a place. The place fills in what the line didn't say: a list's
 * go in that list, Today's are for today. Read on the phone by rules; no AI sees it.
 */
internal fun draft(text: String, place: MyWorkPlace?, lists: List<MyWorkList>, day: String? = null): MyWorkDraft {
    val today = CalendarDay.today()
    val typed = QuickAdd.parse(text.trim(), today, lists)
    return MyWorkDraft(
        typed.title,
        listId = typed.listId ?: (place as? MyWorkPlace.InList)?.id,
        dueDate = typed.dueDate ?: day ?: when (place) {
            MyWorkPlace.Today -> today
            MyWorkPlace.Upcoming -> CalendarDay.adding(1, today)
            else -> null
        },
        dueTime = typed.dueTime,
    )
}
