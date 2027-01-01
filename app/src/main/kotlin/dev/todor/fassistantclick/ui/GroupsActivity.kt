package dev.todor.fassistantclick.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.widget.Toast
import dev.todor.fassistantclick.ClickService
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.script.Group
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.share.Cloud

/** Groups of scripts that run one after another, to make, change and run. */
class GroupsActivity : ScriptScreen() {

    override fun onResume() {
        super.onResume()
        Cloud.sync(this)
    }

    override fun render() {
        val groups = Store.allGroups(this)
        val content = verticalLayout()

        content.addView(
            button(getString(R.string.groups_new)) {
                val suggested = getString(R.string.groups_default_name, groups.size + 1)
                askForName(suggested, R.string.groups_name_hint) { name ->
                    val created = Group(id = Store.newId(), name = name)
                    Store.saveGroup(this, created)
                    edit(created)
                }
            }
        )

        if (groups.isEmpty()) {
            content.addView(spacer(8))
            content.addView(body(getString(R.string.groups_empty)))
        }
        groups.forEach { group ->
            content.addView(divider())
            content.addView(row(group))
        }

        setContentView(scrolling(content))
    }

    private fun row(group: Group): View = verticalLayout(0).apply {
        addView(body(group.name))
        // A script deleted since the group was made is left out.
        val names = group.scriptIds.mapNotNull { Store.find(this@GroupsActivity, it)?.name }
        addView(caption(if (names.isEmpty()) getString(R.string.groups_no_scripts) else names.joinToString(" → ")))
        placeLine(group.space)?.let { addView(caption(it)) }
        addView(
            horizontalLayout().apply {
                setPadding(0, dp(6), 0, dp(2))
                addView(smallButton(getString(R.string.editor_run)) { runGroup(group) })
                addView(smallButton(getString(R.string.scripts_edit)) { edit(group) })
                addView(
                    smallButton(getString(R.string.scripts_rename)) {
                        askForName(group.name, R.string.groups_name_hint) { name ->
                            // Read again, because a sync may have changed it while the name was typed.
                            Store.findGroup(this@GroupsActivity, group.id)
                                ?.let { Store.saveGroup(this@GroupsActivity, it.copy(name = name)) }
                            render()
                        }
                    }
                )
                addView(
                    smallButton(getString(R.string.common_delete)) {
                        AlertDialog.Builder(this@GroupsActivity)
                            .setMessage(deleteQuestion(group.name, group.space))
                            .setNegativeButton(R.string.common_cancel, null)
                            .setPositiveButton(R.string.common_delete) { _, _ ->
                                Store.deleteGroup(this@GroupsActivity, group.id)
                                render()
                            }
                            .show()
                    }
                )
            }
        )
        if (Cloud.signedIn(this@GroupsActivity)) {
            addView(
                horizontalLayout().apply {
                    addView(
                        smallButton(getString(R.string.place_move)) {
                            choosePlace(group.name, group.space) { move(group, it) }
                        }
                    )
                }
            )
        }
    }

    /** Its personal scripts go along to a space, because the others could not run it without them. */
    private fun move(group: Group, space: String?) {
        val latest = Store.findGroup(this, group.id) ?: return
        Store.saveGroup(this, latest.copy(space = space))
        if (space != null) {
            latest.scriptIds.distinct().mapNotNull { Store.find(this, it) }
                .filter { it.space == null }
                .forEach { Store.save(this, it.copy(space = space)) }
        }
        render()
    }

    private fun edit(group: Group) {
        startActivity(
            Intent(this, GroupEditorActivity::class.java).putExtra(GroupEditorActivity.EXTRA_GROUP_ID, group.id)
        )
    }
}

/** Steps aside once the run has started, so the app being automated is what is on screen. */
internal fun Activity.runGroup(group: Group) {
    val service = ClickService.instance
    if (service == null) {
        Toast.makeText(this, R.string.run_service_off, Toast.LENGTH_SHORT).show()
        return
    }
    service.startGroup(group, fromApp = true)
    if (service.runner.busy) moveTaskToBack(true)
}
