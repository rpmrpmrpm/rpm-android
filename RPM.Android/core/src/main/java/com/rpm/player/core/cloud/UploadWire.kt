package com.rpm.player.core.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the upload routes read and answer. The names on the wire are the server's (CloudContracts.cs), and the sequence
// they serve is the desktop's CloudSyncService.Upload. A field the server must see has no default here: WireJson leaves
// a field out when it has its default value.

/**
 * A track about to be uploaded: `POST cloud/upload/init`.
 *
 * @property sha256 lower-case hex of the canonical copy: the key of the blob in rpm cloud.
 * @property extension with the dot: ".m4a".
 */
@Serializable
data class UploadInit(
    val rpmId: String,
    val sha256: String,
    val canonicalSize: Long,
    val originalSize: Long,
    val extension: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val relativePath: String,
)

/** A slice of the canonical copy to hash, to prove the caller holds the bytes the store already has. */
@Serializable
data class ByteRange(val offset: Long, val length: Long)

/**
 * Where to send a track. For [Status.Upload] the blob goes to [blobUrl]. For [Status.Challenge] the store already holds
 * the bytes, and the caller answers the challenge instead. The sidecar is sent in both cases.
 *
 * @property expiresInSeconds how long the addresses may be used, counted from when the server signed them. A caller
 * that counts from when it sent the request stays on the safe side.
 * @property checksumSha256 Base64 SHA-256 of the blob, sent back as x-amz-checksum-sha256.
 * @property nonce Base64.
 */
@Serializable
data class UploadSlot(
    val status: Status,
    val sidecarUrl: String,
    val expiresInSeconds: Long,
    val blobUrl: String? = null,
    val checksumSha256: String? = null,
    val challengeId: String? = null,
    val nonce: String? = null,
    val ranges: List<ByteRange>? = null,
) {
    @Serializable
    enum class Status {
        @SerialName("upload") Upload,
        @SerialName("challenge") Challenge,
    }
}

@Serializable
internal data class UploadProof(val challengeId: String, val answers: List<String>)

/**
 * The catalogue fields `complete` writes on the account's row, exactly the web's catalogueTags. Fields that are not
 * listed here (loudness, favourite) are left as the row has them.
 *
 * @property advisory 1 explicit, 2 clean, 0 not known (which the store reads as no answer, not as clean).
 */
@Serializable
data class CatalogueTags(
    val durationSeconds: Double,
    val trackNumber: Int,
    val trackCount: Int,
    val discNumber: Int,
    val discCount: Int,
    val year: Int,
    val genre: String?,
    val albumArtist: String?,
    val extension: String,
    val channels: Int,
    val sampleRate: Int,
    val bitsPerSample: Int,
    val bitrateKbps: Int,
    val codecDescription: String?,
    val work: String?,
    val movementName: String?,
    val movementNumber: Int,
    val composer: String?,
    val advisory: Int,
)

/**
 * A track whose bytes and sidecar are in the store: `POST cloud/upload/complete`. From its answer on, the track is in
 * rpm cloud.
 *
 * @property addedAt zero, always. The server reads zero as its own time now, so a track uploaded from the phone shows in
 * Recently added. The date a song came onto the phone is not sent, because it can be years ago.
 */
@Serializable
data class UploadComplete(
    val rpmId: String,
    val sha256: String,
    val relativePath: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val tags: CatalogueTags,
    val addedAt: Long,
)

@Serializable
internal data class VerifyAsk(val rpmIds: List<String>)

@Serializable
internal data class VerifyAnswer(val files: List<File> = emptyList()) {
    @Serializable
    data class File(val rpmId: String, val ok: Boolean = false)
}

/** One report to rpm's recognition database: this audio is this song. [rawFingerprint] is Chromaprint's raw values as
 * signed 32-bit numbers, as the browser sends them. */
@Serializable
data class FingerprintReport(
    val title: String,
    val artist: String,
    val album: String?,
    val year: Int,
    val durationSeconds: Double,
    val rawFingerprint: List<Int>,
)

@Serializable
internal data class FingerprintReports(val items: List<FingerprintReport>)

/** A loudness reading for the catalogue, with no other field: the route writes every field it is given. */
@Serializable
internal data class LoudnessItems(val items: List<Item>) {
    @Serializable
    data class Item(val rpmId: String, val tags: Reading)

    @Serializable
    data class Reading(val loudnessLufs: Double, val truePeak: Double)
}
