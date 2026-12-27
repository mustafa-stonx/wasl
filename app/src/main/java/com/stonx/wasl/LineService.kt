package com.stonx.wasl

import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.stonx.wasl.call.Call
import com.stonx.wasl.call.End
import com.stonx.wasl.call.Phase
import com.stonx.wasl.call.Ringer
import com.stonx.wasl.call.Sound
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Keeps the line open so friends can ring, and gives a call its sound, wake lock and notification. */
class LineService : Service() {
    private lateinit var ringer: Ringer
    private lateinit var awake: PowerManager.WakeLock
    private lateinit var wifi: WifiManager.WifiLock
    private var watching: Job? = null
    private var settling: Job? = null
    private var before: Call? = null

    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = changed()
        override fun onLost(network: Network) = changed()
        override fun onLinkPropertiesChanged(network: Network, link: LinkProperties) = changed()

        /** Android reports one change in several steps. */
        private fun changed() {
            val app = application as App
            app.scope.launch { settling?.cancel(); settling = app.scope.launch { delay(400); app.line.networkChanged() } }
        }
    }

    override fun onCreate() {
        super.onCreate()
        front(Notices.READY, Notices.ready(this), FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        ringer = Ringer(this)
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wasl:call")
        @Suppress("DEPRECATION")
        val wifiMode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(wifiMode, "wasl:call")
        line.open()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network)
        watching = (application as App).scope.launch { line.calls.call.collect { follow(it) } }
        Alarm.set(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == HANG_UP) line.calls.hangUp()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        watching?.cancel()
        getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network)
        follow(null)
        super.onDestroy()
    }

    private fun follow(call: Call?) {
        val was = before
        before = call
        val active = call != null && call.phase != Phase.ENDED
        if (active && !awake.isHeld) { awake.acquire(3 * 60 * 60 * 1000L); wifi.acquire() }
        if (!active && awake.isHeld) { awake.release(); wifi.release() }

        if (call?.ringingHere == true) ringer.ring() else ringer.stopRinging()
        ringer.waitingTone(active && call?.incoming == false && call.phase == Phase.RINGING)
        if (active && !call!!.ringingHere) Sound.start(this, loud = call.video) else Sound.stop()

        if (active) {
            // Delay and camera changes come often; the notification only follows what it shows.
            if (was?.phase != call!!.phase || was.camOn != call.camOn || was.friendId != call.friendId) {
                front(Notices.CALL, Notices.call(this, call), callTypes(call))
            }
        } else if (was != null && was.phase != Phase.ENDED) {
            front(Notices.READY, Notices.ready(this), FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            if (was.ringingHere && call?.end != End.DECLINED) Notices.missed(this, was)
        }
    }

    private fun callTypes(call: Call): Int {
        var types = FOREGROUND_SERVICE_TYPE_PHONE_CALL
        if (Build.VERSION.SDK_INT >= 30 && !call.ringingHere) {
            if (granted(android.Manifest.permission.RECORD_AUDIO)) types = types or FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (call.camOn && granted(android.Manifest.permission.CAMERA)) types = types or FOREGROUND_SERVICE_TYPE_CAMERA
        }
        return types
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun front(id: Int, note: Notification, types: Int) {
        // "Special use" exists from Android 14; older versions take no type for it.
        val known = if (Build.VERSION.SDK_INT < 34 && types == FOREGROUND_SERVICE_TYPE_SPECIAL_USE) 0 else types
        try {
            ServiceCompat.startForeground(this, id, note, known)
        } catch (e: Exception) {
            // Android refuses the microphone type while the app is hidden; the call still needs its notification.
            Log.w("wasl", "foreground types $types refused", e)
            if (id == Notices.CALL) runCatching { ServiceCompat.startForeground(this, id, note, FOREGROUND_SERVICE_TYPE_PHONE_CALL) }
        }
    }

    companion object {
        const val HANG_UP = "hang-up"

        fun start(ctx: Context) {
            if (ctx.line.store.name.value.isEmpty()) return // not set up yet
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, LineService::class.java)) }
                .onFailure { Log.w("wasl", "service not allowed now", it) }
        }
    }
}

/** After a restart, after an update, and every few minutes: be reachable. */
class Alarm : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        LineService.start(ctx)
        set(ctx)
        val pending = goAsync()
        (ctx.applicationContext as App).scope.launch {
            try { withTimeoutOrNull(8_000) { ctx.line.checkUp() } } finally { pending.finish() }
        }
    }

    companion object {
        private const val EVERY_MS = 10 * 60 * 1000L

        fun set(ctx: Context) = ctx.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + EVERY_MS,
            PendingIntent.getBroadcast(ctx, 3, Intent(ctx, Alarm::class.java), PendingIntent.FLAG_IMMUTABLE),
        )
    }
}
