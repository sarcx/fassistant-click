package dev.todor.fassistantclick.share

import dev.todor.fassistantclick.script.Codec
import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.script.Screen
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step

/** A phone's files, held in memory, and what its user does to them. */
class Phone(private val remote: Sync.Remote, val screen: Screen, private val name: String) : Sync.Local {
    /** By name only, as on a real phone: a script is in one place at a time. */
    val files = mutableMapOf<String, String>()
    val state = Sync.State()
    var editing: String? = null
    private var copies = 0

    override fun files() = files.map { (name, text) -> path(name, text) to shared(name, text) }.toMap()

    override fun write(path: Path, expected: String?, text: String?): Boolean {
        if (path.id == editing || files()[path] != expected) return false
        if (text == null) files.remove(path.name) else store(path, text)
        return true
    }

    override fun move(from: Path, expected: String, to: Path, text: String): Boolean {
        if (from.id == editing || files()[from] != expected) return false
        store(to, text)
        return true
    }

    fun sync() {
        val merge = Merge(screen, { "$name${++copies}" }) { "$it (other version)" }
        Sync(remote, this, merge, state) {}.run()
    }

    fun save(script: Script) = store(Path.script(script.space, script.id), Codec.encode(script, screen))

    fun script(id: String = "a") = Codec.script(files.getValue("scripts.$id"), screen)

    fun put(id: String, space: String?) = save(script(id).copy(space = space))

    fun move(step: Int, to: Pt) = change(step) { it.copy(points = listOf(to)) }

    fun delay(step: Int, ms: Long) = change(step) { it.copy(delayMs = ms) }

    private fun change(step: Int, edit: (Step) -> Step) =
        script().let { save(it.replacingStep(step, edit(it.steps[step]))) }

    private fun store(path: Path, text: String) {
        files[path.name] = Codec.onDisk(text, path.place.takeIf { it != Path.PERSONAL })
    }

    private fun path(name: String, text: String) =
        Path((if (isGroup(name)) Codec.group(text).space else Codec.script(text, screen).space) ?: Path.PERSONAL, name)

    private fun shared(name: String, text: String) =
        if (isGroup(name)) Codec.encode(Codec.group(text)) else Codec.encode(Codec.script(text, screen), screen)

    private fun isGroup(name: String) = name.startsWith("groups.")
}
