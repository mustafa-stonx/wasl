package com.stonx.wasl.ui

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/** What still stops a call from ringing on this phone. One step at a time. */
private enum class Step(val title: String, val text: String, val button: String) {
    NOTIFY("الإشعارات مقفولة", "من غيرها مش هتشوف إن حد بيكلمك.", "افتح الإشعارات"),
    BATTERY("خلّي المكالمات توصلك دايمًا", "الموبايل بيقفل التطبيقات عشان يوفر بطارية. اسمح لوصل يفضل شغال.", "اسمح"),
    SCREEN("المكالمة تظهر والشاشة مقفولة", "فعّل العرض على الشاشة الكاملة.", "فعّل"),
    AUTOSTART("خطوة أخيرة لموبايلك", "من إعدادات التطبيق فعّل \"التشغيل التلقائي\" والنشاط في الخلفية، عشان المكالمات توصل بعد ما تقفل التطبيق.", "افتح الإعدادات"),
}

private val STRICT = setOf("oppo", "realme", "oneplus", "xiaomi", "redmi", "poco", "vivo", "huawei", "honor", "infinix", "tecno", "itel")

private fun Context.missing(): Step? {
    val notices = getSystemService(NotificationManager::class.java)
    return when {
        !notices.areNotificationsEnabled() -> Step.NOTIFY
        !getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) -> Step.BATTERY
        Build.VERSION.SDK_INT >= 34 && !notices.canUseFullScreenIntent() -> Step.SCREEN
        Build.MANUFACTURER.lowercase() in STRICT && !seen().getBoolean("autostart", false) -> Step.AUTOSTART
        else -> null
    }
}

/** Android cannot tell whether autostart is on, so the last step only counts as opened. */
private fun Context.seen() = getSharedPreferences("setup", Context.MODE_PRIVATE)

@SuppressLint("BatteryLife", "InlinedApi")
private fun Context.solve(step: Step) {
    val me = Uri.parse("package:$packageName")
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)
    val screen = when (step) {
        Step.NOTIFY -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        Step.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me)
        Step.SCREEN -> Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, me)
        Step.AUTOSTART -> { seen().edit().putBoolean("autostart", true).apply(); details }
    }
    runCatching { startActivity(screen) }.onFailure { startActivity(details) }
}

@Composable
fun SetupCard() {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(ctx.missing()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { step = ctx.missing() }
    val now = step ?: return
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(8.dp)) {
            Text(now.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(now.text, style = MaterialTheme.typography.bodyMedium)
            Button({ ctx.solve(now) }) { Text(now.button) }
        }
    }
}
