package com.stonx.wasl

import com.stonx.wasl.net.Invite
import com.stonx.wasl.net.Pieces
import com.stonx.wasl.net.cleanName
import com.stonx.wasl.update.isNewer
import com.stonx.wasl.update.releaseOf
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class NetTest {
    private val invite = Invite("ab".repeat(32), "0123456789abcdef", "مصطفى")

    @Test fun inviteSurvivesTheTrip() {
        val link = invite.link()
        assertEquals(invite, Invite.parse(link))
        assertEquals(invite, Invite.parse("كلمني على وصل:\n$link\nمستنيك"))
        val placed = invite.copy(relay = "https://euc1-1.relay.n0.iroh.link./")
        assertEquals(placed, Invite.parse(placed.link()))
        assertEquals(invite, Invite.parse("wasl://add/" + link.substringAfter('#')))
    }

    @Test fun otherLinksAreNotInvites() {
        for (bad in listOf("", "https://example.com/#aaaa.bb", "wasl://add/short.x", Invite.PAGE)) assertNull(bad, Invite.parse(bad))
    }

    @Test fun namesAreOneCleanLine() {
        assertEquals("علي", cleanName(" \u202eعلي\n"))
        assertEquals("صاحبك", cleanName("\u200b \n"))
    }

    @Test fun packetsOfEverySizeComeOutWhole() {
        val out = Pieces(); val back = Pieces()
        for (size in 2..1500) {
            val packet = Random.nextBytes(size)
            val pieces = out.split(packet, 1100)
            assertTrue(pieces.all { it.size <= 1100 })
            val joined = pieces.shuffled().mapNotNull(back::join)
            assertEquals(1, joined.size)
            assertArrayEquals(packet, joined[0])
        }
    }

    @Test fun aLostHalfSpoilsOnlyItself() {
        val out = Pieces(); val back = Pieces()
        back.join(out.split(ByteArray(1400) { 1 }, 1100)[0]) // its second half is lost
        repeat(255) { out.split(ByteArray(1400), 1100) }
        val next = ByteArray(1400) { 2 }
        assertArrayEquals(next, out.split(next, 1100).mapNotNull(back::join).single())
    }

    @Test fun updatesPickTheRightFile() {
        assertTrue(isNewer("1.10", "1.9")); assertFalse(isNewer("1.0", "1.0")); assertFalse(isNewer("x", "1.0"))
        val json = JSONObject("""{"tag_name":"v1.1","body":"","assets":[
            {"name":"wasl-old-phones.apk","browser_download_url":"b","size":2,"digest":"sha256:bb"},
            {"name":"wasl.apk","browser_download_url":"a","size":1,"digest":"sha256:aa"}]}""")
        assertEquals("a", releaseOf(json, "arm64-v8a")!!.url)
        assertEquals("b", releaseOf(json, "armeabi-v7a")!!.url)
    }
}
