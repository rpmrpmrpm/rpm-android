package com.rpm.player.phone.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.rpm.player.core.push.PushNote
import com.rpm.player.phone.MainActivity
import com.rpm.player.phone.R
import com.rpm.player.phone.profile.noticeText
import com.rpm.player.phone.settings.AppLanguages
import com.rpm.player.phone.upload.AppWords
import com.rpm.player.core.R as CoreR

/** The Feed's notifications in the phone's own list: their channel, how one looks, and what a tap on one carries. */
object PushNotifications {
    private const val CHANNEL = "feed"
    private const val ID = 7304
    private const val GROUP_ID = 7305
    private const val EXTRA_NOTE = "rpm.push"
    private const val EXTRA_NAME = "rpm.push.name"

    private fun manager(context: Context) = context.getSystemService(NotificationManager::class.java)

    /** Whether the person left the Feed's channel on in the system settings. A channel that is not made yet is on. */
    fun channelOn(context: Context): Boolean =
        manager(context).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    /** Makes the channel, so it is in the system settings before the first push. Making it again only changes its name,
     *  which is how the name follows the app's language. */
    fun makeChannel(context: Context) {
        val name = AppLanguages.resources(context).getString(CoreR.string.Rpm_Push_Channel)
        manager(context).createNotificationChannel(NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** Shows [push]. The same push again takes the place of the first and makes no sound. */
    fun show(context: Context, push: ArrivedPush, sentAt: Long) {
        makeChannel(context)
        val words = AppWords(AppLanguages.resources(context))
        manager(context).notify(
            push.note.notice.id,
            ID,
            base(context, push.thread)
                .setContentTitle(noticeText(push.note.notice, words))
                .setContentIntent(opens(context, push))
                .setWhen(sentAt)
                .setShowWhen(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
        // Android shows a group as one row only when it has a summary. The summary is silent: the push itself sounds.
        manager(context).notify(push.thread, GROUP_ID, base(context, push.thread).setGroupSummary(true).setContentIntent(opens(context, null)).build())
    }

    private fun base(context: Context, thread: String) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_notification)
        .setCategory(Notification.CATEGORY_SOCIAL)
        .setGroup(thread)
        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
        .setAutoCancel(true)

    /** Opens the app on what [push] is about, or only the app. The address keeps the intents of two pushes apart: Android
     *  compares intents without their extras. */
    private fun opens(context: Context, push: ArrivedPush?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (push != null) {
            intent.setData(Uri.fromParts("rpm-push", push.note.notice.id, null))
                .putExtra(EXTRA_NOTE, push.rpm)
                .putExtra(EXTRA_NAME, push.name)
        }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** The push that opened the app with [intent], or null. The list of recent apps opens the app with the same intent
     *  again, and that is not a tap. */
    fun tapped(intent: Intent?): PushNote? {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
        return PushNote.read(intent.getStringExtra(EXTRA_NOTE), intent.getStringExtra(EXTRA_NAME).orEmpty())
    }
}
