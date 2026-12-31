package dev.todor.fassistantclick.share

/**
 * One script or group in the cloud. [place] is [PERSONAL] or the id of a shared space, and [name]
 * is "scripts." or "groups." and the id, which stays the same when it moves to another place.
 */
data class Path(val place: String, val name: String) {
    val id: String get() = name.substringAfter('.')
    val isGroup: Boolean get() = name.startsWith(GROUPS)

    fun withId(id: String) = copy(name = name.substringBefore('.') + "." + id)

    companion object {
        const val PERSONAL = "me"
        private const val SCRIPTS = "scripts."
        private const val GROUPS = "groups."

        /** A name from the cloud becomes a file name here, so anything unusual is refused. */
        val validName = Regex("(?:scripts|groups)\\.[A-Za-z0-9-]+")

        fun script(space: String?, id: String) = Path(space ?: PERSONAL, SCRIPTS + id)
        fun group(space: String?, id: String) = Path(space ?: PERSONAL, GROUPS + id)
    }
}

/**
 * One round of bringing this phone and the cloud together, file by file.
 *
 * What both sides last agreed on is remembered per file. Comparing each side with that says who
 * changed it, and so which way it has to go. A change always beats a deletion.
 */
class Sync(
    private val remote: Remote,
    private val local: Local,
    private val merge: Merge,
    private val state: State,
    private val onState: () -> Unit,
) {
    interface Remote {
        /**
         * Every place this account can use, with a stamp that changes whenever any file in it
         * does, or null for a place never written to.
         */
        fun places(): Map<String, String?>
        fun list(place: String): Map<Path, Agreed>
        /** Returns the new version. Throws [Stale] when [replacing] is not the current one. */
        fun write(path: Path, text: String, replacing: String?): String
        fun delete(path: Path, version: String)
    }

    /** Both writes refuse, with false, when the file no longer reads [expected] or is being edited. */
    interface Local {
        fun files(): Map<Path, String>
        fun write(path: Path, expected: String?, text: String?): Boolean
        fun move(from: Path, expected: String, to: Path, text: String): Boolean
    }

    data class Agreed(val version: String, val text: String)

    /** What has to be remembered between rounds. */
    class State(
        val files: MutableMap<Path, Agreed> = mutableMapOf(),
        val stamps: MutableMap<String, String> = mutableMapOf(),
    )

    /** Another phone wrote first. */
    class Stale : Exception()

    private var mine = mutableMapOf<Path, String>()
    private var theirs = mapOf<String, Map<Path, Agreed>>()

    fun run() {
        repeat(ATTEMPTS - 1) {
            try {
                return round()
            } catch (_: Stale) {
                // Another phone got in between. Its change is in the next listing.
            }
        }
        round()
    }

    private fun round() {
        val places = remote.places()
        mine = local.files().toMutableMap()
        state.files.keys.removeAll { it.place !in places }
        state.stamps.keys.removeAll { it !in places }
        // An account's own place without a stamp was wiped, not emptied file by file.
        state.files.keys.removeAll { places[it.place] == null }
        keepFilesOfLostSpaces(places.keys)
        onState()

        // Listing a place costs a read per file, so one where nothing happened is skipped.
        theirs = places.filter { (place, stamp) -> stamp == null || stamp != state.stamps[place] || changedHere(place) }
            .mapValues { (place, _) -> remote.list(place) }
        val paths = (mine.keys + state.files.keys + theirs.values.flatMap { it.keys }).filter { it.place in theirs }
        val unfinished = paths.sortedBy { turn(it) }.filterNot { file(it) }.map { it.place }.toSet()

        theirs.keys.forEach { place ->
            val stamp = places[place]
            if (stamp != null && place !in unfinished) state.stamps[place] = stamp
        }
        onState()
    }

    /** Left, removed from or deleted, a space takes nothing away: its files here turn personal. */
    private fun keepFilesOfLostSpaces(places: Set<String>) {
        mine.filterKeys { it.place !in places }.forEach { (path, text) ->
            mine.remove(path)
            val kept = path.copy(place = Path.PERSONAL)
            if (local.move(path, text, kept, text)) mine[kept] = text
        }
    }

    private fun changedHere(place: String) =
        (mine.keys + state.files.keys).any { it.place == place && mine[it] != state.files[it]?.text }

    /**
     * Arrivals first, then what is here, then what is gone from here. A file that moved to another
     * place is then recognised as the same one before its old place looks like a deletion.
     */
    private fun turn(path: Path) = when {
        path in mine -> 1
        path in state.files -> 2
        else -> 0
    }

    /** Says whether the file is settled. One that is being edited is not, and waits. */
    private fun file(path: Path): Boolean {
        val here = mine[path]
        val before = state.files[path]
        val there = theirs.getValue(path.place)[path]
        val changedHere = here != before?.text
        return when {
            there?.version == before?.version -> {
                if (changedHere) push(path, here, there?.version)
                true
            }
            there == null -> when {
                here == null -> agree(path, null)
                // It moved, and the arrival at the other end could not be taken in yet.
                theirs.values.any { files -> files.keys.any { it.name == path.name } } -> false
                changedHere -> push(path, here, null)
                else -> local.write(path, here, null) && agree(path, null)
            }
            else -> takeIn(path, here, before, there)
        }
    }

    private fun takeIn(path: Path, here: String?, before: Agreed?, there: Agreed): Boolean {
        val text = merge.tidy(path, there.text) ?: return true
        val elsewhere = if (here == null) mine.keys.find { it.name == path.name } else null
        return when {
            elsewhere != null && before != null -> followMove(path, before, there, text, elsewhere)
            elsewhere != null -> {
                if (inCloud(elsewhere)) return false
                val mineThere = mine.getValue(elsewhere)
                val result = merge.merge(path, state.files[elsewhere]?.text, mineThere, text)
                if (!local.move(elsewhere, mineThere, path, result.text)) return false
                mine.remove(elsewhere)
                settle(path, result, Agreed(there.version, text))
            }
            else -> {
                val unchanged = here == null || here == before?.text
                val result = if (unchanged) Merge.Result(text) else merge.merge(path, before?.text, here!!, text)
                if (result.text != here && !local.write(path, here, result.text)) return false
                settle(path, result, Agreed(there.version, text))
            }
        }
    }

    /** This phone moved the file while another changed it, so the change goes to its new place. */
    private fun followMove(from: Path, before: Agreed, there: Agreed, text: String, to: Path): Boolean {
        val moved = mine.getValue(to)
        val result = merge.merge(to, before.text, moved, text)
        if (!local.write(to, moved, result.text)) return false
        mine[to] = result.text
        addCopy(to, result)
        push(to, result.text, state.files[to]?.version)
        return push(from, null, there.version)
    }

    private fun settle(path: Path, result: Merge.Result, on: Agreed): Boolean {
        mine[path] = result.text
        agree(path, on)
        addCopy(path, result)
        if (result.text != on.text) push(path, result.text, on.version)
        return true
    }

    private fun addCopy(path: Path, result: Merge.Result) {
        val (id, text) = result.copy ?: return
        local.write(path.withId(id), null, text)
        push(path.withId(id), text, null)
    }

    private fun inCloud(path: Path) = theirs[path.place]?.containsKey(path) ?: (path in state.files)

    private fun push(path: Path, text: String?, version: String?): Boolean {
        if (text != null) return agree(path, Agreed(remote.write(path, text, version), text))
        if (version != null) remote.delete(path, version)
        return agree(path, null)
    }

    private fun agree(path: Path, on: Agreed?): Boolean {
        if (on == null) state.files.remove(path) else state.files[path] = on
        onState()
        return true
    }

    private companion object {
        const val ATTEMPTS = 3
    }
}
