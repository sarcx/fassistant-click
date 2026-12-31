package dev.todor.fassistantclick.ui

import android.text.InputType
import android.widget.EditText
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.share.Space

/** Connects this phone to the scripts it shares with the others. */
class SpaceActivity : SubScreen() {

    private var connecting = false
    private var problem: String? = null
    private var typedRepo = ""
    private var typedKey = ""

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSynced(filesChanged: Boolean) {
        if (Space.connected(this)) render()
    }

    private fun render() {
        val content = verticalLayout()
        content.addView(body(getString(R.string.space_about)))

        val repo = Space.repo(this)
        if (repo != null) {
            content.addView(heading(getString(R.string.space_connected, repo)))
            content.addView(body(Space.status ?: getString(R.string.space_syncing)))
            content.addView(button(getString(R.string.space_sync_now)) { Space.sync(this) })
            content.addView(
                button(getString(R.string.space_disconnect)) {
                    Space.disconnect(this)
                    render()
                }
            )
            content.addView(caption(getString(R.string.space_disconnect_hint)))
            setContentView(scrolling(content))
            return
        }

        val repoField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            hint = getString(R.string.space_repo_hint)
            setText(typedRepo)
        }
        val keyField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = getString(R.string.space_key_hint)
            setText(typedKey)
        }
        content.addView(heading(getString(R.string.space_setup)))
        content.addView(caption(getString(R.string.space_setup_steps)))
        content.addView(repoField)
        content.addView(keyField)
        if (connecting) {
            content.addView(body(getString(R.string.space_connecting)))
        } else {
            content.addView(
                button(getString(R.string.space_connect)) {
                    typedRepo = repoField.text.toString().trim().removePrefix("https://github.com/").trim('/')
                    typedKey = keyField.text.toString().trim()
                    connect()
                }
            )
        }
        problem?.let { content.addView(body(it)) }
        content.addView(caption(getString(R.string.space_uploads_hint)))
        setContentView(scrolling(content))
    }

    private fun connect() {
        if (!typedRepo.matches(Regex("[\\w.-]+/[\\w.-]+")) || typedKey.isEmpty()) {
            problem = getString(R.string.space_missing)
            render()
            return
        }
        connecting = true
        problem = null
        render()
        Space.connect(this, typedRepo, typedKey) { found ->
            connecting = false
            problem = found
            if (found == null) typedKey = ""
            render()
        }
    }
}
