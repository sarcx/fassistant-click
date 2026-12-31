package dev.todor.fassistantclick.ui

import android.app.AlertDialog
import android.os.Bundle
import android.widget.CheckBox
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.script.Group
import dev.todor.fassistantclick.script.Store

/** One group: which scripts it runs, in what order, and whether it starts over at the end. */
class GroupEditorActivity : ScriptScreen() {

    companion object {
        const val EXTRA_GROUP_ID = "groupId"
    }

    private var groupId = ""

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        groupId = intent.getStringExtra(EXTRA_GROUP_ID).orEmpty()
    }

    override fun render() {
        val group = Store.findGroup(this, groupId)
        if (group == null) {
            finish()
            return
        }
        title = group.name
        val content = verticalLayout()

        content.addView(heading(getString(R.string.groups_scripts)))
        if (group.scriptIds.isEmpty()) content.addView(body(getString(R.string.groups_no_scripts)))
        group.scriptIds.forEachIndexed { index, id ->
            val script = Store.find(this, id)
            content.addView(
                body(
                    getString(
                        R.string.editor_step_line,
                        index + 1,
                        script?.name ?: getString(R.string.groups_script_gone),
                    )
                )
            )
            if (script != null) content.addView(caption(stepCount(script)))
            content.addView(
                horizontalLayout().apply {
                    setPadding(0, dp(6), 0, dp(2))
                    if (index > 0) addView(smallButton(getString(R.string.editor_up)) { move(group, index, index - 1) })
                    if (index < group.scriptIds.size - 1) {
                        addView(smallButton(getString(R.string.editor_down)) { move(group, index, index + 1) })
                    }
                    addView(
                        smallButton(getString(R.string.groups_remove)) {
                            save(group.copy(scriptIds = group.scriptIds.filterIndexed { at, _ -> at != index }))
                        }
                    )
                }
            )
            content.addView(divider())
        }

        content.addView(button(getString(R.string.groups_add_script)) { addScript(group) })

        content.addView(
            CheckBox(this).apply {
                text = getString(R.string.step_list_start_over)
                isChecked = group.startOver
                setOnCheckedChangeListener { _, checked -> save(group.copy(startOver = checked)) }
            }
        )
        content.addView(caption(getString(R.string.groups_start_over_hint)))

        content.addView(spacer(16))
        content.addView(button(getString(R.string.editor_run)) { runGroup(group) })

        setContentView(scrolling(content))
    }

    private fun addScript(group: Group) {
        val scripts = Store.all(this)
        if (scripts.isEmpty()) {
            AlertDialog.Builder(this)
                .setMessage(R.string.scripts_empty)
                .setPositiveButton(R.string.common_close, null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.groups_add_script)
            .setItems(scripts.map { it.name }.toTypedArray()) { _, picked ->
                // Read again, because a sync may have changed it while the list was open.
                Store.findGroup(this, groupId)?.let { save(it.copy(scriptIds = it.scriptIds + scripts[picked].id)) }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun move(group: Group, from: Int, to: Int) {
        val ids = group.scriptIds.toMutableList()
        ids.add(to, ids.removeAt(from))
        save(group.copy(scriptIds = ids))
    }

    private fun save(group: Group) {
        Store.saveGroup(this, group)
        render()
    }
}
