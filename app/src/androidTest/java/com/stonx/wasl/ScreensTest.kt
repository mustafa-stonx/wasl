package com.stonx.wasl

import android.content.Intent
import android.graphics.Bitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.stonx.wasl.call.Phase
import com.stonx.wasl.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import java.io.File

/** The real app with its service, rung by a second line. Keeps a picture of every screen. */
class ScreensTest : TestPhones() {
    private suspend fun picture(name: String) {
        delay(1_800)
        withContext(Dispatchers.IO) {
            val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(ctx.getExternalFilesDir(null), "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun everyScreen() = runBlocking {
        withContext(Dispatchers.Main) {
            val app = ctx.line
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (app.store.name.value.isEmpty()) picture("1-welcome")
            app.store.rename("مصطفى")
            until("app online") { app.online.value }
            picture("2-nobody")
            val friend = phone("أحمد سامي")
            friend.open()
            until("friend online") { friend.refresh(); friend.online.value }
            friend.addFriend(app.invite().link())
            until("friends", 40) { app.store.friends.value.isNotEmpty() && friend.store.friends.value.single().let { !it.waiting } }
            picture("3-home")

            friend.calls.start(friend.store.friends.value.single(), video = true)
            until("rings") { app.calls.call.value?.ringingHere == true }
            delay(3_000)
            picture("4-incoming")
            app.calls.accept()
            until("talking") { app.calls.call.value?.phase == Phase.TALKING }
            app.calls.setCamera(true)
            delay(2_000)
            picture("5-video")
            friend.calls.setCamera(false); app.calls.setCamera(false)
            picture("6-voice")
            friend.calls.hangUp()
            picture("7-ended")

            delay(2_000)
            friend.calls.start(friend.store.friends.value.single(), video = false)
            until("rings again") { app.calls.call.value?.ringingHere == true }
            delay(1_000); friend.calls.hangUp()
            delay(3_500)
            picture("8-missed")
            friend.close()
        }
    }
}
