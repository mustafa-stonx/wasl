package com.stonx.wasl.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.stonx.wasl.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

private const val LATEST = "https://api.github.com/repos/mustafa-stonx/wasl/releases/latest"

/** One published version, with the file that fits this phone. */
data class Release(val version: String, val notes: String, val url: String, val size: Long, val sha256: String)

fun releaseOf(json: JSONObject, abi: String): Release? = runCatching {
    val wanted = if (abi == "arm64-v8a") "wasl.apk" else "wasl-old-phones.apk"
    val files = json.getJSONArray("assets")
    val file = (0 until files.length()).map { files.getJSONObject(it) }.first { it.getString("name") == wanted }
    Release(
        json.getString("tag_name").removePrefix("v"), json.optString("body"), file.getString("browser_download_url"),
        file.getLong("size"), file.getString("digest").removePrefix("sha256:"),
    )
}.getOrNull()

/** 1.10 is newer than 1.9. */
fun isNewer(version: String, than: String): Boolean {
    val a = version.split('.').map { it.toIntOrNull() ?: return false }
    val b = than.split('.').map { it.toIntOrNull() ?: return false }
    return (0 until maxOf(a.size, b.size)).map { a.getOrElse(it) { 0 } - b.getOrElse(it) { 0 } }.firstOrNull { it != 0 }?.let { it > 0 } ?: false
}

private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }

private fun latest(): Release? = runCatching {
    releaseOf(JSONObject(open(LATEST).inputStream.bufferedReader().use { it.readText() }), Build.SUPPORTED_ABIS[0])
}.getOrNull()

private fun download(release: Release, to: File, progress: (Float) -> Unit) {
    val sum = MessageDigest.getInstance("SHA-256")
    open(release.url).inputStream.use { from ->
        to.outputStream().use { out ->
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n); sum.update(buffer, 0, n); done += n
                progress(done.toFloat() / release.size)
            }
        }
    }
    if (sum.digest().joinToString("") { "%02x".format(it) } != release.sha256) { to.delete(); throw IOException("the update did not arrive whole") }
}

private fun install(ctx: Context, apk: File) {
    val installer = ctx.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
    }
    val id = installer.createSession(params)
    installer.openSession(id).use { session ->
        session.openWrite("wasl.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        session.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallResult::class.java), flags).intentSender)
    }
}

class InstallResult : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Toast.makeText(ctx, "التحديث ما اتثبتش، جرّب تاني", Toast.LENGTH_LONG).show()
        }
    }
}

private enum class Stage { OFFER, ALLOW, LOADING, INSTALLING, FAILED }

/** Offers a newer version when the app opens. Nothing downloads before the user agrees. */
@Composable
fun UpdateCheck() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var stage by remember { mutableStateOf<Stage?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var checked by remember { mutableStateOf(false) }

    fun load() {
        val wanted = release ?: return
        if (!ctx.packageManager.canRequestPackageInstalls()) { stage = Stage.ALLOW; return }
        stage = Stage.LOADING
        progress = 0f
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val apk = File(ctx.cacheDir, "update.apk")
                    download(wanted, apk) { progress = it }
                    stage = Stage.INSTALLING
                    install(ctx.applicationContext, apk)
                }.isSuccess
            }
            if (!ok) stage = Stage.FAILED
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (stage == Stage.ALLOW && ctx.packageManager.canRequestPackageInstalls()) load()
        if (!checked) {
            checked = true
            scope.launch {
                val found = withContext(Dispatchers.IO) { latest() } ?: return@launch
                if (isNewer(found.version, BuildConfig.VERSION_NAME)) { release = found; stage = Stage.OFFER }
            }
        }
    }

    val found = release ?: return
    val now = stage ?: return
    AlertDialog(
        onDismissRequest = { if (now != Stage.LOADING) stage = null },
        title = { Text(if (now == Stage.FAILED) "التحديث ما كملش" else "وصل ${found.version}") },
        text = {
            Column {
                when (now) {
                    Stage.OFFER -> Text(found.notes.ifBlank { "فيه نسخة أحدث." })
                    Stage.ALLOW -> Text("اسمح لوصل يثبّت تحديثاته وارجع، والتحديث هيكمل لوحده.")
                    Stage.LOADING -> LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(top = 12.dp))
                    Stage.INSTALLING -> Text("لو أندرويد سألك اضغط \"تحديث\". التطبيق هيقفل، افتحه تاني.")
                    Stage.FAILED -> Text("اتأكد من النت وجرّب تاني.")
                }
            }
        },
        confirmButton = {
            when (now) {
                Stage.OFFER, Stage.FAILED -> TextButton(::load) { Text(if (now == Stage.OFFER) "حدّث" else "جرّب تاني") }
                Stage.ALLOW -> TextButton({ ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))) }) { Text("افتح الإعداد") }
                else -> Unit
            }
        },
        dismissButton = { if (now == Stage.OFFER || now == Stage.FAILED || now == Stage.ALLOW) TextButton({ stage = null }) { Text("بعدين") } },
    )
}
