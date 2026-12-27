package com.stonx.wasl.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun Welcome(done: (String) -> Unit) = Surface(Modifier.fillMaxSize()) {
    var name by rememberSaveable { mutableStateOf("") }
    // Asked together with the name; the app goes on with whatever the answer is.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { done(name) }
    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(28.dp), Arrangement.Center) {
        Spacer(Modifier.height(48.dp))
        Text("وصل", style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("مكالمات صوت وفيديو من موبايلك لموبايل صاحبك مباشرة. من غير حساب، ولا رقم، ولا سيرفر بيسجل حاجة.", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(36.dp))
        OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("اسمك اللي هيظهر لصحابك") }, singleLine = true)
        Spacer(Modifier.height(20.dp))
        Button(
            {
                val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
                ask.launch(wanted.toTypedArray())
            },
            Modifier.fillMaxWidth().height(56.dp), enabled = name.isNotBlank(),
        ) { Text("يلا نبدأ", style = MaterialTheme.typography.titleMedium) }
    }
}
