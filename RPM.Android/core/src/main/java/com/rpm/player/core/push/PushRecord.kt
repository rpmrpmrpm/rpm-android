package com.rpm.player.core.push

import com.rpm.player.core.diag.Diag
import com.rpm.player.core.net.WireJson
import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable

/**
 * What this phone remembers about push notifications while the app is closed, as one small JSON [file].
 *
 * **The file must be in a folder that Android does not back up** (`noBackupFilesDir`). [sent] is the token of this
 * phone. Restored on a new phone, it would make the new phone tell the server to forget the old one.
 */
class PushRecord(private val file: File) {
    @Serializable
    private data class Kept(val switchOnFor: String? = null, val sent: String? = null, val prompted: Boolean = false)

    private var kept = read()
        set(value) {
            if (value == field) return
            field = value
            write(value)
        }

    /** See [PushSystem.switchOnFor]. */
    var switchOnFor: String?
        get() = kept.switchOnFor
        set(value) {
            kept = kept.copy(switchOnFor = value)
        }

    /** See [PushSystem.sent]. */
    var sent: String?
        get() = kept.sent
        set(value) {
            kept = kept.copy(sent = value)
        }

    /** Whether the switch has shown the system prompt before. See [PushAuthorization.of]. */
    var prompted: Boolean
        get() = kept.prompted
        set(value) {
            kept = kept.copy(prompted = value)
        }

    /** A file that is missing or damaged is an empty record: the switch is then off, and the person can turn it on. */
    private fun read(): Kept = try {
        if (file.exists()) WireJson.decodeFromString(Kept.serializer(), file.readText()) else Kept()
    } catch (failed: IOException) {
        Diag.w(TAG, "the push record could not be read", failed)
        Kept()
    } catch (damaged: IllegalArgumentException) {
        // A SerializationException is an IllegalArgumentException. Its message can quote the file, so it is not logged.
        Diag.w(TAG, "the push record is damaged: ${damaged::class.simpleName}")
        Kept()
    }

    /** Written beside the file and moved over it, so a process that ends meanwhile leaves the old file whole. */
    private fun write(next: Kept) {
        try {
            val temp = File(file.path + ".tmp")
            temp.writeText(WireJson.encodeToString(Kept.serializer(), next))
            if (!temp.renameTo(file)) throw IOException("the new file could not take the place of the old one")
        } catch (failed: IOException) {
            Diag.w(TAG, "the push record could not be kept", failed)
        }
    }

    private companion object {
        const val TAG = "rpm.push"
    }
}
