package com.rpm.player.core.radio

import com.rpm.player.core.net.Hosts
import java.net.URI

/**
 * Stations the admin put together as one group, such as every stream of one broadcaster. `radio/state` lists the groups.
 *
 * A group the admin marked as a suggestion ([suggested]) is shown on the phone's radio home under its own heading: a
 * glass card with the group's banner picture, and a row of the group's stations over the foot of the card. The card
 * opens the group's page: the banner, the [description] and the [bio], the stations, and the [links].
 *
 * @param id the admin's id for the group. The banner picture is served under it.
 * @param name the group's name, as the admin wrote it. It is read out for the banner picture.
 * @param stations the directory uuids of the group's stations, in the order the admin put them.
 * @param banner the address of the group's banner picture, or null when the admin gave it none.
 * @param description one line about the group, such as its slogan, or null.
 * @param bio a few paragraphs about the broadcaster, or null. Paragraphs are separated by a blank line.
 * @param links the broadcaster's own pages: its website, its pages on social media, where to support it. In the admin's order.
 * @param logo the address of the group's own logo picture, or null when the admin gave it none. It stands for the group
 * where one square picture does, such as the square on the group page's banner.
 * @param logoStation the uuid of the station whose logo stands for the group when it has no logo picture of its own, or
 * null for its first station. Always one of [stations].
 */
data class StationGroup(
    val id: String,
    val name: String,
    val stations: List<String>,
    val suggested: Boolean,
    val banner: String?,
    val description: String? = null,
    val bio: String? = null,
    val links: List<StationLink> = emptyList(),
    val logo: String? = null,
    val logoStation: String? = null,
) {
    /** The station of [stations] whose logo stands for the group: the one the admin chose, else the first. */
    fun logoStationOf(stations: List<RadioStation>): RadioStation? =
        logoStation?.let { chosen -> stations.firstOrNull { it.uuid.equals(chosen, ignoreCase = true) } } ?: stations.firstOrNull()

    companion object {
        /** The address of the banner picture of the group [id]. [stamp] moves whenever a banner changes, so a changed
         * banner is a new address, as with the station cards ([StationCards]). */
        fun bannerAddress(id: String, stamp: String): String =
            Hosts.API + "radio/group/" + id + (if (stamp.isNotEmpty()) "?v=$stamp" else "")

        /** The address of the logo picture of the group [id], stamped as [bannerAddress] is. */
        fun logoAddress(id: String, stamp: String): String =
            Hosts.API + "radio/group/" + id + "/logo" + (if (stamp.isNotEmpty()) "?v=$stamp" else "")
    }
}

/**
 * One of a group's links. [name] is what the admin called it, or null: the app then names it by its site ([site]).
 */
data class StationLink(val url: String, val name: String? = null) {
    /** The site the link goes to, known by its host. */
    val site: LinkSite get() = LinkSite.of(url)

    /** The link's host without "www.": "pinguinradio.com". Empty for an address that cannot be read. */
    val host: String
        get() = try {
            URI(url).host.orEmpty().lowercase().removePrefix("www.")
        } catch (_: Exception) {
            ""
        }

    /** The address as it is shown beside the name: without the scheme, "www." or a closing slash. */
    val shown: String
        get() = url.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").removePrefix("www.").trimEnd('/')
}

/**
 * The sites a group's link is known to go to, by host. A link to any other host is [Other]: the broadcaster's own site,
 * or a page the admin named. [brand] is the site's own name, which is not translated.
 */
enum class LinkSite(val brand: String?, private val hosts: List<String>) {
    Facebook("Facebook", listOf("facebook.com", "fb.com")),
    Instagram("Instagram", listOf("instagram.com")),
    X("X", listOf("x.com", "twitter.com")),
    YouTube("YouTube", listOf("youtube.com", "youtu.be")),
    TikTok("TikTok", listOf("tiktok.com")),
    Spotify("Spotify", listOf("spotify.com")),
    SoundCloud("SoundCloud", listOf("soundcloud.com")),
    Mixcloud("Mixcloud", listOf("mixcloud.com")),
    Bandcamp("Bandcamp", listOf("bandcamp.com")),
    Bluesky("Bluesky", listOf("bsky.app")),
    Threads("Threads", listOf("threads.net", "threads.com")),
    Twitch("Twitch", listOf("twitch.tv")),
    Patreon("Patreon", listOf("patreon.com")),
    Discord("Discord", listOf("discord.gg", "discord.com")),
    Other(null, emptyList());

    companion object {
        /** The site of [url]: the one whose host it is, or a sub-domain of. [Other] for any other host. */
        fun of(url: String): LinkSite {
            val host = StationLink(url).host
            if (host.isEmpty()) return Other
            return entries.firstOrNull { site -> site.hosts.any { host == it || host.endsWith(".$it") } } ?: Other
        }
    }
}
