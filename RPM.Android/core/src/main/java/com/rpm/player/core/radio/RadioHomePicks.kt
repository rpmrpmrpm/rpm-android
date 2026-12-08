package com.rpm.player.core.radio

/**
 * Why a station stands on the radio home: the person pinned it, saved it, heard it often, it is local, the staff suggest
 * it, or it is suggested from the person's taste.
 */
enum class StationWhy { Pinned, Saved, Heard, Local, Staff, ForYou }

/** One station on the radio home, with the reason it is there. */
data class StationPick(val station: RadioStation, val why: StationWhy)

/**
 * What the phone's radio home shows, worked out from the lists it already has. There is no network here: the lists come
 * from [RadioRepository] (the stations heard, the local stations, the saved stations, the directory's answers, the
 * groups the staff suggest) and the pinned stations from the phone's settings.
 *
 * A station is listed once on each part of the page. Two entries count as the same station when one's uuid is the
 * other's, or is one of the entries folded into it ([RadioStation.alsoFiledAs]).
 */
object RadioHomePicks {
    /** The most cards on the banner. */
    const val BANNER_MOST = 6

    /** The most cards on the banner for the stations heard most ("On repeat"). */
    const val BANNER_HEARD = 2

    /** The most cards on the banner for the stations the staff suggest. */
    const val BANNER_STAFF = 2

    /** The most lines on the quick selection: four panels of four, as on home. */
    const val QUICK_MOST = 16

    /** How many saved stations the quick selection shows, after the pinned ones. */
    const val QUICK_SAVED = 3

    /** The most suggestions from the person's taste, unless the caller asks for another number ([suggested]). */
    const val SUGGESTED_MOST = 16

    /** In the suggestions, how many stations from the listener's own country come before each one from another country. */
    const val HOME_RUN = 2

    /** How many of the stations heard most are read for the person's taste. */
    const val TASTE_FROM = 20

    /** How many genres the suggestions are asked for. */
    const val TASTE_GENRES = 2

    /**
     * The banner: up to [BANNER_HEARD] of the stations [heard] most, up to [BANNER_STAFF] of the stations the [staff]
     * suggest, and [others] for the rest, one of each in turn: heard, staff, other. [others] are the stations suggested
     * from the person's taste, or the local stations while there is no taste to go by; [othersWhy] says which. When one
     * list runs short, the rest of the heard stations, then the rest of the staff's, fill the banner.
     *
     * [dressed] says how good a station's card looks, as a number: the higher, the better. From each list, the
     * best dressed stations are taken first, from anywhere in it; stations that are dressed alike keep the list's order.
     * The banner then puts its best dressed cards first, in the order above. The radio home gives 2 for a station with a
     * card picture and a description from the admin, 1 for a card picture alone, and 0 for neither: a card with its own
     * picture looks better than one on its station's room.
     */
    fun banner(
        heard: List<RadioStation>,
        staff: List<RadioStation>,
        others: List<RadioStation>,
        othersWhy: StationWhy = StationWhy.ForYou,
        most: Int = BANNER_MOST,
        dressed: (RadioStation) -> Int = { 0 },
    ): List<StationPick> {
        val seen = Seen()
        val out = ArrayList<StationPick>()

        /** One list the banner takes from, at most [room] stations in the turns. */
        class Lane(private val list: List<RadioStation>, private val why: StationWhy, var room: Int) {
            private var at = 0

            fun next(): StationPick? {
                while (at < list.size) {
                    val station = list[at++]
                    if (seen.add(station)) return StationPick(station, why)
                }
                return null
            }
        }

        // The sorts keep the order of stations that are dressed alike.
        fun dressedFirst(list: List<RadioStation>) = list.sortedByDescending(dressed)
        val lanes = listOf(
            Lane(dressedFirst(heard), StationWhy.Heard, BANNER_HEARD),
            Lane(dressedFirst(staff), StationWhy.Staff, BANNER_STAFF),
            Lane(dressedFirst(others), othersWhy, most),
        )
        while (out.size < most) {
            var took = false
            for (lane in lanes) {
                if (out.size >= most || lane.room <= 0) continue
                val pick = lane.next()
                if (pick == null) {
                    lane.room = 0
                    continue
                }
                out += pick
                lane.room--
                took = true
            }
            if (!took) break
        }
        for (lane in lanes) {
            while (out.size < most) out += lane.next() ?: break
        }
        return out.sortedByDescending { dressed(it.station) }
    }

    /**
     * The stations the staff suggest, for the banner: one from each suggested group in turn, the groups in the admin's
     * order. Each [day] starts each group at another of its stations, so the banner shows a group's stations in turn
     * from one day to the next. [day] is any count of days, such as the days since 1970. The banner still takes the
     * best dressed of them first ([banner]); among those dressed alike, this order decides.
     */
    fun staff(groups: List<List<RadioStation>>, day: Long): List<RadioStation> {
        val turned = groups.filter { it.isNotEmpty() }.map { list ->
            val from = Math.floorMod(day, list.size.toLong()).toInt()
            list.drop(from) + list.take(from)
        }
        val seen = Seen()
        val out = ArrayList<RadioStation>()
        val max = turned.maxOfOrNull { it.size } ?: 0
        for (at in 0 until max) {
            for (list in turned) {
                val station = list.getOrNull(at) ?: continue
                if (seen.add(station)) out += station
            }
        }
        return out
    }

    /**
     * The one suggested group the radio home shows on the [launch]th launch of the app, counted from 1. The groups take
     * turns in the admin's order, one launch each, so a person who opens the app again sees the next one. Null when
     * there are none.
     */
    fun <T> staffGroup(groups: List<T>, launch: Int): T? =
        if (groups.isEmpty()) null else groups[Math.floorMod(launch - 1, groups.size)]

    /**
     * The quick selection: what the person pinned, in the order they pinned it, then [savedMost] of their saved stations,
     * then the suggestions. Pass the saved stations in the order to take them ([mostHeard]).
     */
    fun quick(
        pinned: List<RadioStation>,
        saved: List<RadioStation>,
        suggested: List<RadioStation>,
        most: Int = QUICK_MOST,
        savedMost: Int = QUICK_SAVED,
    ): List<StationPick> {
        val picks = Picks(most)
        pinned.forEach { picks.add(it, StationWhy.Pinned) }
        var room = savedMost
        for (station in saved) {
            if (room <= 0) break
            if (picks.add(station, StationWhy.Saved)) room--
        }
        suggested.forEach { picks.add(it, StationWhy.ForYou) }
        return picks.list
    }

    /**
     * The saved stations for their row: the one saved or heard most recently first. [saved] is in the order the stations
     * were saved, oldest first. [savedAt] gives when each was saved, in Unix milliseconds, by its uuid in lower case
     * ([FavoriteLedger.savedAt]). [heard] gives when each was last heard. Stations with neither come last, the newest
     * saved first.
     */
    fun savedRow(saved: List<RadioStation>, savedAt: Map<String, Long>, heard: List<ListenRow>): List<RadioStation> {
        val lastHeard = HashMap<String, Long>()
        for (row in heard) lastHeard[row.station.uuid.lowercase()] = row.lastHeardAt * 1000
        fun touched(station: RadioStation): Long = idsOf(station).maxOf { maxOf(savedAt[it] ?: 0, lastHeard[it] ?: 0) }
        // The sort keeps the order of equal entries, so stations that tie stay newest saved first.
        return saved.asReversed().sortedByDescending(::touched)
    }

    /**
     * [saved] with the ones heard most first, as [heard] lists them (most heard first). The ones never heard follow,
     * the newest saved first. [saved] is in the order the stations were saved, oldest first.
     */
    fun mostHeard(saved: List<RadioStation>, heard: List<ListenRow>): List<RadioStation> {
        val rank = HashMap<String, Int>()
        heard.forEachIndexed { at, row -> rank.putIfAbsent(row.station.uuid.lowercase(), at) }
        fun rankOf(station: RadioStation): Int = idsOf(station).minOf { rank[it] ?: Int.MAX_VALUE }
        return saved.asReversed().sortedBy(::rankOf)
    }

    /**
     * The genres that [stations] play most, most first, at most [most]. Each station counts once for each genre its tags
     * name ([RadioGenres.names]). Two genres with the same count keep the order in which they were first met, so the
     * stations given first decide: pass the pinned and saved stations before the ones heard.
     */
    fun taste(stations: List<RadioStation>, most: Int = TASTE_GENRES): List<String> {
        val counts = LinkedHashMap<String, Int>()
        for (station in stations) {
            for (genre in station.shownTags.flatMap(RadioGenres::names).distinct()) counts[genre] = (counts[genre] ?: 0) + 1
        }
        return counts.entries.sortedByDescending { it.value }.take(most).map { it.key }
    }

    /**
     * Suggestions from the person's taste. [home] and [abroad] hold one list for each genre of their taste: [home] the
     * directory's answers for the listener's own [country], [abroad] its answers for the whole world. Each takes one
     * station from each genre in turn.
     *
     * [HOME_RUN] stations from home come before each station from another country, so a few from elsewhere are mixed
     * in. Of the stations from abroad, one from a country not met yet among them is taken first, so they come from many
     * countries. When either runs out, the other fills the list. The stations in [known] (those already pinned, saved or
     * heard) are left out, and so are the stations of [country] in [abroad]. At most [most].
     */
    fun suggested(
        home: List<List<RadioStation>>,
        abroad: List<List<RadioStation>>,
        country: String?,
        known: List<RadioStation>,
        most: Int = SUGGESTED_MOST,
    ): List<RadioStation> {
        val seen = Seen()
        known.forEach(seen::add)
        val fromHome = ArrayDeque(turns(home))
        val fromAbroad = turns(abroad).filterNot { country != null && it.countryCode.equals(country, ignoreCase = true) }.toMutableList()
        val countries = HashSet<String>()
        val out = ArrayList<RadioStation>()

        fun nextHome(): RadioStation? {
            while (fromHome.isNotEmpty()) {
                val station = fromHome.removeFirst()
                if (seen.add(station)) return station
            }
            return null
        }

        fun nextAbroad(): RadioStation? {
            fromAbroad.removeAll { seen.holds(it) }
            val at = fromAbroad.indexOfFirst { it.countryCode.orEmpty().uppercase() !in countries }.takeIf { it >= 0 } ?: 0
            val station = fromAbroad.getOrNull(at) ?: return null
            fromAbroad.removeAt(at)
            seen.add(station)
            countries += station.countryCode.orEmpty().uppercase()
            return station
        }

        while (out.size < most) {
            var took = false
            repeat(HOME_RUN) {
                if (out.size < most) nextHome()?.let { out += it; took = true }
            }
            if (out.size < most) nextAbroad()?.let { out += it; took = true }
            if (!took) break
        }
        return out
    }

    /** The stations of [stations] that are not in [without]. */
    fun without(stations: List<RadioStation>, without: List<RadioStation>): List<RadioStation> {
        val seen = Seen()
        without.forEach(seen::add)
        return stations.filter(seen::add)
    }

    /** One station from each list in turn: the first of each, then the second of each, and so on. */
    private fun turns(lists: List<List<RadioStation>>): List<RadioStation> {
        val out = ArrayList<RadioStation>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (at in 0 until max) for (list in lists) list.getOrNull(at)?.let { out += it }
        return out
    }

    /** A station's uuid and the uuids folded into it, in lower case. */
    private fun idsOf(station: RadioStation): List<String> = (listOf(station.uuid) + station.alsoFiledAs).map { it.lowercase() }

    /** The ids already taken, each station by its uuid and the uuids folded into it, all in lower case. */
    private class Seen {
        private val ids = HashSet<String>()

        /** Takes [station] and returns true, or returns false when it is a station already taken. */
        fun add(station: RadioStation): Boolean {
            val all = idsOf(station)
            if (all.any { it in ids }) return false
            ids += all
            return true
        }

        /** Whether [station] is one already taken. */
        fun holds(station: RadioStation): Boolean = idsOf(station).any { it in ids }
    }

    /** A list of picks with no station twice, at most [most] long. */
    private class Picks(private val most: Int) {
        private val seen = Seen()
        val list = ArrayList<StationPick>()
        val full get() = list.size >= most

        /** Adds [station] and returns true, or returns false when the list is full or holds it already. */
        fun add(station: RadioStation, why: StationWhy): Boolean {
            if (full || !seen.add(station)) return false
            list += StationPick(station, why)
            return true
        }
    }
}
