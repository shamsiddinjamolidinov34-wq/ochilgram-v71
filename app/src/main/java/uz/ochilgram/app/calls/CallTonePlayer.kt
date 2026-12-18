package uz.ochilgram.app.calls

import android.content.Context
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Build

class CallTonePlayer(private val context: Context) {
    enum class EndTone { NORMAL, BUSY, ERROR }

    private val handler = Handler(Looper.getMainLooper())
    private var toneGen: ToneGenerator? = null
    private var ringtone: Ringtone? = null
    private var isRingbackActive = false
    private var isIncomingActive = false

    private val ringbackRunnable = object : Runnable {
        override fun run() {
            if (!isRingbackActive) return
            runCatching {
                ensureToneGen()?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1000)
            }
            handler.postDelayed(this, 3200L)
        }
    }

    private fun ensureToneGen(): ToneGenerator? {
        toneGen?.let { return it }
        return runCatching {
            ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75).also { toneGen = it }
        }.getOrNull()
    }

    fun startDialingCue() {
        handler.post {
            if (isRingbackActive || isIncomingActive) return@post
            runCatching {
                ensureToneGen()?.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
            }
        }
    }

    fun startRingback() {
        handler.post {
            if (isRingbackActive) return@post
            stopIncoming()
            isRingbackActive = true
            handler.removeCallbacks(ringbackRunnable)
            handler.post(ringbackRunnable)
        }
    }

    fun playConnectingCue() {
        handler.post {
            stopRingback()
            stopIncoming()
            runCatching {
                ensureToneGen()?.startTone(ToneGenerator.TONE_PROP_ACK, 200)
            }
        }
    }

    fun startIncomingRing() {
        handler.post {
            if (isIncomingActive) return@post
            stopRingback()
            isIncomingActive = true
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ringtone = RingtoneManager.getRingtone(context, uri)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ringtone?.isLooping = true
                }
                ringtone?.play()
            }
            runCatching {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 600), 0))
                } else {
                    @Suppress("DEPRECATION")
                    v?.vibrate(longArrayOf(0, 600, 600), 0)
                }
            }
        }
    }

    private fun stopRingback() {
        isRingbackActive = false
        handler.removeCallbacks(ringbackRunnable)
        runCatching { toneGen?.stopTone() }
    }

    private fun stopIncoming() {
        isIncomingActive = false
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching {
            @Suppress("DEPRECATION")
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            v?.cancel()
        }
    }

    fun stop() {
        handler.post {
            stopRingback()
            stopIncoming()
        }
    }

    fun playEnded(kind: EndTone) {
        handler.post {
            stopRingback()
            stopIncoming()
            val tone = when (kind) {
                EndTone.BUSY -> ToneGenerator.TONE_SUP_BUSY
                EndTone.ERROR -> ToneGenerator.TONE_PROP_NACK
                EndTone.NORMAL -> ToneGenerator.TONE_SUP_CONGESTION
            }
            runCatching {
                ensureToneGen()?.startTone(tone, 500)
            }
        }
    }
}
