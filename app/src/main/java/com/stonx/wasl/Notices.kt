package com.stonx.wasl

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.stonx.wasl.call.Call
import com.stonx.wasl.call.Phase
import com.stonx.wasl.ui.CallActivity
import com.stonx.wasl.ui.MainActivity

/** Every notification of the app. */
object Notices {
    const val READY = 1
    const val CALL = 2
    private const val MISSED = 3
    private const val CH_READY = "ready"
    private const val CH_CALL = "call"
    private const val CH_TALK = "talk"
    private const val CH_MISSED = "missed"

    private fun Context.manager() = getSystemService(NotificationManager::class.java)

    fun channels(ctx: Context) = ctx.manager().createNotificationChannels(listOf(
        NotificationChannel(CH_READY, "جاهز للمكالمات", NotificationManager.IMPORTANCE_MIN),
        // The ringer plays the ringtone itself, so it can stop the moment the call is answered.
        NotificationChannel(CH_CALL, "مكالمة واردة", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) },
        NotificationChannel(CH_TALK, "مكالمة شغالة", NotificationManager.IMPORTANCE_LOW),
        NotificationChannel(CH_MISSED, "مكالمات فائتة", NotificationManager.IMPORTANCE_DEFAULT),
    ))

    private fun base(ctx: Context, channel: String) = NotificationCompat.Builder(ctx, channel).setSmallIcon(R.drawable.ic_note)

    private fun main(ctx: Context) = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun screen(ctx: Context, action: String) = PendingIntent.getActivity(
        ctx, 1, CallActivity.intent(ctx).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun ready(ctx: Context): Notification = base(ctx, CH_READY).setContentTitle("وصل جاهز").setContentText("صحابك يقدروا يكلموك")
        .setContentIntent(main(ctx)).setOngoing(true).setShowWhen(false).build()

    fun call(ctx: Context, call: Call): Notification {
        val friend = Person.Builder().setName(call.name).setImportant(true).build()
        val hangUp = PendingIntent.getService(ctx, 2, Intent(ctx, LineService::class.java).setAction(LineService.HANG_UP), PendingIntent.FLAG_IMMUTABLE)
        val kind = if (call.video) "مكالمة فيديو" else "مكالمة صوت"
        val builder = base(ctx, if (call.ringingHere) CH_CALL else CH_TALK).setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true).setContentIntent(screen(ctx, CallActivity.SHOW)).setContentTitle(call.name).setContentText(kind)
        if (call.ringingHere) {
            builder.setPriority(NotificationCompat.PRIORITY_MAX).setFullScreenIntent(screen(ctx, CallActivity.SHOW), true)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(friend, hangUp, screen(ctx, CallActivity.ACCEPT)))
        } else {
            builder.setStyle(NotificationCompat.CallStyle.forOngoingCall(friend, hangUp))
            if (call.phase == Phase.TALKING) builder.setWhen(call.talkingSince).setUsesChronometer(true)
        }
        return builder.build()
    }

    fun missed(ctx: Context, call: Call) = ctx.manager().notify(call.friendId, MISSED,
        base(ctx, CH_MISSED).setContentTitle("مكالمة فائتة من ${call.name}").setContentIntent(main(ctx)).setAutoCancel(true).build())

    fun clearMissed(ctx: Context) = ctx.manager().activeNotifications.filter { it.id == MISSED }.forEach { ctx.manager().cancel(it.tag, it.id) }
}
