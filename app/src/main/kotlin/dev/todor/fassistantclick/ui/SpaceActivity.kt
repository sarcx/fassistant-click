package dev.todor.fassistantclick.ui

import android.app.AlertDialog
import android.content.Intent
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.share.Cloud
import dev.todor.fassistantclick.share.CloudFiles
import dev.todor.fassistantclick.share.Member

/** One shared space: what is in it, and for its owner who is in it. */
class SpaceActivity : ScriptScreen() {

    companion object {
        const val EXTRA_SPACE_ID = "spaceId"
    }

    private var members: List<Member>? = null
    private var message: String? = null

    override fun onResume() {
        super.onResume()
        loadMembers()
    }

    override fun onSynced(filesChanged: Boolean) = render()

    override fun render() {
        val space = Cloud.spaces(this).find { it.id == intent.getStringExtra(EXTRA_SPACE_ID) }
        if (space == null) {
            finish()
            return
        }
        title = space.name
        val content = verticalLayout()

        content.addView(heading(getString(R.string.space_contents)))
        val names = Store.all(this).filter { it.space == space.id }.map { it.name } +
            Store.allGroups(this).filter { it.space == space.id }.map { it.name }
        content.addView(body(names.joinToString("\n").ifEmpty { getString(R.string.space_empty) }))
        content.addView(caption(getString(R.string.space_move_hint)))

        if (space.code != null) {
            val code = space.code.chunked(4).joinToString("-")
            content.addView(heading(getString(R.string.space_invite)))
            content.addView(body(code))
            content.addView(caption(getString(R.string.space_invite_hint)))
            content.addView(
                button(getString(R.string.space_send_code)) {
                    val text = getString(R.string.space_invitation, space.name, code)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    startActivity(Intent.createChooser(send, null))
                }
            )
            content.addView(button(getString(R.string.space_new_code)) { change { it.changeCode(space) } })

            content.addView(heading(getString(R.string.space_members)))
            val others = members
            if (others != null && others.isEmpty()) content.addView(body(getString(R.string.space_no_members)))
            others.orEmpty().forEach { member ->
                content.addView(body(member.email))
                content.addView(
                    smallButton(getString(R.string.groups_remove)) {
                        confirm(getString(R.string.space_remove_question, member.email), R.string.groups_remove) {
                            change { it.remove(space, member) }
                        }
                    }
                )
            }
        }
        message?.let { content.addView(body(it)) }

        content.addView(spacer(16))
        val (label, question) = if (space.owned) {
            R.string.space_delete to R.string.space_delete_question
        } else {
            R.string.space_leave to R.string.space_leave_question
        }
        content.addView(
            button(getString(label)) {
                confirm(getString(question, space.name), label) {
                    change { if (space.owned) it.deleteSpace(space) else it.leave(space) }
                }
            }
        )
        setContentView(scrolling(content))
    }

    private fun loadMembers() {
        val space = Cloud.spaces(this).find { it.id == intent.getStringExtra(EXTRA_SPACE_ID) && it.owned } ?: return
        Cloud.withSpaces(this, { it.members(space) }) { found, problem ->
            members = found
            message = problem
            if (!isFinishing) render()
        }
    }

    private fun change(work: (CloudFiles) -> Unit) {
        message = getString(R.string.cloud_working)
        render()
        Cloud.withSpaces(this, work) { _, problem ->
            message = problem
            if (isFinishing) return@withSpaces
            render()
            if (problem == null) loadMembers()
        }
    }

    private fun confirm(question: String, actionRes: Int, action: () -> Unit) {
        AlertDialog.Builder(this)
            .setMessage(question)
            .setNegativeButton(R.string.common_cancel, null)
            .setPositiveButton(actionRes) { _, _ -> action() }
            .show()
    }
}
