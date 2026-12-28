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
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

    /** Posts the notification for the upload until the upload no longer wants background work, then returns. A snapshot
     * comes with every percent of every track; the shade is told at most twice a second. */
    internal suspend fun follow(context: Context, centre: UploadCentre) {
        var postedAt = 0L
        var posted: UploadSnapshot? = null
        // After what was asked of the engine before this, so a stored queue has been started and its first snapshot does
        // not look like the end.
        centre.engine.snapshot()
        // The engine's own feed, not the centre's copy: the job can start before the centre has seen the queue.
        centre.engine.snapshots.first { s ->
            if (!s.wantsBackground && !s.finishing) return@first true
            val now = SystemClock.elapsedRealtime()
            if (now - postedAt >= POST_EVERY_MS || s.units.second != posted?.units?.second || s.phase != posted?.phase) {
                postedAt = now
                posted = s
                context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(context, s))
            }
            false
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
            // No count while the stored queue is being read.
            .setContentText(if (s.total > 0) words.of(R.string.Upload_BackgroundCount, number(s.uploaded + s.known), number(s.total)) else null)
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

/**
 * One run of background work, for the job and for the service: it keeps the account's upload going and calls [ended] when
 * the upload no longer needs it.
 *
 * Android can start the process only for this work. The stored queue is then still being read, so the run waits for it.
 */
internal class BackgroundRun(private val context: Context, desk: UploadDesk, private val ended: () -> Unit) {
    private val scope = MainScope()

    /** The upload this run keeps going. Null while the stored queue is being read. */
    var centre: UploadCentre? = null
        private set

    init {
        scope.launch {
            val found = desk.centreWhenRead(READ_MS)
            if (found != null) {
                centre = found
                found.backgroundBegan()
                UploadBackground.follow(context, found)
            } else {
                Diag.i(UploadBackground.TAG, "no upload for the background work")
            }
            leave(cutOff = false)
            ended()
        }
    }

    /** Ends the run. [cutOff]: the system or the person ended it while the upload still wanted it. */
    fun leave(cutOff: Boolean) {
        scope.cancel()
        centre?.backgroundEnded(cutOff)
        centre = null
    }

    private companion object {
        /** The longest wait for the stored queue, so the notification cannot stay for an upload that never comes. */
        const val READ_MS = 60_000L
    }
}

/** The upload's background work on Android 14 and later. */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class UploadJob : JobService() {
    private var run: BackgroundRun? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val desk = (application as PhoneApplication).uploads
        // A job that shows no notification at once is stopped as not responding.
        val first = UploadBackground.notification(this, desk.centre?.engine?.snapshots?.value ?: UploadSnapshot())
        setNotification(params, UploadBackground.NOTIFICATION_ID, first, JOB_END_NOTIFICATION_POLICY_REMOVE)
        run?.leave(cutOff = false)
        run = BackgroundRun(this, desk) {
            run = null
            jobFinished(params, false)
        }
        return true
    }

    /** The network it asked for is gone, the system needs the room, or the person stopped it. All but the last come
     * back: the job runs again when it can. */
    override fun onStopJob(params: JobParameters): Boolean {
        Diag.i(UploadBackground.TAG, "the background job was stopped: ${params.stopReason}")
        run?.leave(cutOff = true)
        run = null
        return params.stopReason != JobParameters.STOP_REASON_USER && params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP
    }
}

/** The upload's background work on Android 9 to 13. A partial wake lock is held while it runs, so a screen that turns
 * off does not stop the upload. */
class UploadService : Service() {
    private var run: BackgroundRun? = null
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val desk = (application as PhoneApplication).uploads
        // Into the foreground first, whatever happens next: a service started with startForegroundService that does not
        // call this in time ends the app.
        val first = UploadBackground.notification(this, desk.centre?.engine?.snapshots?.value ?: UploadSnapshot())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(UploadBackground.NOTIFICATION_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(UploadBackground.NOTIFICATION_ID, first)
        }
        // A run goes on when it is for the same upload, also when that upload is still being read.
        run?.let { if (it.centre === desk.centre) return START_NOT_STICKY }
        run?.leave(cutOff = false)
        if (lock == null) {
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rpm:upload").apply { acquire(LOCK_MS) }
        }
        run = BackgroundRun(this, desk) {
            run = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        run?.leave(cutOff = true)
        run = null
        lock?.takeIf { it.isHeld }?.release()
        lock = null
        super.onDestroy()
    }

    private companion object {
        /** The longest the wake lock is held without being let go, in case the service is never destroyed. */
        const val LOCK_MS = 12 * 60 * 60 * 1000L
    }
}
