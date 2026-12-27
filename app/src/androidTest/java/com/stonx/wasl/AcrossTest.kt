package com.stonx.wasl

import androidx.test.platform.app.InstrumentationRegistry
import com.stonx.wasl.call.End
import com.stonx.wasl.call.Phase
import com.stonx.wasl.net.Invite
import com.stonx.wasl.net.hex
import com.stonx.wasl.net.hexBytes
import computer.iroh.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.security.MessageDigest

/** Two emulators on two machines behind two networks call each other. Started by try/calls.sh with a role. */
class AcrossTest : TestPhones() {
    private val args = InstrumentationRegistry.getArguments()

    @Test fun talkAcrossTheInternet() = runBlocking {
        val role = args.getString("role")
        assumeTrue(role != null)
        val secret = MessageDigest.getInstance("SHA-256").digest(args.getString("seed")!!.toByteArray()).hex()
        val token = secret.take(16)
        withContext(Dispatchers.Main) {
            val me = if (role == "answer") phone("منى", secret, token) else phone("علي")
            me.open()
            if (role == "call") {
                val id = SecretKey.fromBytes(secret.hexBytes()).public().toString()
                val link = Invite(id, token, "منى").link()
                until("the other machine is up", 400) {
                    if (me.store.friends.value.none { !it.waiting } && System.currentTimeMillis() / 50 % 700 == 0L) me.addFriend(link)
                    if (me.store.friends.value.isEmpty()) me.addFriend(link)
                    me.store.friends.value.any { !it.waiting }
                }
                me.calls.start(me.store.friends.value.single(), false)
            } else {
                until("rings", 400) { me.calls.call.value?.ringingHere == true }
                me.calls.accept()
            }
            until("talking", 60) { me.calls.call.value?.phase == Phase.TALKING }
            me.calls.setCamera(true)
            repeat(5) { delay(3_000); note("$role: ${me.calls.call.value?.let { "direct=${it.direct} delay=${it.delayMs} shaky=${it.shaky}" }}") }
            val voice = received(me, "audio"); val picture = received(me, "video")
            note("$role: voice $voice and video $picture packets in 15 s")
            assertTrue("voice $voice", voice > 500)
            assertTrue("video $picture", picture > 100)
            if (role == "call") { delay(3_000); me.calls.hangUp() }
            until("over", 30) { me.calls.call.value?.phase.let { it == null || it == Phase.ENDED } }
            if (role == "answer") assertTrue(me.calls.call.value?.end.let { it == null || it == End.HUNG_UP })
            delay(3_000)
            me.close()
        }
    }
}
