package uz.ochilgram.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import uz.ochilgram.app.R
import uz.ochilgram.app.settings.SoundLevel
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

enum class ActionSoundKind {
    TYPING,
    RECORDING_VOICE
}

class SoundFeedbackManager(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.Default)
    private var actionLoopPlayer: MediaPlayer? = null
    private var currentActionKind: ActionSoundKind? = null

    fun playSend(level: SoundLevel) {
        if (level == SoundLevel.OFF) return
        playRawOnce(R.raw.sfx_send, level.gain)
    }

    fun playReceive(level: SoundLevel) {
        if (level == SoundLevel.OFF) return
        playRawOnce(R.raw.sfx_receive, level.gain)
    }

    @Synchronized
    fun startActionLoop(kind: ActionSoundKind, level: SoundLevel) {
        if (level == SoundLevel.OFF) {
            stopActionLoop()
            return
        }
        val vol = (level.gain * 0.85f).coerceIn(0.05f, 1.0f)
        if (currentActionKind == kind && actionLoopPlayer != null) {
            runCatching {
                actionLoopPlayer?.setVolume(vol, vol)
                if (actionLoopPlayer?.isPlaying != true) {
                    actionLoopPlayer?.start()
                }
            }
            return
        }
        stopActionLoop()
        val resId = when (kind) {
            ActionSoundKind.TYPING -> R.raw.sfx_typing
            ActionSoundKind.RECORDING_VOICE -> R.raw.sfx_recording_voice
        }
        runCatching {
            val afd = context.resources.openRawResourceFd(resId) ?: return
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                isLooping = true
                setVolume(vol, vol)
                prepare()
                start()
            }
            actionLoopPlayer = mp
            currentActionKind = kind
        }
    }

    @Synchronized
    fun stopActionLoop() {
        currentActionKind = null
        val mp = actionLoopPlayer ?: return
        actionLoopPlayer = null
        runCatching {
            if (mp.isPlaying) mp.stop()
        }
        runCatching { mp.release() }
    }

    private fun playRawOnce(resId: Int, gain: Float) {
        scope.launch(Dispatchers.Main) {
            runCatching {
                val afd = context.resources.openRawResourceFd(resId) ?: return@launch
                val vol = gain.coerceIn(0.05f, 1.0f)
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    setVolume(vol, vol)
                    setOnCompletionListener { it.release() }
                    setOnErrorListener { player, _, _ ->
                        runCatching { player.release() }
                        true
                    }
                    prepare()
                    start()
                }
                if (mp.duration <= 0) {
                    // Fallback safety
                }
            }
        }
    }

    fun playRecordStart(level: SoundLevel) {
        vibrateShort()
        if (level != SoundLevel.OFF) {
            playClickTone(startFreq = 680.0, endFreq = 1050.0, durationMs = 65, gain = level.gain * 0.25f)
        }
    }

    fun playRecordStop(level: SoundLevel) {
        vibrateShort()
        if (level != SoundLevel.OFF) {
            playClickTone(startFreq = 980.0, endFreq = 620.0, durationMs = 65, gain = level.gain * 0.25f)
        }
    }

    fun playDone(level: SoundLevel) {
        if (level == SoundLevel.OFF) return
        playClickTone(startFreq = 660.0, endFreq = 880.0, durationMs = 85, gain = level.gain * 0.16f)
        vibrateShort()
    }

    fun vibrateShort() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(35)
        }
    }

    private fun playClickTone(startFreq: Double, endFreq: Double, durationMs: Int, gain: Float) {
        scope.launch {
            runCatching {
                val sampleRate = 44100
                val count = (sampleRate * durationMs) / 1000
                val buffer = ShortArray(count)
                var phase = 0.0
                for (i in 0 until count) {
                    val t = i.toDouble() / count
                    val freq = startFreq + (endFreq - startFreq) * t
                    val fadeIn = (t / 0.15).coerceAtMost(1.0)
                    val envelope = fadeIn * exp(-5.0 * t)
                    phase += 2.0 * PI * freq / sampleRate
                    val sample = (sin(phase) * envelope * gain * Short.MAX_VALUE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    buffer[i] = sample.toShort()
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(buffer.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(buffer, 0, buffer.size)
                track.play()
                Thread.sleep(durationMs.toLong() + 40)
                track.release()
            }
        }
    }
}
