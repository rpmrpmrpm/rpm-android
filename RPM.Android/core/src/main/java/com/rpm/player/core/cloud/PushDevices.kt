package com.rpm.player.core.cloud

import com.rpm.player.core.net.WireJson
import com.rpm.player.core.net.escapeSegment
import kotlinx.serialization.Serializable

/** Tells the server that pushes for the signed-in account go to this phone. A token belongs to one account at a time:
 *  this moves it from another account that had it. */
suspend fun CommunityClient.registerPushDevice(token: String, appVersion: String) {
    send<Unit>("PUT", "push/device", WireJson.encodeToString(PushDeviceBody.serializer(), PushDeviceBody(token, "android", appVersion)), null)
}

/** Tells the server to send no more pushes to [token]. It sends no sign-in: the token is the proof, and the account it
 *  belongs to can be signed out already. */
suspend fun CommunityClient.removePushDevice(token: String) {
    deleteWithoutSignIn("push/device/${escapeSegment(token)}")
}

@Serializable
private data class PushDeviceBody(val token: String, val platform: String, val appVersion: String)
