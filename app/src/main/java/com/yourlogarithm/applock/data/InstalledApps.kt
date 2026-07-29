package com.yourlogarithm.applock.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.provider.Settings

data class AppEntry(
    val packageName: String,
    val label: String,
    val icon: Drawable?,
)

/** Enumerates launchable apps and resolves the packages we must never lock (or must, on request). */
object InstalledApps {

    fun list(context: Context): List<AppEntry> {
        val pm = context.packageManager
        val own = context.packageName
        val home = protectedHomePackages(context)

        // TV apps declare LEANBACK_LAUNCHER; sideloaded phone APKs (common on TV boxes) only
        // declare LAUNCHER. Union both so nothing launchable is missing from the list.
        val resolved = query(pm, Intent.CATEGORY_LEANBACK_LAUNCHER) +
            query(pm, Intent.CATEGORY_LAUNCHER)

        return resolved
            .asSequence()
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != own }
            .filter { it.packageName !in home }
            .distinctBy { it.packageName }
            .map { info ->
                AppEntry(
                    packageName = info.packageName,
                    label = pm.getApplicationLabel(info).toString(),
                    icon = runCatching { info.loadIcon(pm) }.getOrNull(),
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    private fun query(pm: PackageManager, category: String): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        return runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
    }

    /**
     * Packages that must never be locked, because locking them would leave the TV unnavigable.
     *
     * Only the *default* launcher, not every package that answers `CATEGORY_HOME`: on Google TV
     * `com.android.tv.settings` answers it too, and excluding the whole set would silently make
     * the "lock the TV's own Settings app" option do nothing. Falls back to the full set when no
     * default is configured (`resolveActivity` returns the system resolver instead).
     */
    fun protectedHomePackages(context: Context): Set<String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)

        val default = runCatching {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        }.getOrNull()
        if (default != null && default != ANDROID_PACKAGE) return setOf(default)

        return runCatching {
            pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.toSet()
        }.getOrDefault(emptySet())
    }

    private const val ANDROID_PACKAGE = "android"

    /**
     * Package(s) that own system settings. Resolved rather than hardcoded because AOSP TV
     * (`com.android.tv.settings`), Google TV and vendor skins all differ.
     */
    fun systemSettingsPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val candidates = listOf(
            Intent(Settings.ACTION_SETTINGS),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )
        return candidates
            .mapNotNull { intent ->
                runCatching {
                    pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                        ?.activityInfo
                        ?.packageName
                }.getOrNull()
            }
            .filter { it != context.packageName }
            .toSet()
    }
}
