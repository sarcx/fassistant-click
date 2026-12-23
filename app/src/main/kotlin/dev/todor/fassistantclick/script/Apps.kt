package dev.todor.fassistantclick.script

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** The apps an open-app step can pick from: whatever the launcher would show. */
object Apps {
    data class App(val packageName: String, val label: String)

    fun launchable(context: Context): List<App> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { App(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
    }

    /** Falls back to the package name, so an app that has since been removed still says which. */
    fun label(context: Context, packageName: String): String = try {
        val pm = context.packageManager
        pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
    } catch (missing: PackageManager.NameNotFoundException) {
        packageName
    }

    /**
     * Brings the app to the front, or starts it. Returns false when it is no longer installed.
     * An accessibility service is exempt from Android's limits on starting activities from the
     * background, which is what makes this work while another app is in front.
     */
    fun open(context: Context, packageName: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        return try {
            context.startActivity(
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            )
            true
        } catch (refused: Exception) {
            false
        }
    }
}
