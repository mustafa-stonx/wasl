package com.stonx.wasl.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/** The phone's own ringtone for incoming calls, and the waiting tone for outgoing ones. */
class Ringer(private val ctx: Context) {
    private var ringtone: Ringtone? = null
    private var ringing = false
    private var tone: ToneGenerator? = null
    @Suppress("DEPRECATION") private val vibrator = ctx.getSystemService(Vibrator::class.java)

    fun ring() {
        if (ringing) return
        ringing = true
        val usage = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
        ringtone = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))?.apply {
            audioAttributes = usage
            if (Build.VERSION.SDK_INT >= 28) isLooping = true
            play()
        }
        if (ctx.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_SILENT) {
            @Suppress("DEPRECATION") vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 900, 1100), 0), usage)
        }
    }

    fun stopRinging() {
        if (!ringing) return
        ringing = false
        ringtone?.stop()
        ringtone = null
        vibrator?.cancel()
    }

    fun waitingTone(on: Boolean) {
        if (on && tone == null) {
            tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70) }.getOrNull()?.apply { startTone(ToneGenerator.TONE_SUP_RINGTONE) }
        } else if (!on) { tone?.release(); tone = null }
    }
}
