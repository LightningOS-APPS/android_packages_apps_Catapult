/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.utils

import android.content.Context
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.lineageos.tv.launcher.R

/** LightningOS: dialogs for hidden apps and All apps sorting (work with a remote). */
object AppListDialogs {
    fun showHiddenApps(context: Context) {
        val pm = context.packageManager
        val packages = AppListPrefs.hidden(context).toList()
            .map { pkg ->
                pkg to runCatching {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                }.getOrDefault(pkg)
            }
            .sortedBy { it.second.lowercase() }
        if (packages.isEmpty()) return

        // checked = still hidden
        val checked = BooleanArray(packages.size) { true }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.hidden_apps)
            .setMultiChoiceItems(
                packages.map { it.second }.toTypedArray(), checked
            ) { _, which, isChecked -> checked[which] = isChecked }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                AppListPrefs.setHiddenSet(
                    context,
                    packages.filterIndexed { i, _ -> checked[i] }.map { it.first }.toSet()
                )
            }
            .show()
    }

    fun showSort(context: Context) {
        val options = AppListPrefs.Sort.entries
        val labels = arrayOf(
            context.getString(R.string.sort_name),
            context.getString(R.string.sort_most_used),
            context.getString(R.string.sort_recently_installed),
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.sort_apps)
            .setSingleChoiceItems(labels, options.indexOf(AppListPrefs.sort(context))) { dialog, which ->
                AppListPrefs.setSort(context, options[which])
                dialog.dismiss()
            }
            .show()
    }
}
