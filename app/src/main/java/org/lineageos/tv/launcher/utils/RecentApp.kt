/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.utils

import android.content.Context
import androidx.preference.PreferenceManager

/** LightningOS: remembers the last app launched from Catapult, for the Continue card. */
object RecentApp {
    private const val KEY = "lightning_last_app"

    fun record(context: Context, packageName: String) {
        if (packageName.isEmpty() || packageName == context.packageName) return
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putString(KEY, packageName).apply()
    }

    fun get(context: Context): String? =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY, null)

    fun clear(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().remove(KEY).apply()
    }
}
