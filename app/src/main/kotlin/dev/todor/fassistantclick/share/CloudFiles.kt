package dev.todor.fassistantclick.share

import org.json.JSONObject
import java.net.HttpURLConnection
import java.security.SecureRandom

/** A place several people share. Only its owner has the invite [code]. */
data class Space(val id: String, val name: String, val code: String?) {
    val owned: Boolean get() = code != null
}

data class Member(val uid: String, val email: String)

/**
 * One account's files and the spaces it belongs to.
 *
 *     users/{uid}                  touched on every change to the personal files
 *     users/{uid}/files/{name}     personal files, which nobody else can read
 *     users/{uid}/spaces/{space}   the spaces this account is in, so its other phones know
 *     spaces/{space}               the owner; touched on every change to its files
 *     spaces/{space}/files/{name}
 *     spaces/{space}/members/{uid}
 *     invites/{code}               which space a code opens
 */
class CloudFiles(private val account: Account, private val documents: Firebase.Documents) : Sync.Remote {

    /** As of the last [places]. */
    var spaces: List<Space> = emptyList()
        private set

    private val me = "users/${account.uid}"

    override fun places(): Map<String, String?> {
        val stamps = documents.list("$me/spaces").mapNotNull { entry ->
            val space = Space(entry.id(), entry.field("name"), entry.field("code").ifEmpty { null })
            stamp(space.id)?.let { space to it }
        }
        spaces = stamps.map { it.first }
        return mapOf(Path.PERSONAL to documents.get(me)?.version()) +
            stamps.associate { (space, stamp) -> space.id to stamp }
    }

    /** Null once this account is no longer in the space, which is then forgotten. */
    private fun stamp(space: String): String? {
        try {
            documents.get("spaces/$space")?.let { return it.version() }
        } catch (refused: Firebase.Refused) {
            // Refused can also mean that something is wrong with the rules. Only a membership that
            // is really gone may take the space away.
            if (refused.code != HttpURLConnection.HTTP_FORBIDDEN) throw refused
            if (documents.get("spaces/$space/members/${account.uid}") != null) throw refused
        }
        documents.commit(documents.delete("$me/spaces/$space"))
        return null
    }

    override fun list(place: String): Map<Path, Sync.Agreed> =
        documents.list("${root(place)}/files")
            .filter { it.id().matches(Path.validName) }
            .associate { Path(place, it.id()) to Sync.Agreed(it.version(), it.field("text")) }

    override fun write(path: Path, text: String, replacing: String?): String {
        val file = file(path)
        val field = "text" to text
        return change(
            path,
            if (replacing == null) documents.create(file, field) else documents.replace(file, replacing, field),
        )
    }

    override fun delete(path: Path, version: String) {
        change(path, documents.delete(file(path), version))
    }

    private fun change(path: Path, write: JSONObject): String = try {
        documents.commit(write, documents.touch(root(path.place), onlyExisting = path.place != Path.PERSONAL))
    } catch (refused: Firebase.Refused) {
        throw if (refused.reason in STALE) Sync.Stale() else refused
    }

    fun createSpace(name: String) {
        val space = random(20)
        val code = random(CODE_LENGTH)
        documents.commit(
            documents.create("spaces/$space", "owner" to account.uid),
            documents.create("spaces/$space/members/${account.uid}", "email" to account.email),
            documents.create("invites/$code", "space" to space, "name" to name),
            documents.create("$me/spaces/$space", "name" to name, "code" to code),
        )
    }

    /** False when no space has this [code]. */
    fun join(code: String): Boolean {
        val typed = code.uppercase().filter { it in ALPHABET }
        if (typed.length != CODE_LENGTH) return false
        val invite = documents.get("invites/$typed") ?: return false
        val space = invite.field("space")
        if (documents.get("$me/spaces/$space") != null) return true
        val member = "spaces/$space/members/${account.uid}"
        val entry = documents.create("$me/spaces/$space", "name" to invite.field("name"))
        if (documents.get(member) != null) {
            documents.commit(entry)
        } else {
            documents.commit(documents.create(member, "email" to account.email, "code" to typed), entry)
        }
        return true
    }

    fun leave(space: Space) {
        documents.commit(
            documents.delete("spaces/${space.id}/members/${account.uid}"),
            documents.delete("$me/spaces/${space.id}"),
        )
    }

    /** Everybody but the owner, who is the only one allowed to ask. */
    fun members(space: Space): List<Member> =
        documents.list("spaces/${space.id}/members")
            .map { Member(it.id(), it.field("email")) }
            .filter { it.uid != account.uid }

    /** The invite changes too, because the person removed still knows the old one. */
    fun remove(space: Space, member: Member) {
        documents.commit(documents.delete("spaces/${space.id}/members/${member.uid}"), *newCode(space))
    }

    fun changeCode(space: Space) {
        documents.commit(*newCode(space))
    }

    private fun newCode(space: Space): Array<JSONObject> {
        val code = random(CODE_LENGTH)
        return arrayOf(
            documents.delete("invites/${space.code}"),
            documents.create("invites/$code", "space" to space.id, "name" to space.name),
            documents.set("$me/spaces/${space.id}", "name" to space.name, "code" to code),
        )
    }

    /**
     * The members go first. A phone that has lost the space keeps its scripts, but one that is
     * still in it would take the files being cleared as deletions.
     */
    fun deleteSpace(space: Space) {
        val root = "spaces/${space.id}"
        val others = members(space).map { documents.delete("$root/members/${it.uid}") }
        val files = documents.list("$root/files").map { documents.delete("$root/files/${it.id()}") }
        (others + documents.delete("invites/${space.code}") + files).chunked(MAX_WRITES).forEach {
            documents.commit(*it.toTypedArray())
        }
        documents.commit(
            documents.delete("$root/members/${account.uid}"),
            documents.delete(root),
            documents.delete("$me/spaces/${space.id}"),
        )
    }

    private fun root(place: String) = if (place == Path.PERSONAL) me else "spaces/$place"

    private fun file(path: Path) = "${root(path.place)}/files/${path.name}"

    private fun JSONObject.id() = getString("name").substringAfterLast('/')

    private fun JSONObject.version() = getString("updateTime")

    private companion object {
        const val CODE_LENGTH = 12
        const val MAX_WRITES = 400

        /** Without the letters and digits that are easily taken for one another. */
        const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
        val STALE = setOf("ABORTED", "ALREADY_EXISTS", "FAILED_PRECONDITION", "NOT_FOUND")

        fun random(length: Int): String {
            val source = SecureRandom()
            return String(CharArray(length) { ALPHABET[source.nextInt(ALPHABET.length)] })
        }
    }
}
