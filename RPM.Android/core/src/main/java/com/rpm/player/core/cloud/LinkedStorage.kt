package com.rpm.player.core.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a track's file is. An unknown value is read as [Blob] ([com.rpm.player.core.net.WireJson] coerces it). */
@Serializable
enum class FileSource {
    /** A file in rpm's own storage, uploaded from a computer. */
    @SerialName("blob") Blob,

    /** A file in the person's own Dropbox, OneDrive or Google Drive. rpm lists it and plays it from there, and holds
     * no copy of it. */
    @SerialName("linked") Linked,
}

/** Whether a linked track's file can be read now. An unknown value is read as [Available]. */
@Serializable
enum class LinkedState {
    @SerialName("available") Available,

    /** The file is gone from the provider, or was moved out of the chosen folders. The app does not list such a
     * track: [CloudClient.list] leaves it out. If the file comes back, the next read lists it again. */
    @SerialName("missing") Missing,

    /** The provider refused rpm's sign-in. The track is listed and does not play until the person signs in to the
     * provider again, in rpm on a computer or on the web. */
    @SerialName("needs-signin") NeedsSignin,
}

/**
 * Why the cloud would not give an address for a linked track. These are answers about the file or the linked account,
 * not about the network: asking again gives the same answer, so nothing retries them.
 */
enum class LinkedRefusal {
    /** The file is no longer at the provider (404 `missing`). */
    Missing,

    /** The linked storage was unlinked (404 `unlinked`). */
    Unlinked,

    /** The provider refused rpm's sign-in (409 `needs-signin`). */
    NeedsSignin,
    ;

    companion object {
        /** The reason the stream route gave in [body], or null for any other answer. */
        fun of(status: Int, body: String): LinkedRefusal? {
            if (status != 404 && status != 409) return null
            val said = runCatching { com.rpm.player.core.net.WireJson.decodeFromString(Said.serializer(), body) }.getOrNull()
            return when (said?.reason) {
                "missing" -> Missing
                "unlinked" -> Unlinked
                "needs-signin" -> NeedsSignin
                else -> null
            }
        }
    }

    @Serializable
    private data class Said(val reason: String? = null)
}

/** The names of the linked storage providers, as people know them. A name is not translated. */
object LinkedProvider {
    /** "Dropbox" for `dropbox`, and so on. A provider this app does not know is shown by its code, and a track with no
     * provider by the empty string. */
    fun name(provider: String?): String = when (provider) {
        "dropbox" -> "Dropbox"
        "onedrive" -> "OneDrive"
        "googledrive" -> "Google Drive"
        else -> provider.orEmpty()
    }
}
