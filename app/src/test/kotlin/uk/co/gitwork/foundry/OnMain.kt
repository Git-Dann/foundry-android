package uk.co.gitwork.foundry

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf

/** Waits for [work] without holding up the main thread, which signing in needs for itself: `runBlocking` would wait for ever. */
fun <T> onMain(work: suspend () -> T): T {
    val job = CoroutineScope(Dispatchers.Main).async { work() }
    val main = shadowOf(Looper.getMainLooper())
    val end = System.nanoTime() + 20_000_000_000
    while (!job.isCompleted) {
        check(System.nanoTime() < end) { "It never finished" }
        main.idle()
        Thread.sleep(2)
    }
    return runBlocking { job.await() }
}
