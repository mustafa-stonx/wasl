package com.stonx.wasl.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where the call is heard: headset if there is one, otherwise the ear or the loudspeaker. */
object Sound {
    private val _loud = MutableStateFlow(false)
    val loud: StateFlow<Boolean> = _loud

    private var audio: AudioManager? = null
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .build()

    private val plugged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            if (added.any { it.isSink && it.type in HEADSETS }) _loud.value = false
            route()
        }
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = route()
    }

    fun start(ctx: Context, loud: Boolean) {
        if (audio != null) return
        val manager = ctx.applicationContext.getSystemService(AudioManager::class.java)
        audio = manager
        manager.requestAudioFocus(focus)
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        _loud.value = loud
        manager.registerAudioDeviceCallback(plugged, null) // also reports what is connected already
        route()
    }

    fun setLoud(on: Boolean) { _loud.value = on; route() }

    @Suppress("DEPRECATION")
    private fun route() {
        val audio = audio ?: return
        if (Build.VERSION.SDK_INT >= 31) {
            val devices = audio.availableCommunicationDevices
            val order = if (_loud.value) listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) else HEADSETS + AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            order.firstNotNullOfOrNull { type -> devices.find { it.type == type } }?.let(audio::setCommunicationDevice)
        } else {
            val bluetooth = !_loud.value && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            audio.isSpeakerphoneOn = _loud.value
            if (bluetooth) audio.startBluetoothSco() else audio.stopBluetoothSco()
            audio.isBluetoothScoOn = bluetooth
        }
    }

    @Suppress("DEPRECATION")
    fun stop() {
        val audio = audio ?: return
        this.audio = null
        audio.unregisterAudioDeviceCallback(plugged)
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
        else { audio.isSpeakerphoneOn = false; audio.stopBluetoothSco(); audio.isBluetoothScoOn = false }
        audio.mode = AudioManager.MODE_NORMAL
        audio.abandonAudioFocusRequest(focus)
    }

    private val HEADSETS = listOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 26 /* TYPE_BLE_HEADSET */, AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, 22 /* TYPE_USB_HEADSET */,
    )
}
