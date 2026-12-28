package com.rpm.player.phone.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.rpm.player.phone.PhoneApplication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Receives pushes from Firebase, also when the app is closed: Android then starts the process for it.
 *
 * Firebase calls it on a thread of its own, and lets the process go when the call returns. So each call waits here until
 * the main thread, where the push state and the screens live, has done the work.
 */
class PushService : FirebaseMessagingService() {
    private val app get() = application as PhoneApplication

    override fun onMessageReceived(message: RemoteMessage) {
        val push = ArrivedPush.read(message.data) ?: return
        val sentAt = message.sentTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        runBlocking(Dispatchers.Main) { app.pushArrived(push, sentAt) }
    }

    override fun onNewToken(token: String) {
        // Waits until the server has it. A phone whose app stays closed gets no pushes on a token the server does not know.
        runBlocking(Dispatchers.Main) { withTimeoutOrNull(REGISTER_MS) { app.push?.tokenArrived(token)?.join() } }
    }

    private companion object {
        /** Firebase gives a call about ten seconds. The next start of the app registers a token that took longer. */
        const val REGISTER_MS = 8_000L
    }
}
