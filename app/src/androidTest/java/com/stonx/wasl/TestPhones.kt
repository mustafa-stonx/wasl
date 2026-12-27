package com.stonx.wasl

import android.Manifest
import android.content.Context
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.stonx.wasl.data.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import java.util.UUID

/** Phone lines for the tests. They use the real internet and the real relays. */
abstract class TestPhones {
    @get:Rule val allow: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS,
    )

    protected val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext

    /** With [secret] and [token] the invite of this phone is known in advance. */
    protected fun phone(name: String, secret: String? = null, token: String? = null): Line {
        val file = "test-" + UUID.randomUUID()
        if (secret != null) ctx.getSharedPreferences(file, Context.MODE_PRIVATE).edit().putString("secret", secret).putString("token", token).commit()
        return Line(ctx, Store(ctx, file).apply { rename(name) }, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }

    protected fun note(text: String) { Log.i("wasl-test", text) }

    protected suspend fun until(what: String, seconds: Int = 30, check: () -> Boolean) {
        val from = System.currentTimeMillis()
        try { withTimeout(seconds * 1000L) { while (!check()) delay(50) } } catch (e: TimeoutCancellationException) { throw AssertionError("never happened: $what") }
        note("$what after ${System.currentTimeMillis() - from} ms")
    }

    protected suspend fun received(line: Line, kind: String): Long {
        val answer = CompletableDeferred<Long>()
        line.calls.media!!.stats { report ->
            answer.complete(report.statsMap.values.filter { it.type == "inbound-rtp" && it.members["kind"] == kind }
                .sumOf { (it.members["packetsReceived"] as? Number)?.toLong() ?: 0L })
        }
        return withTimeout(5_000) { answer.await() }
    }
}
