package com.rpm.player.phone.upload

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.rpm.player.core.R
import com.rpm.player.core.library.LibraryState
import com.rpm.player.core.services
import com.rpm.player.phone.MainActivity
import com.rpm.player.phone.PhoneApplication
import com.rpm.player.phone.settings.AppLanguages
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Offers to upload music that arrives while rpm is not on the screen, with a notification. A job waits for a change of
 * the phone's music library; Android wakes the app for it. Such a job runs once, so each run asks for the next, and
 * leaving the app does too.
 *
 * Only once rpm has asked this account about the phone's music, and not while new music is uploaded without asking: the
 * upload then starts when the app is opened, because Android lets only an app on the screen start one.
 */
object NewMusicWatch {
    private const val JOB_ID = 7303
    internal const val NOTIFICATION_ID = 7303
    private const val CHANNEL = "new-music"

    /** A copy from a computer changes the library many times in a row; the job runs once it has been quiet, and at the
     * latest after an hour. */
    private const val SETTLE_MS = 60_000L
    private const val LATEST_MS = 60 * 60 * 1000L

    fun arm(context: Context, desk: UploadDesk) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (desk.centre == null || !desk.hasAsked || !desk.music.library.mayRead || desk.withoutAsking) {
            jobs.cancel(JOB_ID)
            return
        }
        jobs.schedule(
            JobInfo.Builder(JOB_ID, ComponentName(context, NewMusicJob::class.java))
                .addTriggerContentUri(
                    JobInfo.TriggerContentUri(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS),
                )
                .setTriggerContentUpdateDelay(SETTLE_MS)
                .setTriggerContentMaxDelay(LATEST_MS)
                .build(),
        )
    }

    /** The app is on the screen, where the card asks. */
    fun rest(context: Context) {
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    internal fun offer(context: Context, fresh: List<LibraryItem>) {
        val words = AppWords(AppLanguages.resources(context))
        val text = NewMusicCard.text(fresh, words)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, words.of(R.string.Upload_AddMusic), NotificationManager.IMPORTANCE_LOW))
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentTitle(text.title)
                .setContentText(text.line)
                .setAutoCancel(true)
                // The app opens on its card.
                .setContentIntent(UploadBackground.opens(context, MainActivity.SHOW_NEW_MUSIC, 3))
                .addAction(0, words.of(R.string.Upload_Upload), UploadBackground.opens(context, MainActivity.UPLOAD_NEW_MUSIC, 4))
                .build(),
        )
    }
}

class NewMusicJob : JobService() {
    private var scope: CoroutineScope? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as PhoneApplication
        val desk = app.uploads
        scope = MainScope().also {
            it.launch {
                // A process started for this job has yet to read the account's upload and its collection.
                val ready = desk.centreWhenRead(COLLECTION_MS)?.let { withTimeoutOrNull(COLLECTION_MS) { app.services.library.state.first { state -> state is LibraryState.Ready } } }
                if (ready != null) {
                    desk.music.read()
                    val fresh = desk.fresh()
                    if (fresh.isNotEmpty() && !desk.withoutAsking) NewMusicWatch.offer(app, fresh)
                }
                NewMusicWatch.arm(app, desk)
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope?.cancel()
        scope = null
        return true
    }

    private companion object {
        const val COLLECTION_MS = 60_000L
    }
}
