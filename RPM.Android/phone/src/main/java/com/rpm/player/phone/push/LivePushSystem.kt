package com.rpm.player.phone.push

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.google.firebase.messaging.FirebaseMessaging
import com.rpm.player.core.Services
import com.rpm.player.core.cloud.registerPushDevice
import com.rpm.player.core.cloud.removePushDevice
import com.rpm.player.core.diag.Diag
import com.rpm.player.core.push.PushAuthorization
import com.rpm.player.core.push.PushRecord
import com.rpm.player.core.push.PushSystem
import java.io.File

/**
 * The phone, Firebase and rpm's server, as [com.rpm.player.core.push.PushState] uses them.
 *
 * @param onToken gets the device token Firebase answers with, on the main thread.
 */
class LivePushSystem(
    private val context: Context,
    private val services: Services,
    private val prompt: PushPrompt,
    private val onToken: (String) -> Unit,
) : PushSystem {
    private val record = PushRecord(File(context.noBackupFilesDir, "push.json"))

    override var switchOnFor: String?
        get() = record.switchOnFor
        set(value) {
            record.switchOnFor = value
        }

    override var sent: String?
        get() = record.sent
        set(value) {
            record.sent = value
        }

    override val authorization: PushAuthorization
        get() = PushAuthorization.of(
            app = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
            channel = PushNotifications.channelOn(context),
            hasPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
            refusedOnce = prompt.refusedOnce,
            prompted = record.prompted,
        )

    override val signedIn: String? get() = services.auth.session.value?.userId

    override suspend fun requestAuthorization() {
        prompt.ask()
        record.prompted = true
    }

    override fun openSettings() {
        // So the Feed has a line of its own there.
        PushNotifications.makeChannel(context)
        context.startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    override fun askForToken() {
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { onToken(it) }
            // The next refresh asks again.
            .addOnFailureListener { Diag.w(TAG, "Firebase gave no device token", it) }
    }

    override suspend fun register(token: String) {
        PushNotifications.makeChannel(context)
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        services.community.registerPushDevice(token, version)
    }

    override suspend fun remove(token: String) = services.community.removePushDevice(token)

    private companion object {
        const val TAG = "rpm.push"
    }
}
