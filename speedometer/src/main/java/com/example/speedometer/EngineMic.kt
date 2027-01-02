package com.example.speedometer

import android.Manifest.permission.RECORD_AUDIO
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.AudioFormat.CHANNEL_IN_MONO
import android.media.AudioFormat.ENCODING_PCM_16BIT
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder.AudioSource
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Hands the microphone's sound, thinned to [SOUND_RATE], to [onSound] on a thread of its own.
 * Samples live only in memory for as long as they are being analysed; nothing is stored or sent.
 */
class EngineMic(private val context: Context, private val onSound: (FloatArray, Int) -> Unit) {
    @Volatile private var thread: Thread? = null

    val allowed get() = context.checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED

    /** Returns false if the microphone is not available. */
    @SuppressLint("MissingPermission") // allowed is checked
    fun start(): Boolean {
        if (thread != null) return true
        if (!allowed) return false
        val size = maxOf(AudioRecord.getMinBufferSize(MIC_RATE, CHANNEL_IN_MONO, ENCODING_PCM_16BIT), 2 * MIC_RATE / 2)
        val record = try {
            AudioRecord(source(), MIC_RATE, CHANNEL_IN_MONO, ENCODING_PCM_16BIT, size)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Microphone not available", e)
            return false
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return false
        }
        thread = Thread({ run(record) }, "engine-mic").also { it.start() }
        return true
    }

    fun stop() {
        thread = null // the loop notices, and alone touches the recorder
    }

    private fun run(record: AudioRecord) {
        val decimator = Decimator()
        val raw = ShortArray(MIC_RATE / 20)
        val sound = FloatArray(raw.size / DECIMATION + 1)
        try {
            record.startRecording()
            while (thread === Thread.currentThread()) {
                val n = record.read(raw, 0, raw.size)
                if (n < 0) break
                onSound(sound, decimator.run(raw, n, sound))
            }
            record.stop()
        } catch (e: IllegalStateException) { // taken by a call or another app
            Log.w(TAG, "Microphone lost", e)
        } finally {
            record.release()
        }
    }

    /** Ordinary sources are tuned for speech and would suppress an engine as noise. */
    private fun source(): Int {
        val raw = context.getSystemService(AudioManager::class.java)
            .getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        return if (raw) AudioSource.UNPROCESSED else AudioSource.VOICE_RECOGNITION
    }

    private companion object {
        const val TAG = "EngineMic"
    }
}

/** Reads the engine speed from its sound while a screen shows it. [onRpm] gets null when it cannot tell. */
class Tachometer(context: Context, private val onRpm: (Float?) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val spectrum = EngineSpectrum()
    private val bins = FloatArray(EngineSpectrum.BINS)
    private val sound = FloatArray(EngineSpectrum.SIZE)
    private var filled = 0
    @Volatile private var tracker: RpmTracker? = null
    private val mic = EngineMic(context, ::hear)

    /** Returns false if the microphone is not available. */
    fun start(profile: EngineProfile): Boolean {
        tracker = RpmTracker(profile)
        return mic.start()
    }

    fun stop() {
        mic.stop()
        tracker = null
        main.removeCallbacksAndMessages(null)
    }

    /** Each block overlaps the last by three quarters, for about eight readings a second. */
    private fun hear(new: FloatArray, count: Int) {
        for (i in 0 until count) {
            sound[filled++] = new[i]
            if (filled < sound.size) continue
            val tracker = tracker ?: return
            val rpm = tracker.add(spectrum.analyse(sound, 0, bins))
            System.arraycopy(sound, HOP, sound, 0, sound.size - HOP)
            filled = sound.size - HOP
            main.post { if (this.tracker === tracker) onRpm(rpm) }
        }
    }

    private companion object {
        const val HOP = EngineSpectrum.SIZE / 4
    }
}
