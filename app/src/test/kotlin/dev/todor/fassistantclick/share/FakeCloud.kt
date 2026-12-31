package dev.todor.fassistantclick.share

/** The cloud without a network: who is in which space, and every place's files. */
class FakeCloud {
    val members = mutableMapOf<String, MutableSet<String>>()
    var writes = 0
        private set
    var lists = 0
        private set
    var beforeWrite: (() -> Unit)? = null

    private val files = mutableMapOf<String, MutableMap<String, Sync.Agreed>>()
    private val stamps = mutableMapOf<String, String>()

    fun wipe() {
        files.clear()
        stamps.clear()
    }

    fun account(name: String) = object : Sync.Remote {
        override fun places() = mapOf(Path.PERSONAL to stamps[key(Path.PERSONAL)]) +
            members.filterValues { name in it }.keys.associateWith { stamps[it] ?: "new" }

        override fun list(place: String): Map<Path, Sync.Agreed> {
            lists++
            return files[key(place)].orEmpty().mapKeys { Path(place, it.key) }
        }

        override fun write(path: Path, text: String, replacing: String?): String {
            beforeWrite?.also { beforeWrite = null }?.invoke()
            val written = Sync.Agreed("v${++writes}", text)
            current(path, replacing)[path.name] = written
            return written.version
        }

        override fun delete(path: Path, version: String) {
            current(path, version).remove(path.name)
        }

        private fun current(path: Path, version: String?): MutableMap<String, Sync.Agreed> {
            val place = files.getOrPut(key(path.place)) { mutableMapOf() }
            if (place[path.name]?.version != version) throw Sync.Stale()
            stamps[key(path.place)] = "s${stamps.size}-${System.nanoTime()}"
            return place
        }

        private fun key(place: String) = if (place == Path.PERSONAL) "me of $name" else place
    }
}
