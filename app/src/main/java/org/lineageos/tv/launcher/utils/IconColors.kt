/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.utils

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/**
 * LightningOS: picks a card colour from an app icon, so apps without a TV banner get a
 * tinted card instead of a plain grey one.
 */
object IconColors {
    data class Colors(val container: Int, val content: Int)

    private val cache = mutableMapOf<String, Int>()

    /** The icon's main colour: an average of its opaque pixels, weighted towards saturated ones. */
    fun dominant(key: String, icon: Drawable?): Int? {
        icon ?: return null
        cache[key]?.let { return it }

        val size = 24
        val bitmap = runCatching {
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                val old = icon.copyBounds()
                icon.setBounds(0, 0, size, size)
                icon.draw(canvas)
                icon.bounds = old
            }
        }.getOrNull() ?: return null

        var r = 0.0
        var g = 0.0
        var b = 0.0
        var weight = 0.0
        val hsl = FloatArray(3)
        for (y in 0 until size) for (x in 0 until size) {
            val c = bitmap.getPixel(x, y)
            if (Color.alpha(c) < 128) continue
            ColorUtils.colorToHSL(c, hsl)
            // favour colourful, mid-lightness pixels over white/black outlines
            val w = 0.15 + hsl[1] * (1 - kotlin.math.abs(hsl[2] - 0.5) * 2)
            r += Color.red(c) * w
            g += Color.green(c) * w
            b += Color.blue(c) * w
            weight += w
        }
        bitmap.recycle()
        if (weight == 0.0) return null

        val color = Color.rgb((r / weight).toInt(), (g / weight).toInt(), (b / weight).toInt())
        cache[key] = color
        return color
    }

    /** Container and text colours for a card, following light or dark mode. */
    fun forCard(context: Context, color: Int): Colors {
        val night = context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (night) {
            Colors(
                container = ColorUtils.blendARGB(color, Color.rgb(18, 20, 26), 0.72f),
                content = ColorUtils.blendARGB(color, Color.WHITE, 0.78f),
            )
        } else {
            Colors(
                container = ColorUtils.blendARGB(color, Color.WHITE, 0.8f),
                content = ColorUtils.blendARGB(color, Color.BLACK, 0.65f),
            )
        }
    }
}
