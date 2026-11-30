package me.eternal.purrfect.ui.setup

import android.content.SharedPreferences
import me.eternal.purrfect.common.TargetApp

object SetupPreferences {
    const val COMPLETED_TARGET_APPS_PREF = "setup_completed_target_apps"
    const val SELECTED_TARGET_APPS_PREF = "setup_selected_target_apps"
    const val LAST_INSTALL_MODE_PREF = "setup_last_install_mode"
    const val AUTO_SETUP_SKIPPED_PREF = "setup_auto_setup_skipped"
    const val SKIPPED_MAPPINGS_VERSION_PREF = "setup_skipped_mappings_version"
    const val PROGRESS_SELECTED_TARGET_APPS_PREF = "setup_progress_selected_apps"
    const val LEGACY_PROGRESS_SELECTED_TARGET_APPS_PREF = "setup_selected_apps"
    const val PROGRESS_INSTALL_MODE_PREF = "setup_install_mode"
    const val PROGRESS_SKIP_PATCH_PREF = "setup_skip_patch"

    fun parseTargetApps(value: String?): Set<TargetApp> {
        if (value.isNullOrBlank()) return emptySet()
        return value.split(",")
            .mapNotNull { TargetApp.fromKeyOrNull(it.trim()) }
            .filterNot { it == TargetApp.WHATSAPP }
            .toSet()
    }

    fun formatTargetApps(targetApps: Set<TargetApp>): String {
        return TargetApp.entries
            .filter { it in targetApps }
            .joinToString(",") { it.key }
    }

    fun selectedTargetApps(sharedPreferences: SharedPreferences): Set<TargetApp> {
        val parsed = parseTargetApps(sharedPreferences.getString(SELECTED_TARGET_APPS_PREF, null))
        return parsed.ifEmpty { setOf(TargetApp.SNAPCHAT) }
    }

    fun completedTargetApps(sharedPreferences: SharedPreferences): Set<TargetApp> {
        return parseTargetApps(sharedPreferences.getString(COMPLETED_TARGET_APPS_PREF, null))
    }

    fun hasCompletedTarget(sharedPreferences: SharedPreferences, targetApp: TargetApp): Boolean {
        return targetApp in completedTargetApps(sharedPreferences)
    }

    fun addCompletedTarget(sharedPreferences: SharedPreferences, targetApp: TargetApp) {
        addCompletedTargets(sharedPreferences, setOf(targetApp))
    }

    fun addCompletedTargets(sharedPreferences: SharedPreferences, targetApps: Set<TargetApp>) {
        if (targetApps.isEmpty()) return
        val merged = completedTargetApps(sharedPreferences) + targetApps
        sharedPreferences.edit()
            .putString(COMPLETED_TARGET_APPS_PREF, formatTargetApps(merged))
            .commit()
    }

    fun saveSetupChoices(
        sharedPreferences: SharedPreferences,
        selectedApps: Set<TargetApp>,
        installModeName: String?,
        skippedAutoSetup: Boolean
    ) {
        sharedPreferences.edit()
            .putString(SELECTED_TARGET_APPS_PREF, formatTargetApps(selectedApps.ifEmpty { setOf(TargetApp.SNAPCHAT) }))
            .putBoolean(AUTO_SETUP_SKIPPED_PREF, skippedAutoSetup)
            .commit()
    }

    fun markMappingsSkipped(sharedPreferences: SharedPreferences, versionCode: Long) {
        sharedPreferences.edit()
            .putLong(SKIPPED_MAPPINGS_VERSION_PREF, versionCode)
            .commit()
    }

    fun clearMappingsSkipped(sharedPreferences: SharedPreferences) {
        sharedPreferences.edit()
            .remove(SKIPPED_MAPPINGS_VERSION_PREF)
            .commit()
    }

    fun isMappingsSkippedForVersion(sharedPreferences: SharedPreferences, versionCode: Long): Boolean {
        return sharedPreferences.getLong(SKIPPED_MAPPINGS_VERSION_PREF, -99L) == versionCode
    }

    fun clearSetupChoices(sharedPreferences: SharedPreferences) {
        sharedPreferences.edit()
            .remove(COMPLETED_TARGET_APPS_PREF)
            .remove(SELECTED_TARGET_APPS_PREF)
            .remove(LAST_INSTALL_MODE_PREF)
            .remove(AUTO_SETUP_SKIPPED_PREF)
            .remove(SKIPPED_MAPPINGS_VERSION_PREF)
            .commit()
    }

    fun lastInstallModeName(sharedPreferences: SharedPreferences): String? = null

    fun wasAutoSetupSkipped(sharedPreferences: SharedPreferences): Boolean = true

    fun preferredTargetApp(sharedPreferences: SharedPreferences): TargetApp {
        return TargetApp.fromKeyOrNull(sharedPreferences.getString(TargetApp.PREF_KEY, null))
            ?: selectedTargetApps(sharedPreferences).firstOrNull()
            ?: TargetApp.SNAPCHAT
    }
}
