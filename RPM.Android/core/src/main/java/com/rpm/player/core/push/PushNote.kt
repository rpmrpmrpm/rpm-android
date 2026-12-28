package com.rpm.player.core.push

import com.rpm.player.core.cloud.Notice
import com.rpm.player.core.net.WireJson
import kotlinx.serialization.Serializable

/**
 * A push, read as the notification it is about.
 *
 * @property to the account the push was sent to. It is shown and opened only for that account.
 * @property notice the notification. A push carries no time, avatar flag or album id, so those are empty.
 */
class PushNote private constructor(val to: String, val notice: Notice) {

    /** The fields of the server's `rpm` value. */
    @Serializable
    private class Wire(
        val id: String,
        val to: String,
        val kind: String = "",
        val from: String = "",
        val owner: String? = null,
        val post: String? = null,
        val reply: String? = null,
        val badge: String? = null,
        val album: String? = null,
    )

    companion object {
        /** Reads the `rpm` value of a push. Null when it is missing or is not one. [name] is the sender's name, which
         *  the server sends beside it. */
        fun read(rpm: String?, name: String): PushNote? {
            // A SerializationException is an IllegalArgumentException.
            val wire = try {
                WireJson.decodeFromString(Wire.serializer(), rpm ?: return null)
            } catch (_: IllegalArgumentException) {
                return null
            }
            return PushNote(
                wire.to,
                Notice(
                    id = wire.id,
                    kind = wire.kind,
                    fromUserId = wire.from,
                    fromName = name,
                    ownerId = wire.owner,
                    postId = wire.post,
                    replyId = wire.reply,
                    albumTitle = wire.album,
                    badgeId = wire.badge,
                ),
            )
        }
    }
}
