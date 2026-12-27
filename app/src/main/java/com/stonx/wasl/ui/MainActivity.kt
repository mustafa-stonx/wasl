package com.stonx.wasl.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.stonx.wasl.LineService
import com.stonx.wasl.Notices
import com.stonx.wasl.call.Phase
import com.stonx.wasl.line
import com.stonx.wasl.update.UpdateCheck
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) takeInvite(intent)
        setContent {
            WaslTheme {
                val name by line.store.name.collectAsStateWithLifecycle()
                if (name.isEmpty()) Welcome { line.store.rename(it) }
                else {
                    LaunchedEffect(Unit) { LineService.start(this@MainActivity) }
                    Home(line)
                    UpdateCheck()
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                Notices.clearMissed(this@MainActivity)
                launch { while (true) { line.greetAll(); delay(30_000) } }
                launch { while (true) { delay(2_000); line.refresh() } }
                // Whoever starts the call, its screen opens over this one.
                line.calls.call.map { it != null && it.phase != Phase.ENDED }.distinctUntilChanged()
                    .collect { if (it) startActivity(CallActivity.intent(this@MainActivity)) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeInvite(intent) }

    private fun takeInvite(intent: Intent) {
        val link = intent.dataString ?: return
        val message = if (line.addFriend(link)) "اتضاف. أول ما موبايله يرد هتلاقيه جاهز" else "الرابط ده مش دعوة سليمة"
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
