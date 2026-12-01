/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.Application
import com.google.android.material.color.DynamicColors

class CatapultApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // LightningOS: show crash traces on screen so they can be copied without adb
        CrashActivity.install(this)

        // Observe dynamic colors changes
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
