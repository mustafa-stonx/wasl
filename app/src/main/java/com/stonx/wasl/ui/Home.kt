package com.stonx.wasl.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.stonx.wasl.Line
import com.stonx.wasl.data.Friend
import com.stonx.wasl.data.LastCall
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Open { RENAME, QR, PASTE }

@Composable
fun Home(line: Line) {
    val ctx = LocalContext.current
    val friends by line.store.friends.collectAsStateWithLifecycle()
    val present by line.present.collectAsStateWithLifecycle()
    val online by line.online.collectAsStateWithLifecycle()
    val name by line.store.name.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf<Open?>(null) }
    var removing by remember { mutableStateOf<Friend?>(null) }
    val call = rememberCaller(line)

    Scaffold(
        bottomBar = {
            Column(Modifier.navigationBarsPadding().padding(20.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ ctx.shareInvite(line.invite().link()) }, Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(18.dp)) {
                        Text("ابعت دعوة لصاحبك", style = MaterialTheme.typography.titleMedium)
                    }
                    FilledTonalIconButton({ open = Open.QR }, Modifier.size(56.dp), shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Rounded.QrCode2, "كود الدعوة", Modifier.size(28.dp))
                    }
                }
                TextButton({ open = Open.PASTE }) { Text("معايا رابط من صاحبي") }
            }
        },
    ) { room ->
        LazyColumn(Modifier.fillMaxSize().padding(room), contentPadding = PaddingValues(20.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open = Open.RENAME }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("أهلًا يا $name", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(9.dp).background(if (online) Bright else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
                            Text(if (online) "جاهز، صحابك يقدروا يكلموك" else "بيدوّر على النت…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Icon(Icons.Rounded.Edit, "غيّر اسمك", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { SetupCard() }
            if (friends.isEmpty()) item { Nobody() }
            items(friends.sortedByDescending { it.lastCallAt }, key = { it.id }) { friend ->
                FriendRow(friend, friend.id in present, { removing = friend }) { video -> call(friend, video) }
            }
        }
    }

    when (open) {
        Open.RENAME -> TextDialog("اسمك", name, "احفظ", { open = null }) { line.store.rename(it); true }
        Open.PASTE -> TextDialog("الصق رابط الدعوة", ctx.copiedInvite(), "ضيفه", { open = null }) {
            line.addFriend(it).also { ok -> if (!ok) Toast.makeText(ctx, "ده مش رابط دعوة من وصل", Toast.LENGTH_LONG).show() }
        }
        Open.QR -> QrDialog(line.invite().link()) { open = null }
        null -> Unit
    }
    removing?.let { friend ->
        AlertDialog(
            { removing = null },
            title = { Text("تشيل ${friend.name}؟") },
            text = { Text("مش هيقدر يكلمك تاني. وأي رابط دعوة بعته قبل كده هيقف، والجديد هيشتغل عادي.") },
            confirmButton = { TextButton({ line.store.remove(friend.id); removing = null }) { Text("شيله", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ removing = null }) { Text("سيبه") } },
        )
    }
}

/** Starts a call after asking for what it needs. A video call without a camera is still a call. */
@Composable
private fun rememberCaller(line: Line): (Friend, Boolean) -> Unit {
    val ctx = LocalContext.current
    var wanted by remember { mutableStateOf<Pair<Friend, Boolean>?>(null) }
    fun go(friend: Friend, video: Boolean) {
        if (!ctx.allowed(Manifest.permission.RECORD_AUDIO)) Toast.makeText(ctx, "اسمح بالميكروفون عشان صاحبك يسمعك", Toast.LENGTH_LONG).show()
        else line.calls.start(friend, video && ctx.allowed(Manifest.permission.CAMERA))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { wanted?.let { (f, v) -> go(f, v) } }
    return { friend, video ->
        val missing = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video }).filterNot(ctx::allowed)
        if (missing.isEmpty()) go(friend, video) else { wanted = friend to video; ask.launch(missing.toTypedArray()) }
    }
}

fun Context.allowed(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

@Composable
private fun FriendRow(friend: Friend, here: Boolean, remove: () -> Unit, call: (Boolean) -> Unit) =
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.clickable(onClickLabel = "شيل ${friend.name}", onClick = remove).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box {
                Face(friend.id, friend.name, 50.dp)
                if (here) Box(Modifier.align(Alignment.BottomStart).size(15.dp).background(Bright, CircleShape).border(2.dp, MaterialTheme.colorScheme.surfaceVariant, CircleShape))
            }
            Column(Modifier.weight(1f)) {
                Text(friend.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    friend.status(here), style = MaterialTheme.typography.bodySmall,
                    color = if (friend.lastCall == LastCall.MISSED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconButton({ call(true) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Videocam, "مكالمة فيديو مع ${friend.name}") }
            FilledIconButton({ call(false) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Call, "كلّم ${friend.name}") }
        }
    }

private fun Friend.status(here: Boolean): String {
    val at = ago(lastCallAt)
    return when {
        waiting -> "مستني موبايله يرد"
        lastCall == LastCall.MISSED -> "مكالمة فائتة، $at"
        here -> "موجود دلوقتي"
        lastCall == LastCall.OUT -> "كلمته $at"
        lastCall == LastCall.IN -> "كلمك $at"
        else -> "مش متصل دلوقتي"
    }
}

private fun ago(time: Long): String {
    val minutes = (System.currentTimeMillis() - time) / 60_000
    return when {
        minutes < 1 -> "دلوقتي"
        minutes < 60 -> "من $minutes دقيقة"
        minutes < 20 * 60 -> SimpleDateFormat("'الساعة' h:mm a", Locale("ar", "EG")).format(Date(time))
        else -> SimpleDateFormat("d MMMM", Locale("ar", "EG")).format(Date(time))
    }
}

@Composable
private fun Nobody() = Column(Modifier.fillMaxWidth().padding(top = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    Text("لسه مفيش حد هنا", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    Text(
        "ابعت الدعوة لصاحبك. هينزل التطبيق من الرابط، يفتحه، وتبقوا مع بعض على طول.",
        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TextDialog(title: String, start: String, button: String, close: () -> Unit, use: (String) -> Boolean) {
    var text by remember { mutableStateOf(start) }
    AlertDialog(
        close, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, maxLines = 4) },
        confirmButton = { TextButton({ if (use(text)) close() }, enabled = text.isNotBlank()) { Text(button) } },
        dismissButton = { TextButton(close) { Text("إلغاء") } },
    )
}

@Composable
private fun QrDialog(link: String, close: () -> Unit) {
    val image = remember(link) { qr(link) }
    AlertDialog(
        close, title = { Text("خلّي صاحبك يصوّر الكود") },
        text = {
            Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                Image(image, "كود الدعوة", Modifier.size(240.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(10.dp), filterQuality = FilterQuality.None)
                Text("بكاميرا الموبايل العادية، والصفحة هتكمّل معاه.", textAlign = TextAlign.Center)
            }
        },
        confirmButton = { TextButton(close) { Text("تمام") } },
    )
}

private fun qr(text: String): ImageBitmap {
    val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val pixels = IntArray(code.width * code.height) { if (code[it % code.width, it / code.width]) 0xFF000000.toInt() else -1 }
    return android.graphics.Bitmap.createBitmap(pixels, code.width, code.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun Context.shareInvite(link: String) = startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "كلمني على وصل، مكالمات مباشرة بين موبايلاتنا:\n$link"), "ابعت الدعوة")
)

private fun Context.copiedInvite(): String = runCatching {
    getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()?.takeIf { com.stonx.wasl.net.Invite.parse(it) != null }
}.getOrNull().orEmpty()
