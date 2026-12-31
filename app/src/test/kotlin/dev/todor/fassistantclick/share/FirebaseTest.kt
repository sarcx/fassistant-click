package dev.todor.fassistantclick.share

import dev.todor.fassistantclick.script.Pt
import dev.todor.fassistantclick.script.Screen
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The real requests and the real access rules, against Firebase's emulator. Skipped without one:
 *
 *     firebase emulators:exec --project demo-fclick "./gradlew :app:testDebugUnitTest --rerun-tasks"
 */
class FirebaseTest {
    private val storeHost = System.getenv("FIRESTORE_EMULATOR_HOST")
    private val authHost = System.getenv("FIREBASE_AUTH_EMULATOR_HOST")
    private val firebase = Firebase(
        "demo-fclick",
        "any",
        "http://$authHost/identitytoolkit.googleapis.com",
        "http://$authHost/securetoken.googleapis.com",
        "http://$storeHost",
    )

    private inner class User(name: String) {
        val account = firebase.signUp("$name-${System.nanoTime()}@example.com", "secret123")
        val documents = firebase.store(account)
        val cloud = CloudFiles(account, documents)
        val phone = Phone(cloud, Screen(1080, 2400), name)

        fun space(): Space {
            cloud.places()
            return cloud.spaces.single()
        }
    }

    @Before
    fun needsTheEmulator() = assumeTrue(storeHost != null && authHost != null)

    private fun refused(work: () -> Unit) {
        try {
            work()
        } catch (refused: Firebase.Refused) {
            assertEquals(403, refused.code)
            return
        }
        fail("should have been refused")
    }

    private fun script(id: String = "a") =
        Script(id, "Вход", listOf(Step(points = listOf(Pt(540f, 1200.5f)))), createdAt = 1)

    /** An owner and a member of one space with one script in it. */
    private fun team(): Pair<User, User> {
        val owner = User("owner")
        val member = User("member")
        owner.cloud.createSpace("Team")
        assertTrue(member.cloud.join(owner.space().code!!.lowercase()))
        owner.phone.save(script().copy(space = owner.space().id))
        owner.phone.sync()
        member.phone.sync()
        return owner to member
    }

    @Test
    fun signingInAgainGivesTheSameFiles() {
        val user = User("todor")
        user.phone.save(script())
        user.phone.sync()
        val again = firebase.signIn(user.account.email, "secret123")
        val second = Phone(CloudFiles(again, firebase.store(again)), Screen(1080, 2400), "second")
        second.sync()
        assertEquals("Вход", second.script().name)
        second.delay(0, 900)
        second.sync()
        user.phone.sync()
        assertEquals(900L, user.phone.script().steps[0].delayMs)
        second.files.clear()
        second.sync()
        user.phone.sync()
        assertTrue(user.phone.files.isEmpty())
    }

    @Test
    fun aWrongPasswordIsNamed() {
        val user = User("todor")
        try {
            firebase.signIn(user.account.email, "wrong-one")
            fail("should have been refused")
        } catch (refused: Firebase.Refused) {
            assertTrue(refused.reason, refused.reason in setOf("INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS"))
        }
    }

    @Test
    fun membersEditTheSameScript() {
        val (owner, member) = team()
        assertEquals("Вход", member.phone.script().name)
        member.phone.delay(0, 900)
        member.phone.sync()
        owner.phone.sync()
        assertEquals(900L, owner.phone.script().steps[0].delayMs)
        assertNull("only the owner has the code", member.space().code)
    }

    @Test
    fun aStaleWriteIsNoticed() {
        val user = User("todor")
        val path = Path.script(null, "a")
        val first = user.cloud.write(path, "one", null)
        user.cloud.write(path, "two", first)
        listOf(first, null).forEach { version ->
            try {
                user.cloud.write(path, "three", version)
                fail("should have been stale")
            } catch (_: Sync.Stale) {
            }
        }
        assertEquals("two", user.cloud.list(Path.PERSONAL).getValue(path).text)
    }

    @Test
    fun strangersSeeAndChangeNothing() {
        val (owner, member) = team()
        val stranger = User("stranger")
        val space = owner.space().id
        owner.phone.save(script("b"))
        owner.phone.sync()
        val mine = "users/${owner.account.uid}"
        val documents = stranger.documents
        refused { documents.list("$mine/files") }
        refused { documents.get("$mine/files/scripts.b") }
        refused { member.documents.get("$mine/files/scripts.b") }
        refused { member.documents.list("$mine/spaces") }
        refused { documents.get("spaces/$space") }
        refused { documents.list("spaces") }
        refused { documents.list("spaces/$space/files") }
        refused { documents.list("spaces/$space/members") }
        refused { member.documents.list("spaces/$space/members") }
        refused { documents.list("invites") }
        refused { stranger.cloud.write(Path.script(space, "x"), "x", null) }
        refused { documents.commit(documents.set("$mine/files/scripts.b", "text" to "x")) }
        refused { member.documents.commit(member.documents.set("spaces/$space", "owner" to member.account.uid)) }
        refused { member.documents.commit(member.documents.delete("spaces/$space")) }
        refused { member.documents.commit(member.documents.delete("spaces/$space/members/${owner.account.uid}")) }
    }

    @Test
    fun joiningTakesTheRightCode() {
        val (owner, _) = team()
        val stranger = User("stranger")
        val space = owner.space().id
        assertFalse(stranger.cloud.join("ABCDEFGHJKMN"))
        assertFalse(stranger.cloud.join("nonsense"))
        stranger.cloud.createSpace("Decoy")
        val decoy = stranger.space().code!!
        val member = "spaces/$space/members/${stranger.account.uid}"
        val email = "email" to stranger.account.email
        refused { stranger.documents.commit(stranger.documents.create(member, email)) }
        refused { stranger.documents.commit(stranger.documents.create(member, email, "code" to decoy)) }
        refused {
            val posing = "email" to owner.account.email
            stranger.documents.commit(stranger.documents.create(member, posing, "code" to owner.space().code!!))
        }
        refused {
            stranger.documents.commit(stranger.documents.create("invites/MINE", "space" to space, "name" to "x"))
        }
    }

    @Test
    fun someoneRemovedIsOutAndTheOldCodeIsDead() {
        val (owner, member) = team()
        val oldCode = owner.space().code!!
        val listed = owner.cloud.members(owner.space()).single()
        assertEquals(member.account.email, listed.email)
        owner.cloud.remove(owner.space(), listed)
        assertFalse(member.cloud.join(oldCode))
        member.phone.sync()
        assertNull(member.phone.script().space)
        assertTrue(member.cloud.spaces.isEmpty())
        assertTrue(User("new").cloud.join(owner.space().code!!))
    }

    @Test
    fun leavingAndDeletingKeepEverybodysScripts() {
        val (owner, member) = team()
        member.cloud.leave(member.space())
        member.phone.sync()
        assertNull(member.phone.script().space)

        assertTrue(member.cloud.join(owner.space().code!!))
        member.phone.sync()
        owner.cloud.deleteSpace(owner.space())
        listOf(owner, member).forEach {
            it.phone.sync()
            assertNull(it.phone.script().space)
            assertTrue(it.cloud.spaces.isEmpty())
        }
    }
}
