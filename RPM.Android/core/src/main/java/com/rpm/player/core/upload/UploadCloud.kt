package com.rpm.player.core.upload

import com.rpm.player.core.cloud.CloudClient
import com.rpm.player.core.cloud.CloudPlaylist
import com.rpm.player.core.cloud.CloudQuota
import com.rpm.player.core.cloud.CloudTrack
import com.rpm.player.core.cloud.FingerprintReport
import com.rpm.player.core.cloud.PlaylistPut
import com.rpm.player.core.cloud.PlaylistWrite
import com.rpm.player.core.cloud.Shelf
import com.rpm.player.core.cloud.TrackPlaysEntry
import com.rpm.player.core.cloud.TrackPlaysReport
import com.rpm.player.core.cloud.UploadComplete
import com.rpm.player.core.cloud.UploadInit
import com.rpm.player.core.cloud.UploadSlot

/** What the engine asks of rpm cloud. [AccountCloud] is the real one; the tests use a fake. */
interface UploadCloud {
    suspend fun ownTracks(): List<CloudTrack>
    suspend fun quota(): CloudQuota
    suspend fun verify(rpmIds: List<String>): Map<String, Boolean>
    suspend fun beginUpload(request: UploadInit): UploadSlot
    suspend fun prove(challengeId: String, answers: List<String>)
    suspend fun completeUpload(request: UploadComplete): CloudQuota
    suspend fun artSlot(key: String, contentType: String): String
    suspend fun renditionSlot(rpmId: String, rate: Int): String
    suspend fun renditionStored(rpmId: String, rate: Int)
    suspend fun sendLoudness(rpmId: String, lufs: Double, truePeak: Double)
    suspend fun reportFingerprints(items: List<FingerprintReport>)
    suspend fun sendPlays(deviceId: String, rows: List<TrackPlaysEntry>)
    suspend fun ownPlaylists(): List<CloudPlaylist>
    suspend fun putPlaylist(playlistId: String, write: PlaylistWrite): PlaylistPut
}

/** [UploadCloud] through the cloud client. [client] must carry one account's token and no other's
 * ([com.rpm.player.core.auth.AuthClient.accessTokenFor]). */
class AccountCloud(private val client: CloudClient) : UploadCloud {
    override suspend fun ownTracks() = client.list(Shelf.Own) {}
    override suspend fun quota() = client.quota()
    override suspend fun verify(rpmIds: List<String>) = client.verify(rpmIds)
    override suspend fun beginUpload(request: UploadInit) = client.beginUpload(request)
    override suspend fun prove(challengeId: String, answers: List<String>) = client.proveUpload(challengeId, answers)
    override suspend fun completeUpload(request: UploadComplete) = client.completeUpload(request)
    override suspend fun artSlot(key: String, contentType: String) = client.artSlot(key, contentType)
    override suspend fun renditionSlot(rpmId: String, rate: Int) = client.renditionSlot(rpmId, rate)
    override suspend fun renditionStored(rpmId: String, rate: Int) = client.renditionStored(rpmId, rate)
    override suspend fun sendLoudness(rpmId: String, lufs: Double, truePeak: Double) = client.sendLoudness(rpmId, lufs, truePeak)
    override suspend fun reportFingerprints(items: List<FingerprintReport>) = client.reportFingerprints(items)
    override suspend fun sendPlays(deviceId: String, rows: List<TrackPlaysEntry>) {
        client.putTrackPlays(TrackPlaysReport(deviceId, rows))
    }
    override suspend fun ownPlaylists() = client.playlists(Shelf.Own)
    override suspend fun putPlaylist(playlistId: String, write: PlaylistWrite) = client.putPlaylist(playlistId, write)
}
