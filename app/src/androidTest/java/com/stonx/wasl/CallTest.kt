package com.stonx.wasl

import com.stonx.wasl.call.End
import com.stonx.wasl.call.Phase
import com.stonx.wasl.data.LastCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

/** Two whole phone lines on one device. */
class CallTest : TestPhones() {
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
        note("voice packets in 4 s: $voiceA and $voiceB, direct=${a.calls.call.value?.direct}")
        assertTrue("voice $voiceA $voiceB", voiceA > 100 && voiceB > 100)

        a.calls.setCamera(true)
        until("camera announced") { b.calls.call.value?.friendCamOn == true }
        delay(5_000)
        val picture = received(b, "video")
        note("video packets in 5 s: $picture")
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
