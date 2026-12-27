package com.stonx.wasl

import android.Manifest
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.stonx.wasl.call.End
import com.stonx.wasl.call.Phase
import com.stonx.wasl.data.LastCall
import com.stonx.wasl.data.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** Two whole phone lines on one device, over the real internet and the real relays. */
class CallTest {
    @get:Rule val allow: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun phone(name: String) = Line(ctx, Store(ctx, "test-" + UUID.randomUUID()).apply { rename(name) }, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))

    private suspend fun until(what: String, seconds: Int = 30, check: () -> Boolean) {
        val from = System.currentTimeMillis()
        try { withTimeout(seconds * 1000L) { while (!check()) delay(50) } } catch (e: Exception) { throw AssertionError("never happened: $what") }
        Log.i("wasl-test", "$what after ${System.currentTimeMillis() - from} ms")
    }

    private suspend fun received(line: Line, kind: String): Long {
        val answer = CompletableDeferred<Long>()
        line.calls.media!!.stats { report ->
            answer.complete(report.statsMap.values.filter { it.type == "inbound-rtp" && it.members["kind"] == kind }
                .sumOf { (it.members["packetsReceived"] as? Number)?.toLong() ?: 0L })
        }
        return withTimeout(5_000) { answer.await() }
    }

    private fun test(work: suspend (Line, Line) -> Unit) = runBlocking {
        withContext(Dispatchers.Main) {
            val a = phone("علي"); val b = phone("منى")
            try { a.open(); b.open(); work(a, b) } finally { a.close(); b.close() }
        }
    }

    private suspend fun befriend(a: Line, b: Line) {
        until("both online") { a.refresh(); b.refresh(); a.online.value && b.online.value }
        assertTrue(b.addFriend(a.invite().link()))
        until("friends on both sides") { a.store.friends.value.singleOrNull()?.name == "منى" && b.store.friends.value.singleOrNull()?.waiting == false }
    }

    @Test fun talkAndSeeAndHangUp() = test { a, b ->
        befriend(a, b)
        a.calls.start(a.store.friends.value.single(), video = false)
        until("rings") { b.calls.call.value?.ringingHere == true && a.calls.call.value?.phase == Phase.RINGING }
        b.calls.accept()
        until("talking") { a.calls.call.value?.phase == Phase.TALKING && b.calls.call.value?.phase == Phase.TALKING }
        delay(4_000)
        val voiceA = received(a, "audio"); val voiceB = received(b, "audio")
        Log.i("wasl-test", "voice packets in 4 s: $voiceA and $voiceB, direct=${a.calls.call.value?.direct}")
        assertTrue("voice $voiceA $voiceB", voiceA > 100 && voiceB > 100)

        a.calls.setCamera(true)
        until("camera announced") { b.calls.call.value?.friendCamOn == true }
        delay(5_000)
        val picture = received(b, "video")
        Log.i("wasl-test", "video packets in 5 s: $picture")
        assertTrue("video $picture", picture > 50)

        a.calls.hangUp()
        until("ends on the other side", 5) { b.calls.call.value?.end == End.HUNG_UP }
        until("screens clear", 6) { a.calls.call.value == null && b.calls.call.value == null }
        assertEquals(LastCall.IN, b.store.friends.value.single().lastCall)

        // A second call must work on the same line.
        b.calls.start(b.store.friends.value.single(), video = false)
        until("rings again") { a.calls.call.value?.ringingHere == true }
        a.calls.hangUp()
        until("declined", 5) { b.calls.call.value?.end == End.DECLINED }
    }

    @Test fun bothCallAtOnce() = test { a, b ->
        befriend(a, b)
        a.calls.start(a.store.friends.value.single(), false)
        b.calls.start(b.store.friends.value.single(), false)
        until("one call for both", 40) { a.calls.call.value?.phase == Phase.TALKING && b.calls.call.value?.phase == Phase.TALKING }
        b.calls.hangUp()
        until("over") { a.calls.call.value == null && b.calls.call.value == null }
    }

    @Test fun strangersAndRemovedFriendsCannotRing() = test { a, b ->
        befriend(a, b)
        val oldLink = a.invite().link()
        a.store.remove(a.store.friends.value.single().id)
        b.calls.start(b.store.friends.value.single(), false)
        until("refused") { b.calls.call.value?.end == End.NOT_FRIENDS }
        assertNull(a.calls.call.value)
        b.addFriend(oldLink)
        delay(5_000)
        assertTrue(a.store.friends.value.isEmpty())
    }

    @Test fun missedCall() = test { a, b ->
        befriend(a, b)
        a.calls.start(a.store.friends.value.single(), false)
        until("rings") { b.calls.call.value?.ringingHere == true }
        a.calls.hangUp()
        until("missed", 5) { b.store.friends.value.single().lastCall == LastCall.MISSED }
    }
}
