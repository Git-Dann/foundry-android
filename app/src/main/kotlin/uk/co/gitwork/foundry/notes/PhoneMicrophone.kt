package uk.co.gitwork.foundry.notes

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import uk.co.gitwork.foundry.core.recorder.Microphone
import uk.co.gitwork.foundry.core.recorder.RecordingFormat

/** The phone's own microphone. Opened only once the person has allowed it and tapped Record. */
@SuppressLint("MissingPermission") // RecordStarter asks before anything gets here.
class PhoneMicrophone(context: Context, format: RecordingFormat = RecordingFormat()) : Microphone {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val record: AudioRecord

    @Volatile override var isSilenced = false
        private set

    init {
        val smallest = AudioRecord.getMinBufferSize(format.sampleRateHz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(smallest > 0) { "This phone can\u2019t record in the way Foundry needs." }
        // Room for a second, so a busy moment doesn't lose any.
        record = AudioRecord(MediaRecorder.AudioSource.MIC, format.sampleRateHz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest * 2, format.bytesPerSecond))
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            error("The microphone couldn\u2019t be opened. Another app may be using it.")
        }
    }

    private val others = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) {
            isSilenced = configs.any { it.clientAudioSessionId == record.audioSessionId && it.isClientSilenced }
        }
    }.also { audio.registerAudioRecordingCallback(it, Handler(Looper.getMainLooper())) }

    override fun start() {
        record.startRecording()
        check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "The microphone couldn\u2019t be started. Another app may be using it." }
    }

    override fun stop() = record.stop()

    override fun read(buffer: ByteArray): Int = record.read(buffer, 0, buffer.size)

    override fun close() {
        audio.unregisterAudioRecordingCallback(others)
        record.release()
    }
}
