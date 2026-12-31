package dev.todor.fassistantclick.share

import dev.todor.fassistantclick.script.Codec
import dev.todor.fassistantclick.script.Group
import dev.todor.fassistantclick.script.Kind
import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.script.Screen
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncTest {

    private class Repo : Sync.Remote {
        val files = mutableMapOf<String, Pair<String, String>>()
        var writes = 0
        var beforeWrite: (() -> Unit)? = null
        private val texts = mutableMapOf<String, String>()

        override fun list() = files.mapValues { it.value.first }
        override fun read(version: String) = texts.getValue(version)

        override fun write(path: String, text: String, replacing: String?): String {
            beforeWrite?.also { beforeWrite = null }?.invoke()
            if (files[path]?.first != replacing) throw Sync.Stale()
            val version = "v${++writes}"
            texts[version] = text
            files[path] = version to text
            return version
        }

        override fun delete(path: String, version: String) {
            if (files[path]?.first != version) throw Sync.Stale()
            files.remove(path)
        }
    }

    private class Phone(private val repo: Repo, val screen: Screen, private val name: String) : Sync.Local {
        val files = mutableMapOf<String, String>()
        val agreed = mutableMapOf<String, Sync.Agreed>()
        var editing: String? = null
        private var copies = 0

        override fun files() = files.toMap()

        override fun write(path: String, expected: String?, text: String?): Boolean {
            if (path == editing || files[path] != expected) return false
            if (text == null) files.remove(path) else files[path] = text
            return true
        }

        fun sync() {
            val merge = Merge(screen, { "$name${++copies}" }) { "$it (other version)" }
            Sync(repo, this, merge, agreed) {}.run()
        }

        fun save(script: Script) {
            files["scripts/${script.id}.json"] = Codec.encode(script, screen)
        }

        fun script(id: String = "a") = Codec.script(files.getValue("scripts/$id.json"), screen)

        fun move(step: Int, to: Pt) = change(step) { it.copy(points = listOf(to)) }

        fun delay(step: Int, ms: Long) = change(step) { it.copy(delayMs = ms) }

        private fun change(step: Int, edit: (Step) -> Step) =
            script().let { save(it.replacingStep(step, edit(it.steps[step]))) }
    }

    private val repo = Repo()
    private val small = Phone(repo, Screen(720, 1600), "small")
    private val large = Phone(repo, Screen(1080, 2400), "large")
    private val twin = Phone(repo, Screen(1080, 2400), "twin")

    private fun shareOne() {
        val steps = listOf(Step(points = listOf(Pt(360f, 800f))), Step(points = listOf(Pt(72f, 160f))))
        small.save(Script("a", "Login", steps, createdAt = 1))
        small.sync()
        large.sync()
    }

    @Test
    fun aNewScriptArrivesScaledToTheOtherScreen() {
        shareOne()
        assertEquals(listOf(Pt(540f, 1200f)), large.script().steps[0].points)
    }

    @Test
    fun nothingIsWrittenWhenNothingChanged() {
        shareOne()
        val writes = repo.writes
        large.sync()
        small.sync()
        large.save(large.script())
        val before = large.files()
        large.sync()
        assertEquals(before, large.files())
        assertEquals(writes, repo.writes)
    }

    @Test
    fun movingAPointStaysOnThatKindOfScreen() {
        shareOne()
        large.move(0, Pt(500f, 1000f))
        large.sync()
        small.sync()
        twin.sync()
        assertEquals(listOf(Pt(360f, 800f)), small.script().steps[0].points)
        assertEquals(listOf(Pt(500f, 1000f)), twin.script().steps[0].points)
    }

    @Test
    fun anEditOnEitherPhoneReachesTheOtherAndKeepsItsPositions() {
        shareOne()
        large.move(0, Pt(500f, 1000f))
        large.sync()
        small.delay(0, 900)
        small.sync()
        large.sync()
        assertEquals(900L, large.script().steps[0].delayMs)
        assertEquals(listOf(Pt(500f, 1000f)), large.script().steps[0].points)
        large.delay(1, 700)
        large.sync()
        small.sync()
        assertEquals(700L, small.script().steps[1].delayMs)
    }

    @Test
    fun pointsMovedOnBothPhonesAtOnceAreBothKept() {
        shareOne()
        large.move(0, Pt(500f, 1000f))
        small.move(0, Pt(300f, 700f))
        large.sync()
        small.sync()
        large.sync()
        assertEquals(listOf(Pt(500f, 1000f)), large.script().steps[0].points)
        assertEquals(listOf(Pt(300f, 700f)), small.script().steps[0].points)
        assertEquals(1, small.files.size)
    }

    @Test
    fun aPointMovedWhileTheOtherPhoneChangesTheStepsIsKept() {
        shareOne()
        large.move(1, Pt(100f, 200f))
        small.script().let { small.save(it.copy(steps = listOf(Step(kind = Kind.BACK)) + it.steps)) }
        small.sync()
        large.sync()
        assertEquals(3, large.script().steps.size)
        assertEquals(listOf(Pt(100f, 200f)), large.script().steps[2].points)
    }

    @Test
    fun stepsChangedOnBothPhonesAtOnceBecomeTwoScripts() {
        shareOne()
        small.delay(0, 900)
        large.delay(0, 500)
        small.sync()
        large.sync()
        small.sync()
        assertEquals(900L, large.script().steps[0].delayMs)
        assertEquals(500L, small.script("large1").steps[0].delayMs)
        assertEquals("Login (other version)", small.script("large1").name)
        assertEquals(small.files.keys, large.files.keys)
    }

    @Test
    fun aDeletionReachesTheOtherPhone() {
        shareOne()
        small.files.clear()
        small.sync()
        large.sync()
        assertTrue(large.files.isEmpty())
    }

    @Test
    fun anEditBeatsADeletionWhicheverSyncsFirst() {
        shareOne()
        small.files.clear()
        large.delay(0, 500)
        small.sync()
        large.sync()
        small.sync()
        assertEquals(500L, small.script().steps[0].delayMs)

        large.files.clear()
        small.delay(0, 600)
        small.sync()
        large.sync()
        assertEquals(600L, large.script().steps[0].delayMs)
    }

    @Test
    fun anEmptiedSpaceIsFilledAgainAndDeletesNothing() {
        shareOne()
        repo.files.clear()
        small.sync()
        assertEquals(1, small.files.size)
        assertTrue("scripts/a.json" in repo.files)
    }

    @Test
    fun aPhoneThatWritesInBetweenIsNotOverwritten() {
        shareOne()
        large.move(0, Pt(500f, 1000f))
        small.delay(0, 900)
        repo.beforeWrite = { small.sync() }
        large.sync()
        assertEquals(900L, large.script().steps[0].delayMs)
        assertEquals(listOf(Pt(500f, 1000f)), large.script().steps[0].points)
    }

    @Test
    fun aScriptWithUnsavedEditsWaits() {
        shareOne()
        small.delay(0, 900)
        small.sync()
        large.editing = "scripts/a.json"
        large.sync()
        assertEquals(300L, large.script().steps[0].delayMs)
        large.editing = null
        large.move(0, Pt(500f, 1000f))
        large.sync()
        assertEquals(900L, large.script().steps[0].delayMs)
        assertEquals(listOf(Pt(500f, 1000f)), large.script().steps[0].points)
    }

    @Test
    fun anUnreadableFileIsLeftAlone() {
        shareOne()
        repo.files["scripts/a.json"] = repo.write("scripts/broken.json", "not json", null) to "not json"
        large.sync()
        assertEquals("Login", large.script().name)
        assertNull(large.files["scripts/broken.json"])
    }

    @Test
    fun groupsAreShared() {
        small.files["groups/g.json"] = Codec.encode(Group("g", "Morning", listOf("a"), createdAt = 1))
        small.sync()
        large.sync()
        assertEquals(listOf("a"), Codec.group(large.files.getValue("groups/g.json")).scriptIds)
    }

    @Test
    fun aScriptMadeWithThePhoneOnItsSideIsScaledThatWay() {
        small.save(Script("a", "Game", listOf(Step(points = listOf(Pt(1500f, 360f)))), createdAt = 1))
        small.sync()
        twin.sync()
        assertEquals(listOf(Pt(2250f, 540f)), twin.script().steps[0].points)
    }

    @Test
    fun aScriptSavedByAnOlderVersionKeepsItsPoints() {
        val old = """{"id":"a","name":"Old","steps":[{"kind":"TAP","points":[{"x":10,"y":20}]}]}"""
        val read = Codec.script(old, small.screen)
        assertEquals(listOf(Pt(10f, 20f)), read.steps[0].points)
        val written = Codec.encode(read, small.screen)
        assertEquals(written, Codec.encode(Codec.script(written, large.screen), large.screen))
    }
}
