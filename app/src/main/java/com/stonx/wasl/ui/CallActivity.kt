package com.stonx.wasl.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.stonx.wasl.call.Call
import com.stonx.wasl.call.Calls
import com.stonx.wasl.call.End
import com.stonx.wasl.call.Media
import com.stonx.wasl.call.Phase
import com.stonx.wasl.call.Sound
import com.stonx.wasl.line
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

class CallActivity : ComponentActivity() {
    /** Turned on by the notification's answer button; the screen then asks for the microphone if needed. */
    private var pickUp by mutableStateOf(false)
    private lateinit var earLock: PowerManager.WakeLock

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        earLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "wasl:ear")
        pickUp = savedInstanceState == null && intent.action == ACCEPT
        lifecycleScope.launch { line.calls.call.collect { if (it == null) finishAndRemoveTask() } }
        setContent {
            WaslTheme {
                val call by line.calls.call.collectAsStateWithLifecycle()
                val loud by Sound.loud.collectAsStateWithLifecycle()
                call?.let {
                    LaunchedEffect(it.phase, it.camOn, it.friendCamOn, loud) { nearEar(it.phase != Phase.ENDED && !it.ringingHere && !it.camOn && !it.friendCamOn && !loud) }
                    CallScreen(it, line.calls, loud, pickUp) { pickUp = false }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACCEPT) pickUp = true
    }

    private fun nearEar(on: Boolean) { if (on && !earLock.isHeld) earLock.acquire(3 * 60 * 60 * 1000L) else if (!on && earLock.isHeld) earLock.release() }

    override fun onDestroy() { nearEar(false); super.onDestroy() }

    companion object {
        const val SHOW = "show"
        const val ACCEPT = "accept"
        fun intent(ctx: Context): Intent = Intent(ctx, CallActivity::class.java).setAction(SHOW).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@Composable
private fun CallScreen(call: Call, calls: Calls, loud: Boolean, pickUp: Boolean, pickedUp: () -> Unit) {
    val ctx = LocalContext.current
    fun answer() {
        if (!ctx.allowed(Manifest.permission.RECORD_AUDIO)) return
        if (call.video && ctx.allowed(Manifest.permission.CAMERA)) calls.setCamera(true)
        calls.accept()
    }
    val askToAnswer = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answer() }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) calls.setCamera(true) }
    fun answerOrAsk() {
        val missing = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { call.video }).filterNot(ctx::allowed)
        if (missing.isEmpty()) answer() else askToAnswer.launch(missing.toTypedArray())
    }
    LaunchedEffect(pickUp) { if (pickUp) { pickedUp(); if (call.ringingHere) answerOrAsk() } }

    val media = calls.media
    val seeing = call.friendCamOn && call.phase == Phase.TALKING && media != null
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(NightHigh, Night)))) {
        if (seeing) Picture(media!!.remote, Modifier.fillMaxSize(), mirror = false, onTop = false)
        // The picture may be bright; the words and buttons on it stay readable.
        if (seeing) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xB3000000), 0.25f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color(0xCC000000))))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(if (seeing) 0.dp else 56.dp))
            if (!seeing) { Face(call.friendId, call.name, 120.dp); Spacer(Modifier.height(20.dp)) }
            Text(call.name, style = if (seeing) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text(statusOf(call), style = MaterialTheme.typography.titleMedium, color = Color(0xFFC4DBD0))
            if (call.phase == Phase.TALKING && call.direct != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    (if (call.direct) "مباشر بين الموبايلين" else "مشفّر عبر وسيط") + " · ${call.delayMs}ms",
                    Modifier.background(Color(0x33FFFFFF), CircleShape).padding(12.dp, 5.dp), color = Color.White, style = MaterialTheme.typography.labelMedium,
                )
            }
            Spacer(Modifier.weight(1f))
            if (call.camOn && media != null && call.phase != Phase.ENDED) {
                Picture(media.local, Modifier.align(Alignment.End).size(108.dp, 160.dp).clip(RoundedCornerShape(16.dp)), mirror = call.frontCamera, onTop = true)
                Spacer(Modifier.height(20.dp))
            }
            when {
                call.phase == Phase.ENDED -> Unit
                call.ringingHere -> Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), Arrangement.SpaceEvenly) {
                    Round(Icons.Rounded.Call, "رد", Bright, 76.dp) { answerOrAsk() }
                    Round(Icons.Rounded.CallEnd, "ارفض", Red, 76.dp) { calls.hangUp() }
                }
                else -> Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(24.dp), Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                        Toggle(if (call.micOn) Icons.Rounded.Mic else Icons.Rounded.MicOff, "كتم", !call.micOn) { calls.setMicrophone(!call.micOn) }
                        Toggle(Icons.AutoMirrored.Rounded.VolumeUp, "السماعة", loud) { Sound.setLoud(!loud) }
                        Toggle(if (call.camOn) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff, "الكاميرا", call.camOn) {
                            if (call.camOn) calls.setCamera(false)
                            else if (ctx.allowed(Manifest.permission.CAMERA)) calls.setCamera(true) else askCamera.launch(Manifest.permission.CAMERA)
                        }
                        if (call.camOn) Toggle(Icons.Rounded.Cameraswitch, "اقلب", false) { calls.switchCamera() }
                    }
                    Round(Icons.Rounded.CallEnd, "اقفل", Red, 72.dp) { calls.hangUp() }
                }
            }
        }
    }
}

@Composable
private fun statusOf(call: Call): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(call.phase) { while (call.phase == Phase.TALKING) { now = System.currentTimeMillis(); delay(500) } }
    return when (call.phase) {
        Phase.DIALING -> "بيوصل لموبايله…"
        Phase.RINGING -> if (!call.incoming) "بيرن…" else if (call.video) "بيكلمك فيديو" else "بيكلمك"
        Phase.CONNECTING -> "بيوصّل الصوت…"
        Phase.TALKING -> if (call.shaky) "الخط ضعيف، بيرجّعه…" else ((now - call.talkingSince).coerceAtLeast(0) / 1000).let { "%d:%02d".format(it / 60, it % 60) }
        Phase.ENDED -> when (call.end) {
            End.NO_ANSWER -> if (call.incoming) "مكالمة فائتة" else "ما ردش"
            End.BUSY -> "معاه مكالمة تانية"
            End.DECLINED -> if (call.incoming) "رفضت المكالمة" else "مش فاضي دلوقتي"
            End.UNREACHABLE -> "موبايله مش متصل بالنت أو التطبيق مقفول عنده"
            End.NOT_FRIENDS -> "محتاج دعوة جديدة منه"
            End.LOST -> "الاتصال انقطع"
            End.FAILED -> "المكالمة ما اشتغلتش، جرّب تاني"
            End.HUNG_UP, null -> "المكالمة خلصت"
        }
    }
}

@Composable
private fun Picture(screen: Media.Screen, where: Modifier, mirror: Boolean, onTop: Boolean) = key(screen) {
    AndroidView(
        { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(Media.egl.eglBaseContext, null)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setZOrderMediaOverlay(onTop)
                screen.target = this
            }
        },
        where, onRelease = { if (screen.target === it) screen.target = null; it.release() }, update = { it.setMirror(mirror) },
    )
}

@Composable
private fun Round(icon: ImageVector, label: String, color: Color, size: Dp, tap: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Surface(tap, Modifier.size(size), shape = CircleShape, color = color, contentColor = Color.White) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(size / 2.2f)) }
    }
    Text(label, Modifier.padding(top = 8.dp), color = Color.White)
}

@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, tap: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Surface(tap, Modifier.size(60.dp), shape = CircleShape, color = if (on) Color.White else Color(0x33FFFFFF), contentColor = if (on) Night else Color.White) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(26.dp)) }
    }
    Text(label, Modifier.padding(top = 6.dp), color = Color.White, style = MaterialTheme.typography.labelMedium)
}
