package dev.todor.fassistantclick.ui

import android.app.AlertDialog
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import dev.todor.fassistantclick.R
import dev.todor.fassistantclick.share.Cloud

/** Signing in, so the scripts follow the account, and the spaces it shares with other people. */
class AccountActivity : SubScreen() {

    private var working = false
    private var message: String? = null
    private var typedEmail = ""
    private var typedPassword = ""

    override fun onResume() {
        super.onResume()
        render()
        Cloud.sync(this)
    }

    override fun onSynced(filesChanged: Boolean) {
        if (Cloud.signedIn(this)) render()
    }

    private fun render() {
        val content = verticalLayout()
        val email = Cloud.email(this)
        if (email == null) signedOut(content) else signedIn(content, email)
        setContentView(scrolling(content))
    }

    private fun signedOut(content: LinearLayout) {
        content.addView(body(getString(R.string.cloud_about)))
        val emailField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            hint = getString(R.string.cloud_email)
            setText(typedEmail)
        }
        val passwordField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = getString(R.string.cloud_password)
            setText(typedPassword)
        }
        content.addView(emailField)
        content.addView(passwordField)

        fun start(work: (done: (String?) -> Unit) -> Unit, success: String?) {
            typedEmail = emailField.text.toString().trim()
            typedPassword = passwordField.text.toString()
            run(work, success)
        }
        if (!working) {
            val ways = listOf(R.string.cloud_sign_in to false, R.string.cloud_create_account to true)
            ways.forEach { (label, newAccount) ->
                content.addView(
                    button(getString(label)) {
                        start({ done -> Cloud.signIn(this, typedEmail, typedPassword, newAccount, done) }, null)
                    }
                )
            }
            content.addView(
                button(getString(R.string.cloud_forgot)) {
                    val sent = getString(R.string.cloud_reset_sent)
                    start({ done -> Cloud.sendPasswordReset(this, typedEmail, done) }, sent)
                }
            )
        }
        showProgress(content)
        content.addView(caption(getString(R.string.cloud_uploads_hint)))
    }

    private fun signedIn(content: LinearLayout, email: String) {
        content.addView(heading(email))
        content.addView(body(Cloud.status ?: getString(R.string.cloud_syncing)))
        content.addView(button(getString(R.string.cloud_sync_now)) { Cloud.sync(this) })

        content.addView(heading(getString(R.string.cloud_spaces)))
        content.addView(caption(getString(R.string.cloud_spaces_about)))
        Cloud.spaces(this).forEach { space ->
            content.addView(
                button(space.name) {
                    startActivity(
                        Intent(this, SpaceActivity::class.java).putExtra(SpaceActivity.EXTRA_SPACE_ID, space.id)
                    )
                }
            )
        }
        content.addView(divider())
        if (!working) {
            content.addView(
                button(getString(R.string.cloud_new_space)) {
                    askForName(getString(R.string.cloud_space_default), R.string.cloud_space_name) { name ->
                        run(
                            { done -> Cloud.withSpaces(this, { it.createSpace(name) }) { _, problem -> done(problem) } },
                            null,
                        )
                    }
                }
            )
            content.addView(
                button(getString(R.string.cloud_join)) { askForName("", R.string.cloud_code_hint) { join(it) } }
            )
        }
        showProgress(content)

        content.addView(spacer(16))
        content.addView(button(getString(R.string.cloud_sign_out)) { signOut() })
    }

    private fun showProgress(content: LinearLayout) {
        (if (working) getString(R.string.cloud_working) else message)?.let { content.addView(body(it)) }
    }

    private fun join(code: String) = run(
        { done ->
            Cloud.withSpaces(this, { it.join(code) }) { found, problem ->
                done(problem ?: if (found == true) null else getString(R.string.cloud_bad_code))
            }
        },
        null,
    )

    private fun run(work: (done: (String?) -> Unit) -> Unit, success: String?) {
        working = true
        render()
        work { problem ->
            working = false
            message = problem ?: success
            if (problem == null) typedPassword = ""
            render()
        }
    }

    private fun signOut() {
        fun leave(keepScripts: Boolean) {
            Cloud.signOut(this, keepScripts)
            message = null
            render()
        }
        AlertDialog.Builder(this)
            .setMessage(R.string.cloud_sign_out_question)
            .setNeutralButton(R.string.common_cancel, null)
            .setNegativeButton(R.string.cloud_remove_scripts) { _, _ -> leave(keepScripts = false) }
            .setPositiveButton(R.string.cloud_keep_scripts) { _, _ -> leave(keepScripts = true) }
            .show()
    }
}
