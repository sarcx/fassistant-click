package dev.todor.fassistantclick.share

/**
 * One round of bringing this phone and the shared space together, file by file.
 *
 * What both sides last agreed on is remembered per file. Comparing each side with that says who
 * changed it, and so which way it has to go. A change always beats a deletion.
 */
class Sync(
    private val remote: Remote,
    private val local: Local,
    private val merge: Merge,
    private val agreed: MutableMap<String, Agreed>,
    private val onAgreed: () -> Unit,
) {
    interface Remote {
        /** Every file's path and version. */
        fun list(): Map<String, String>
        fun read(version: String): String
        /** Returns the new version. Throws [Stale] when [replacing] is not the current one. */
        fun write(path: String, text: String, replacing: String?): String
        fun delete(path: String, version: String)
    }

    interface Local {
        fun files(): Map<String, String>
        /** Refuses, with false, when the file no longer reads [expected] or is being edited. */
        fun write(path: String, expected: String?, text: String?): Boolean
    }

    data class Agreed(val version: String, val text: String)

    /** Another phone wrote first. */
    class Stale : Exception()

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
        val theirs = remote.list()
        if (README !in theirs) {
            // A new or emptied space. Its missing files were not deleted by anybody.
            agreed.clear()
            onAgreed()
            remote.write(README, README_TEXT, replacing = null)
        }
        val mine = local.files()
        (mine.keys + theirs.keys + agreed.keys).forEach { path ->
            val id = PATH.matchEntire(path)?.groupValues?.get(1) ?: return@forEach
            file(path, id, mine[path], theirs[path], agreed[path])
        }
    }

    private fun file(path: String, id: String, mine: String?, version: String?, before: Agreed?) {
        val changedHere = mine != before?.text
        when {
            version == before?.version -> if (changedHere) push(path, mine, version)
            version == null -> when {
                mine == null -> agree(path, null)
                changedHere -> push(path, mine, null)
                local.write(path, mine, null) -> agree(path, null)
            }
            else -> {
                val theirs = merge.tidy(path, remote.read(version), id) ?: return
                val result = if (mine == null || !changedHere) {
                    Merge.Result(theirs)
                } else {
                    merge.merge(path, before?.text, mine, theirs)
                }
                if (result.text != mine && !local.write(path, mine, result.text)) return
                agree(path, Agreed(version, theirs))
                result.copy?.let { (copyId, text) ->
                    val copyPath = path.replace(id, copyId)
                    local.write(copyPath, null, text)
                    push(copyPath, text, null)
                }
                if (result.text != theirs) push(path, result.text, version)
            }
        }
    }

    private fun push(path: String, text: String?, version: String?) {
        if (text != null) {
            agree(path, Agreed(remote.write(path, text, version), text))
        } else if (version != null) {
            remote.delete(path, version)
            agree(path, null)
        }
    }

    private fun agree(path: String, on: Agreed?) {
        if (on == null) agreed.remove(path) else agreed[path] = on
        onAgreed()
    }

    private companion object {
        const val ATTEMPTS = 3
        const val README = "README.md"
        const val README_TEXT = "Scripts shared between phones by Fassistant Click. The app writes these files.\n"
        val PATH = Regex("(?:scripts|groups)/([A-Za-z0-9-]+)\\.json")
    }
}
