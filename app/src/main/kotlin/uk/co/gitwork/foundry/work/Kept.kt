package uk.co.gitwork.foundry.work

import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.encodeToString
import uk.co.gitwork.foundry.core.api.FoundryJson

/**
 * Keeps what a form holds, or was opened on, through a turn of the phone, a change of theme and the
 * app being closed in the background. What can't be read back starts fresh.
 */
internal inline fun <reified T> kept(): Saver<T, String> = Saver(
    save = { FoundryJson.encodeToString(it) },
    restore = { runCatching { FoundryJson.decodeFromString<T>(it) }.getOrNull() },
)
