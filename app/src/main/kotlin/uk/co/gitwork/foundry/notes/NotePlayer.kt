package uk.co.gitwork.foundry.notes

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.runtime.DisposableEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.wav.WavExtractor
import kotlinx.coroutines.delay
import uk.co.gitwork.foundry.foundry
import java.io.File

/** The sound of a note: the minute-long files on this phone, or Foundry's copy of it. */
sealed interface NoteSound {
    data class Here(val parts: List<Pair<File, Long>>) : NoteSound
    data class Foundry(val address: String) : NoteSound
}

/** Google's player, holding one note. Nothing is fetched until Play is tapped. */
@Stable
class NotePlayer(private val context: Context, private val sound: NoteSound, lengthMs: Long) {
    var isPlaying by mutableStateOf(false)
        private set
    /** Asked to play, and waiting for the sound. */
    var isLoading by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0)
        private set
    var durationMs by mutableLongStateOf(lengthMs)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var problem by mutableStateOf<String?>(null)

    private var player: ExoPlayer? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            isPlaying = player.isPlaying
            isLoading = player.playWhenReady && player.playbackState == Player.STATE_BUFFERING
            if (player.duration != C.TIME_UNSET) durationMs = player.duration
            follow()
        }

        override fun onPlayerError(error: PlaybackException) {
            problem = if (sound is NoteSound.Foundry) "The recording couldn\u2019t be played. Check your connection and try again." else "The recording couldn\u2019t be played."
        }
    }

    fun toggle() {
        val it = open()
        if (it.isPlaying) return it.pause()
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
        if (it.playbackState == Player.STATE_ENDED) it.seekTo(0)
        it.play()
    }

    fun seek(ms: Long) {
        positionMs = ms.coerceIn(0, durationMs)
        open().seekTo(positionMs)
    }

    fun playFrom(ms: Long) {
        seek(ms)
        val it = open()
        if (it.playbackState == Player.STATE_IDLE) it.prepare()
        it.play()
    }

    fun changeSpeed(to: Float) { speed = to; open().setPlaybackSpeed(to) }
    fun pause() { player?.pause() }
    fun follow() { player?.let { if (it.playbackState != Player.STATE_IDLE) positionMs = it.currentPosition.coerceIn(0, durationMs) } }
    fun close() { player?.release(); player = null }

    @OptIn(UnstableApi::class)
    private fun open(): ExoPlayer = player ?: ExoPlayer.Builder(context)
        // It makes way for calls, and stops when the headphones come out.
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build().also { made ->
            made.addListener(listener)
            made.setMediaSource(source())
            player = made
        }

    @OptIn(UnstableApi::class)
    private fun source(): MediaSource {
        val wav = ExtractorsFactory { arrayOf(WavExtractor()) }
        fun of(address: Uri, from: DataSource.Factory) = ProgressiveMediaSource.Factory(from, wav).createMediaSource(MediaItem.fromUri(address))
        return when (sound) {
            is NoteSound.Foundry -> of(Uri.parse(sound.address), OkHttpDataSource.Factory(context.foundry.signedInHttp))
            is NoteSound.Here -> {
                val files = DefaultDataSource.Factory(context)
                ConcatenatingMediaSource2.Builder().apply { sound.parts.forEach { (file, ms) -> add(of(Uri.fromFile(file), files), ms) } }.build()
            }
        }
    }
}

/** Stops when the page goes, or the app does. */
@Composable
fun rememberNotePlayer(sound: NoteSound, lengthMs: Long): NotePlayer {
    val context = LocalContext.current
    val player = remember(sound) { NotePlayer(context, sound, lengthMs) }
    DisposableEffect(player) { onDispose { player.close() } }
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    LaunchedEffect(player.isPlaying) { while (player.isPlaying) { player.follow(); delay(100) } }
    return player
}
