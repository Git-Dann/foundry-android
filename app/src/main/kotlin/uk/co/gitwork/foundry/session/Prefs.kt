package uk.co.gitwork.foundry.session

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("prefs")

/** Small choices kept on this phone. Nothing secret, and nothing a person wrote. */
class Prefs(private val context: Context) {
    val useWallpaper: Flow<Boolean> = flow(WALLPAPER, false)

    fun <T> flow(key: Preferences.Key<T>, default: T): Flow<T> = context.store.data.map { it[key] ?: default }
    suspend fun <T> get(key: Preferences.Key<T>): T? = context.store.data.first()[key]
    suspend fun <T> set(key: Preferences.Key<T>, value: T?) {
        context.store.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    /** Signing out: what belonged to the person goes, how the phone looks stays. */
    suspend fun forgetPerson() {
        context.store.edit { prefs -> prefs.asMap().keys.filter { it.name !in phone }.forEach { prefs.remove(it) } }
    }

    companion object {
        val WALLPAPER = booleanPreferencesKey("wallpaper")
        val WELCOMED = booleanPreferencesKey("welcomed")
        /** A client is shown round their own app, not the team's. */
        val CLIENT_WELCOMED = booleanPreferencesKey("welcomed.client")
        val RECENT_SEARCHES = stringPreferencesKey("search.recents")
        /** My work as columns rather than lists. */
        val WORK_AS_BOARD = booleanPreferencesKey("work.board")
        /** The app lock and how soon it locks. It uses the phone's own screen lock, so it stays with the phone. */
        val LOCK = booleanPreferencesKey("lock")
        val LOCK_AFTER = stringPreferencesKey("lock.after")
        private val phone = setOf(WALLPAPER.name, WELCOMED.name, CLIENT_WELCOMED.name, WORK_AS_BOARD.name, LOCK.name, LOCK_AFTER.name, "widgets.previewed")
    }
}
