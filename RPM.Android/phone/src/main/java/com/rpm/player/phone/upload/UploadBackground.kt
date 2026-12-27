package com.rpm.player.phone.upload

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rpm.player.core.R
import com.rpm.player.core.diag.Diag
import com.rpm.player.core.upload.UploadSnapshot
import com.rpm.player.phone.MainActivity
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.settings.AppLanguages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps an upload going while the app is not on the screen, with a notification that shows how far it is.
 *
 * - **Android 14 and later: a user-initiated data transfer job** ([UploadJob]), the system's own kind of work for this.
 *   It has no time limit, and the system stops and starts it with the network it asks for.
 * - **Android 9 to 13: a `dataSync` foreground service** ([UploadService]). Those versions have no such job, and put no
 *   limit on the service's time.
 *
 * Both are asked for while the app is on the screen, which is when Android allows them to start, and both do the same
 * with the upload: [UploadCentre.backgroundBegan] and [UploadCentre.backgroundEnded].
 */
object UploadBackground {
    const val TAG = "rpm.upload"
    internal const val NOTIFICATION_ID = 7302
    private const val CHANNEL = "uploads"
    private const val JOB_ID = 7302
    private const val POST_EVERY_MS = 500L

    /** Asks for background work for the upload in [s], when it wants any. */
    fun ask(context: Context, s: UploadSnapshot) {
        if (!s.wantsBackground) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) schedule(context, s) else start(context)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun schedule(context: Context, s: UploadSnapshot) {
        val network = if (s.overMobileData) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
        val jobs = context.getSystemService(JobScheduler::class.java)
        // The same job scheduled again would stop the one that runs.
        if (jobs.getPendingJob(JOB_ID)?.let { it.extras.getInt(NETWORK) == network } == true) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UploadJob::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(network)
            .setEstimatedNetworkBytes(0, s.bytesLeft)
            .setExtras(android.os.PersistableBundle().apply { putInt(NETWORK, network) })
            .build()
        val answer = try {
            jobs.schedule(job)
        } catch (e: RuntimeException) {
            // SecurityException or IllegalStateException when the system does not take one now.
            Diag.w(TAG, "no background job: $e")
            return
        }
        if (answer != JobScheduler.RESULT_SUCCESS) Diag.w(TAG, "the system refused the background job")
    }

    /** Ends the background work of an account that signed out. */
    fun stop(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        else context.stopService(Intent(context, UploadService::class.java))
    }

    private fun start(context: Context) {
        try {
            ContextCompat.startForegroundService(context, Intent(context, UploadService::class.java))
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException, from the background on Android 12 and later.
            Diag.w(TAG, "the upload waits for the app to come forward: $e")
        }
    }

    /** Follows the upload and posts the notification until the upload no longer wants background work, then calls
     * [ended]. A snapshot comes with every percent of every track; the shade is told at most twice a second. */
    internal fun follow(context: Context, centre: UploadCentre, scope: CoroutineScope, ended: () -> Unit): Job = scope.launch {
        var postedAt = 0L
        var posted: UploadSnapshot? = null
        // After what was asked of the engine before this, so a stored queue has been started and its first snapshot does
        // not look like the end.
        centre.engine.snapshot()
        // The engine's own feed, not the centre's copy: the job can start before the centre has seen the queue.
        centre.engine.snapshots.collect { s ->
            if (!s.wantsBackground && !s.finishing) {
                ended()
                return@collect
            }
            val now = SystemClock.elapsedRealtime()
            if (now - postedAt < POST_EVERY_MS && s.units.second == posted?.units?.second && s.phase == posted?.phase) return@collect
            postedAt = now
            posted = s
            context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(context, s))
        }
    }

    internal fun notification(context: Context, s: UploadSnapshot): Notification {
        val words = AppWords(AppLanguages.resources(context))
        val title = words.of(R.string.Upload_BackgroundTitle)
        channel(context, title)
        val waits = when (s.phase) {
            UploadSnapshot.Phase.WaitingWifi -> R.string.Upload_WaitingWifi
            UploadSnapshot.Phase.WaitingNetwork -> R.string.Upload_WaitingNetwork
            else -> null
        }
        val (through, all) = s.units
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(title)
            .setContentText(words.of(R.string.Upload_BackgroundCount, number(s.uploaded + s.known), number(s.total)))
            .setSubText(waits?.let { words.of(it) })
            .setProgress(1000, if (all > 0) (through * 1000 / all).toInt() else 0, all == 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(opens(context, MainActivity.SHOW_UPLOAD, 1))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                0,
                words.of(R.string.CloudChip_Pause),
                PendingIntent.getBroadcast(context, 0, Intent(context, UploadPauseKey::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            // Stop asks first, so its key opens the question in the app.
            .addAction(0, words.of(R.string.Upload_Stop), opens(context, MainActivity.ASK_STOP_UPLOAD, 2))
            .build()
    }

    /** Opens the app on [what]. [code] keeps the intents apart: Android compares them without their extras. */
    internal fun opens(context: Context, what: String, code: Int): PendingIntent = PendingIntent.getActivity(
        context,
        code,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(MainActivity.EXTRA_UPLOAD, what),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun channel(context: Context, name: String) {
        // Made again each time: that is how the channel's name follows the app's language.
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
    }

    private const val NETWORK = "network"
}

/** Pause on the notification. */
class UploadPauseKey : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as PhoneApplication).uploads.centre?.pause()
    }
}

/** The upload's background work on Android 14 and later. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class UploadJob : JobService() {
    private var scope: CoroutineScope? = null
    private var centre: UploadCentre? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val centre = (application as PhoneApplication).uploads.centre ?: return false
        this.centre = centre
        // A job that shows no notification at once is stopped as not responding.
        setNotification(params, UploadBackground.NOTIFICATION_ID, UploadBackground.notification(this, centre.engine.snapshots.value), JOB_END_NOTIFICATION_POLICY_REMOVE)
        centre.backgroundBegan()
        scope = MainScope().also { scope ->
            UploadBackground.follow(this, centre, scope) {
                leave(cutOff = false)
                jobFinished(params, false)
            }
        }
        return true
    }

    /** The network it asked for is gone, the system needs the room, or the person stopped it. All but the last come
     * back: the job runs again when it can. */
    override fun onStopJob(params: JobParameters): Boolean {
        Diag.i(UploadBackground.TAG, "the background job was stopped: ${params.stopReason}")
        leave(cutOff = true)
        return params.stopReason != JobParameters.STOP_REASON_USER && params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP
    }

    private fun leave(cutOff: Boolean) {
        scope?.cancel()
        scope = null
        centre?.backgroundEnded(cutOff)
        centre = null
    }
}

/** The upload's background work on Android 9 to 13. A partial wake lock is held while it runs, so a screen that turns
 * off does not stop the upload. */
class UploadService : Service() {
    private var scope: CoroutineScope? = null
    private var centre: UploadCentre? = null
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val centre = (application as PhoneApplication).uploads.centre
        // Into the foreground first, whatever happens next: a service started with startForegroundService that does not
        // call this in time ends the app.
        val first = UploadBackground.notification(this, centre?.engine?.snapshots?.value ?: UploadSnapshot())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(UploadBackground.NOTIFICATION_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(UploadBackground.NOTIFICATION_ID, first)
        }
        if (centre == null) {
            leave(cutOff = false)
            return START_NOT_STICKY
        }
        if (this.centre === centre) return START_NOT_STICKY
        scope?.cancel()
        this.centre = centre
        if (lock == null) {
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rpm:upload").apply { acquire(LOCK_MS) }
        }
        centre.backgroundBegan()
        scope = MainScope().also { UploadBackground.follow(this, centre, it) { leave(cutOff = false) } }
        return START_NOT_STICKY
    }

    private fun leave(cutOff: Boolean) {
        scope?.cancel()
        scope = null
        centre?.backgroundEnded(cutOff)
        centre = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope?.cancel()
        centre?.backgroundEnded(cutOff = true)
        centre = null
        lock?.takeIf { it.isHeld }?.release()
        lock = null
        super.onDestroy()
    }

    private companion object {
        /** The longest the wake lock is held without being let go, in case the service is never destroyed. */
        const val LOCK_MS = 12 * 60 * 60 * 1000L
    }
}
