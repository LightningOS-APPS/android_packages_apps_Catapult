/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.view

import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.Drawable

/** LightningOS: an activity that shows a blurred backdrop of the focused app. */
interface BackdropHost {
    fun showBackdrop(drawable: Drawable?)

    companion object {
        fun from(context: Context): BackdropHost? {
            var c: Context? = context
            while (c != null) {
                if (c is BackdropHost) return c
                c = (c as? ContextWrapper)?.baseContext
            }
            return null
        }
    }
}
