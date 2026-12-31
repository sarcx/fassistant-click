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

    private val cloud = FakeCloud()
    private val small = Phone(cloud.account("todor"), Screen(720, 1600), "small")
    private val large = Phone(cloud.account("todor"), Screen(1080, 2400), "large")
    private val twin = Phone(cloud.account("todor"), Screen(1080, 2400), "twin")
    private val friend = Phone(cloud.account("friend"), Screen(1080, 2400), "friend")

    private fun shareInSpace() {
        shareOne()
        moveToSpace()
    }

    private fun moveToSpace() {
        cloud.members["team"] = mutableSetOf("todor", "friend")
        small.sync()
        small.put("a", "team")
        listOf(small, large, friend).forEach { it.sync() }
    }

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
        val writes = cloud.writes
        large.sync()
        small.sync()
        large.save(large.script())
        val before = large.files()
        large.sync()
        assertEquals(before, large.files())
        assertEquals(writes, cloud.writes)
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
        cloud.wipe()
        small.sync()
        assertEquals(1, small.files.size)
        large.files.clear()
        large.state.files.clear()
        large.sync()
        assertEquals("Login", large.script().name)
    }

    @Test
    fun aPhoneThatWritesInBetweenIsNotOverwritten() {
        shareOne()
        large.move(0, Pt(500f, 1000f))
        small.delay(0, 900)
        cloud.beforeWrite = { small.sync() }
        large.sync()
        assertEquals(900L, large.script().steps[0].delayMs)
        assertEquals(listOf(Pt(500f, 1000f)), large.script().steps[0].points)
    }

    @Test
    fun aScriptWithUnsavedEditsWaits() {
        shareOne()
        small.delay(0, 900)
        small.sync()
        large.editing = "a"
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
        cloud.account("todor").write(Path.script(null, "broken"), "not json", null)
        large.sync()
        assertEquals("Login", large.script().name)
        assertNull(large.files["scripts.broken"])
    }

    @Test
    fun groupsAreShared() {
        small.files["groups.g"] = Codec.encode(Group("g", "Morning", listOf("a"), createdAt = 1))
        small.sync()
        large.sync()
        assertEquals(listOf("a"), Codec.group(large.files.getValue("groups.g")).scriptIds)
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

    @Test
    fun personalScriptsStayWithTheirOwner() {
        cloud.members["team"] = mutableSetOf("todor", "friend")
        shareOne()
        friend.sync()
        assertTrue(friend.files.isEmpty())
    }

    @Test
    fun aScriptMovedToASpaceReachesItsMembersAndKeepsItsPositions() {
        shareOne()
        large.move(0, Pt(500f, 1000f))
        large.sync()
        moveToSpace()
        assertEquals("team", friend.script().space)
        assertEquals("team", large.script().space)
        assertEquals(1, large.files.size)
        assertEquals(listOf(Pt(500f, 1000f)), large.script().steps[0].points)
        friend.delay(0, 900)
        friend.sync()
        small.sync()
        assertEquals(900L, small.script().steps[0].delayMs)
    }

    @Test
    fun aScriptTakenBackLeavesTheOthers() {
        shareInSpace()
        large.put("a", null)
        listOf(large, small, friend).forEach { it.sync() }
        assertTrue(friend.files.isEmpty())
        assertNull(small.script().space)
    }

    @Test
    fun anEditMadeWhileAnotherPhoneMovesTheScriptFollowsIt() {
        cloud.members["team"] = mutableSetOf("todor", "friend")
        shareOne()
        large.delay(0, 900)
        small.put("a", "team")
        small.sync()
        large.sync()
        small.sync()
        assertEquals("team", small.script().space)
        assertEquals(900L, small.script().steps[0].delayMs)
        assertEquals(1, large.files.size)
    }

    @Test
    fun aScriptMovedHereAndEditedElsewhereKeepsBoth() {
        cloud.members["team"] = mutableSetOf("todor", "friend")
        shareOne()
        small.put("a", "team")
        large.delay(0, 900)
        large.sync()
        small.sync()
        listOf(large, friend).forEach { it.sync() }
        listOf(small, large, friend).forEach {
            assertEquals("team", it.script().space)
            assertEquals(900L, it.script().steps[0].delayMs)
            assertEquals(1, it.files.size)
        }
    }

    @Test
    fun aMovedScriptBeingEditedWaitsAndThenFollows() {
        cloud.members["team"] = mutableSetOf("todor", "friend")
        shareOne()
        small.put("a", "team")
        small.sync()
        large.editing = "a"
        large.sync()
        assertNull(large.script().space)
        large.delay(0, 900)
        large.sync()
        large.editing = null
        large.sync()
        small.sync()
        assertEquals("team", small.script().space)
        assertEquals(900L, small.script().steps[0].delayMs)
        assertEquals(1, small.files.size)
    }

    @Test
    fun losingASpaceKeepsItsScriptsAsPersonal() {
        shareInSpace()
        cloud.members.getValue("team").remove("friend")
        friend.sync()
        assertNull(friend.script().space)
        friend.delay(0, 900)
        friend.sync()
        small.sync()
        assertEquals(300L, small.script().steps[0].delayMs)
        assertEquals("team", small.script().space)
    }

    @Test
    fun aPlaceWhereNothingHappenedIsNotListedAgain() {
        shareInSpace()
        listOf(small, large).forEach { it.sync() }
        val lists = cloud.lists
        listOf(small, large).forEach { it.sync() }
        assertEquals(lists, cloud.lists)
    }
}
