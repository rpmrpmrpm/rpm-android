package com.rpm.player.phone.push

import com.rpm.player.core.push.PushNote

/**
 * A push as it arrived. The server sends data and no text: the phone writes the line itself, in the app's language, and
 * decides whether it shows.
 *
 * @property rpm the notification's fields as JSON, and [name] its sender. The phone's notification carries both, so a tap
 * opens the same thing also after the app was closed ([PushNotifications.tapped]).
 * @property thread notifications with the same value are shown as one group: the replies to one post.
 */
class ArrivedPush private constructor(val note: PushNote, val rpm: String, val name: String, val thread: String) {
    companion object {
        /** Null for a message that is not a notification, and for a kind this build has no words for. */
        fun read(data: Map<String, String>): ArrivedPush? {
            val rpm = data["rpm"] ?: return null
            val name = data["name"].orEmpty()
            val note = PushNote.read(rpm, name)?.takeIf { it.notice.known } ?: return null
            return ArrivedPush(note, rpm, name, data["thread"]?.takeIf { it.isNotEmpty() } ?: note.notice.kind)
        }
    }
}
