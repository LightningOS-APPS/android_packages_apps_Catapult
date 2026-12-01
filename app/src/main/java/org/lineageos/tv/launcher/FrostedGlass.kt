/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * LightningOS frosted glass. When switched on, a blurred, slowly drifting backdrop in the
 * wallpaper colours sits behind the window; big background containers become see-through and
 * cards, buttons and bars become translucent frosted panes. Works on any screen, including
 * lists as they scroll. Each app keeps its own switch.
 */
object FrostedGlass {
    private const val PREFS = "lightning_glass"
    private const val KEY = "frosted_glass"
    private const val TAG = "frosted_glass_backdrop"

    /** How see-through panes are: 0 is invisible, 255 is solid. */
    private const val PANE_ALPHA = 105

    fun isOn(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** Saves the switch and rebuilds the screen with or without glass. */
    fun set(activity: Activity, on: Boolean) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY, on).apply()
        activity.recreate()
    }

    /**
     * Call at the end of onCreate (after setContentView). Without [backdrop] (for example over
     * a camera preview) only the panes turn to glass and containers are left alone.
     */
    fun applyIfOn(activity: Activity, backdrop: Boolean = true) {
        if (!isOn(activity)) return
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        if (content.findViewWithTag<View>(TAG) != null) return
        if (backdrop) {
            content.addView(
                Backdrop(activity).apply { tag = TAG }, 0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        } else {
            content.addView(View(activity).apply { tag = TAG; visibility = View.GONE }, 0)
        }

        val done: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())
        val frost = { walk(content, content.width, content.height, done, backdrop) }
        content.viewTreeObserver.addOnGlobalLayoutListener { frost() }
        content.post { frost() }
    }

    private fun walk(view: View, width: Int, height: Int, done: MutableSet<View>, clear: Boolean) {
        if (view.tag == TAG || width == 0) return
        if (view !in done && view.width > 0) {
            done.add(view)
            frost(view, width, height, clear)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                walk(view.getChildAt(i), width, height, done, clear)
            }
        }
    }

    private fun frost(view: View, width: Int, height: Int, clear: Boolean) {
        val background = view.background ?: return
        if (background is ColorDrawable && Color.alpha(background.color) == 0) return
        // big screen-filling containers disappear so the backdrop shows; everything else
        // that has a fill (cards, buttons, bars, pills) becomes a frosted pane
        val container = view is ViewGroup && view.width >= width * 0.9f &&
                (view.height >= height * 0.3f || background is ColorDrawable)
        if (container && !clear) return
        background.mutate().alpha = if (container) 0 else PANE_ALPHA
        view.invalidate()
    }

    /** Slowly drifting colour blobs in the wallpaper colours, heavily blurred. */
    private class Backdrop(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val night = (context.resources.configuration.uiMode and
                Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        private val base = context.getColor(
            if (night) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50
        )
        private val colors = if (night) intArrayOf(
            context.getColor(android.R.color.system_accent1_500),
            context.getColor(android.R.color.system_accent3_500),
            context.getColor(android.R.color.system_accent2_500),
            context.getColor(android.R.color.system_accent1_700),
        ) else intArrayOf(
            context.getColor(android.R.color.system_accent1_200),
            context.getColor(android.R.color.system_accent3_200),
            context.getColor(android.R.color.system_accent2_200),
            context.getColor(android.R.color.system_accent1_100),
        )

        // {x, y, radius, speed x, speed y, phase} in fractions of the screen
        private val blobs = arrayOf(
            floatArrayOf(0.2f, 0.2f, 0.55f, 0.07f, 0.05f, 0f),
            floatArrayOf(0.85f, 0.35f, 0.5f, -0.05f, 0.06f, 1.3f),
            floatArrayOf(0.3f, 0.75f, 0.6f, 0.06f, -0.04f, 2.1f),
            floatArrayOf(0.8f, 0.9f, 0.5f, -0.04f, -0.06f, 3.7f),
        )
        private val start = System.currentTimeMillis()

        init {
            val d = context.resources.displayMetrics.density
            setRenderEffect(RenderEffect.createBlurEffect(60 * d, 60 * d, Shader.TileMode.CLAMP))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            val time = (System.currentTimeMillis() - start) / 1000f
            canvas.drawColor(base)
            blobs.forEachIndexed { i, b ->
                val x = width * (b[0] + 0.15f * sin(time * b[3] * 2 + b[5]))
                val y = height * (b[1] + 0.12f * cos(time * b[4] * 2 + b[5]))
                val r = max(width, height) * b[2] * 0.6f
                val c = colors[i]
                paint.shader = RadialGradient(
                    x, y, r,
                    Color.argb(200, Color.red(c), Color.green(c), Color.blue(c)),
                    Color.argb(0, Color.red(c), Color.green(c), Color.blue(c)),
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(x, y, r, paint)
            }
            // drift slowly; ~20 fps is plenty for something this blurred
            postInvalidateDelayed(50)
        }
    }
}
