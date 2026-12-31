package dev.todor.fassistantclick.ui

import android.app.Activity
import android.os.Bundle
import android.view.MenuItem
import dev.todor.fassistantclick.share.Cloud

/**
 * Everything below the main screen. Without AndroidX there is no support-library up button, so
 * the action bar's home item is wired by hand.
 */
abstract class SubScreen : Activity() {

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onResume() {
        super.onResume()
        Cloud.watcher = ::onSynced
    }

    override fun onPause() {
        Cloud.watcher = null
        super.onPause()
    }

    /** Called while the screen is showing: when a sync changes a file here, and when it ends. */
    protected open fun onSynced(filesChanged: Boolean) = Unit

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }
}

/** A screen that shows scripts or groups, and so redraws when a sync changes any. */
abstract class ScriptScreen : SubScreen() {

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSynced(filesChanged: Boolean) {
        if (filesChanged) render()
    }

    protected abstract fun render()
}
