package dev.todor.fassistantclick.ui

import android.app.AlertDialog
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import dev.todor.fassistantclick.ClickService
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.script.Script
import dev.todor.fassistantclick.script.Store
import dev.todor.fassistantclick.share.Cloud

class ScriptsActivity : ScriptScreen() {

    override fun onResume() {
        super.onResume()
        Cloud.sync(this)
    }

    override fun render() {
        val scripts = Store.all(this)
        val loadedId = Store.loadedId(this)
        val content = verticalLayout()

        content.addView(
            button(getString(R.string.scripts_new)) {
                val suggested = getString(R.string.scripts_default_name, scripts.size + 1)
                askForName(suggested, R.string.scripts_name_hint) { name ->
                    val created = Store.create(this, name)
                    edit(created)
                }
            }
        )

        if (scripts.isEmpty()) {
            content.addView(spacer(8))
            content.addView(body(getString(R.string.scripts_empty)))
        } else {
            scripts.forEach { script ->
                content.addView(divider())
                content.addView(row(script, script.id == loadedId))
            }
        }

        setContentView(scrolling(content))
    }

    private fun row(script: Script, loaded: Boolean): View = verticalLayout(0).apply {
        addView(body(script.name))
        addView(caption(listOfNotNull(stepCount(script), placeLine(script.space)).joinToString(" · ")))
        addView(
            horizontalLayout().apply {
                setPadding(0, dp(6), 0, dp(2))
                if (loaded) {
                    addView(badge(getString(R.string.scripts_loaded), getColor(R.color.badge_good)))
                    addView(spacerWidth(dp(8)))
                } else {
                    addView(
                        smallButton(getString(R.string.scripts_load)) {
                            Store.setLoadedId(this@ScriptsActivity, script.id)
                            ClickService.instance?.refresh()
                            render()
                        }
                    )
                }
                addView(smallButton(getString(R.string.scripts_edit)) { edit(script) })
                addView(
                    smallButton(getString(R.string.scripts_rename)) {
                        askForName(script.name, R.string.scripts_name_hint) { name ->
                            // Read again, because a sync may have changed it while the name was typed.
                            Store.find(this@ScriptsActivity, script.id)
                                ?.let { Store.save(this@ScriptsActivity, it.copy(name = name)) }
                            render()
                        }
                    }
                )
            }
        )
        addView(
            horizontalLayout().apply {
                if (Cloud.signedIn(this@ScriptsActivity)) {
                    addView(
                        smallButton(getString(R.string.place_move)) {
                            choosePlace(script.name, script.space) { space ->
                                Store.find(this@ScriptsActivity, script.id)
                                    ?.let { Store.save(this@ScriptsActivity, it.copy(space = space)) }
                                render()
                            }
                        }
                    )
                }
                addView(
                    smallButton(getString(R.string.scripts_duplicate)) {
                        Store.create(
                            this@ScriptsActivity,
                            getString(R.string.scripts_copy_name, script.name),
                            copyOf = script,
                        )
                        render()
                    }
                )
                addView(
                    smallButton(getString(R.string.common_delete)) {
                        AlertDialog.Builder(this@ScriptsActivity)
                            .setMessage(deleteQuestion(script.name, script.space))
                            .setNegativeButton(R.string.common_cancel, null)
                            .setPositiveButton(R.string.common_delete) { _, _ ->
                                // Only when it was the panel's, so an unsaved new script there survives.
                                val wasLoaded = Store.loadedId(this@ScriptsActivity) == script.id
                                Store.delete(this@ScriptsActivity, script.id)
                                if (wasLoaded) ClickService.instance?.refresh()
                                render()
                            }
                            .show()
                    }
                )
            }
        )
    }

    private fun edit(script: Script) {
        startActivity(
            Intent(this, ScriptEditorActivity::class.java)
                .putExtra(ScriptEditorActivity.EXTRA_SCRIPT_ID, script.id)
        )
    }

    private fun spacerWidth(width: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
}
