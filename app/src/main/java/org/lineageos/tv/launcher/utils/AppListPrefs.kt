/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.utils

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONObject
import org.lineageos.tv.launcher.model.Launchable

/** LightningOS: hidden apps, All apps sort order and launch counts. */
object AppListPrefs {
    enum class Sort { NAME, MOST_USED, RECENTLY_INSTALLED }

    private const val KEY_HIDDEN = "lightning_hidden_apps"
    private const val KEY_SORT = "lightning_apps_sort"
    private const val KEY_LAUNCHES = "lightning_launch_counts"
    private val KEYS = setOf(
        KEY_HIDDEN, KEY_SORT, KEY_LAUNCHES, KidsMode.KEY_ON, KidsMode.KEY_ALLOWED
    )

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    // Hidden apps

    fun hidden(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()

    fun setHidden(context: Context, packageName: String, hidden: Boolean) {
        val set = hidden(context).toMutableSet()
        if (hidden) set.add(packageName) else set.remove(packageName)
        prefs(context).edit().putStringSet(KEY_HIDDEN, set).apply()
    }

    fun setHiddenSet(context: Context, packages: Set<String>) {
        prefs(context).edit().putStringSet(KEY_HIDDEN, packages.toSet()).apply()
    }

    // Sort

    fun sort(context: Context): Sort = runCatching {
        Sort.valueOf(prefs(context).getString(KEY_SORT, Sort.NAME.name)!!)
    }.getOrDefault(Sort.NAME)

    fun setSort(context: Context, sort: Sort) {
        prefs(context).edit().putString(KEY_SORT, sort.name).apply()
    }

    // Launch counts, for "Most used"

    private fun launches(context: Context): JSONObject = runCatching {
        JSONObject(prefs(context).getString(KEY_LAUNCHES, "{}")!!)
    }.getOrDefault(JSONObject())

    fun recordLaunch(context: Context, packageName: String) {
        if (packageName.isEmpty()) return
        val json = launches(context)
        json.put(packageName, json.optInt(packageName) + 1)
        prefs(context).edit().putString(KEY_LAUNCHES, json.toString()).apply()
    }

    /** Applies hiding and sorting to the installed apps (which arrive sorted by name). */
    fun <T : Launchable> apply(context: Context, apps: List<T>): List<T> {
        val hidden = hidden(context)
        // LightningOS: Kids profile shows only the allowed apps
        val kidsAllowed = if (KidsMode.isOn(context)) KidsMode.allowed(context) else null
        val visible = apps.filterNot { it.packageName in hidden }
            .filter { kidsAllowed == null || it.packageName in kidsAllowed }
        return when (sort(context)) {
            Sort.NAME -> visible
            Sort.MOST_USED -> {
                val counts = launches(context)
                visible.sortedByDescending { counts.optInt(it.packageName) }
            }
            Sort.RECENTLY_INSTALLED -> {
                val pm = context.packageManager
                val installed = visible.associate {
                    it.packageName to runCatching {
                        pm.getPackageInfo(it.packageName, 0).firstInstallTime
                    }.getOrDefault(0L)
                }
                visible.sortedByDescending { installed[it.packageName] ?: 0L }
            }
        }
    }

    /** Emits once now and again whenever hiding, sorting or launch counts change. */
    fun changes(context: Context): Flow<Unit> = callbackFlow {
        val prefs = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key in KEYS) trySend(Unit)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}
