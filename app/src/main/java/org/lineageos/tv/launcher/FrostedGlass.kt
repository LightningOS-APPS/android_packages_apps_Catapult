/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.TextureView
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

    /** How see-through panes are (0 invisible, 255 solid): over the backdrop / over content. */
    private const val PANE_ALPHA = 105
    private const val PANE_ALPHA_NO_BACKDROP = 165

    /**
     * Backgrounds already frosted. Tracked by drawable rather than by view, so a screen that
     * swaps in a new background (a list rebinding, a mode change) gets frosted again.
     */
    private val frosted: MutableSet<Drawable> = Collections.newSetFromMap(WeakHashMap())

    fun isOn(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, false)

    /** Saves the switch and rebuilds the screen with or without glass. */
    fun set(activity: Activity, on: Boolean) {
        save(activity, on)
        activity.recreate()
    }

    /** Saves the switch only (for a settings screen); see [recreateIfChanged]. */
    fun save(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY, on).apply()
    }

    private val applied = WeakHashMap<Activity, Boolean>()

    /** Call from onResume: rebuilds the screen if the switch changed while it was away. */
    fun recreateIfChanged(activity: Activity): Boolean {
        val was = applied[activity] ?: return false
        if (was != isOn(activity)) {
            activity.recreate()
            return true
        }
        return false
    }

    /**
     * Call at the end of onCreate (after setContentView). Without [backdrop] (for example over
     * a camera preview) only the panes turn to glass and containers are left alone.
     */
    fun applyIfOn(
        activity: Activity,
        backdrop: Boolean = true,
        liveSource: View? = null,
        snapshot: (() -> Bitmap?)? = null,
    ) {
        applied[activity] = isOn(activity)
        if (!isOn(activity)) return
        live = if (liveSource != null) LiveBlur(liveSource, snapshot) else null
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT
        // the whole window (not just the content area), so action bars frost too
        val content = activity.window.decorView as? ViewGroup ?: return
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

        val frost = { walk(content, content.width, content.height, backdrop) }
        content.viewTreeObserver.addOnGlobalLayoutListener { frost() }
        content.post { frost() }
    }

    private fun walk(view: View, width: Int, height: Int, clear: Boolean) {
        if (view.tag == TAG || width == 0) return
        val background = view.background
        if (background != null && view.width > 0 && background !in frosted) {
            frost(view, width, height, clear)
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                walk(view.getChildAt(i), width, height, clear)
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
        if (container && !clear) {
            frosted.add(background)
            return
        }
        val mutated = background.mutate()
        val blur = live
        mutated.alpha = when {
            container -> 0
            clear -> PANE_ALPHA
            blur != null -> PANE_ALPHA // the live blur underneath already makes it readable
            else -> PANE_ALPHA_NO_BACKDROP // over live content: more solid, readable
        }
        frosted.add(mutated)
        frosted.add(background)
        if (blur != null && !container && !insidePane(view)) {
            // real frosted glass: the blurred live content is drawn behind the pane
            val pane = BlurPaneDrawable(mutated, view, blur)
            frosted.add(pane)
            view.background = pane
            blur.panes.add(view)
        }
        view.invalidate()
    }

    private var live: LiveBlur? = null

    /** True when an ancestor already draws the blur, so this view just stays a light tint. */
    private fun insidePane(view: View): Boolean {
        var p = view.parent
        while (p is View) {
            if (p.background is BlurPaneDrawable) return true
            p = p.parent
        }
        return false
    }

    /**
     * Keeps a tiny, blurred copy of a live view (the camera preview) and redraws the panes over
     * it about 15 times a second. A TextureView is copied straight into a small reusable bitmap
     * on the GPU, so this stays cheap; other views fall back to [snapshot].
     */
    private class LiveBlur(val source: View, val snapshot: (() -> Bitmap?)?) {
        val panes: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())
        var blurred: Bitmap? = null
        private var pixels = IntArray(0)
        private var scratch = IntArray(0)
        private val handler = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val sourceLoc = IntArray(2)
        private val paneLoc = IntArray(2)
        private val dst = RectF()
        private var drawSource: View = source

        private val tick = object : Runnable {
            override fun run() {
                if (!source.isAttachedToWindow) return
                if (refresh()) panes.forEach { it.invalidate() }
                handler.postDelayed(this, 66)
            }
        }

        init {
            source.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    handler.removeCallbacks(tick)
                    handler.post(tick)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    handler.removeCallbacks(tick)
                }
            })
            if (source.isAttachedToWindow) handler.post(tick)
        }

        private fun findTexture(view: View): TextureView? {
            if (view is TextureView) return view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) findTexture(view.getChildAt(i))?.let { return it }
            }
            return null
        }

        private fun refresh(): Boolean {
            val target = findTexture(source) ?: source
            if (target.width == 0) return false
            val w = max(1, target.width / 14)
            val h = max(1, target.height / 14)
            var bitmap = blurred
            if (bitmap == null || bitmap.width != w || bitmap.height != h) {
                bitmap?.recycle()
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                blurred = bitmap
            }
            val texture = findTexture(source)
            drawSource = texture ?: source
            if (texture != null && texture.isAvailable) {
                // GPU copy, scaled down on the way
                texture.getBitmap(bitmap) ?: return false
            } else {
                val full = snapshot?.invoke() ?: return false
                Canvas(bitmap).drawBitmap(full, null, Rect(0, 0, w, h), paint)
                full.recycle()
            }
            boxBlur(bitmap, 2)
            return true
        }

        /** Two-pass box blur on the tiny bitmap (a few thousand pixels, so it's quick). */
        private fun boxBlur(bitmap: Bitmap, radius: Int) {
            val w = bitmap.width
            val h = bitmap.height
            if (pixels.size != w * h) {
                pixels = IntArray(w * h)
                scratch = IntArray(w * h)
            }
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            pass(pixels, scratch, w, h, radius, true)
            pass(scratch, pixels, w, h, radius, false)
            bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
        }

        private fun pass(src: IntArray, out: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
            val lines = if (horizontal) h else w
            val len = if (horizontal) w else h
            for (line in 0 until lines) {
                for (i in 0 until len) {
                    var rs = 0
                    var gs = 0
                    var bs = 0
                    var n = 0
                    for (k in -r..r) {
                        val j = (i + k).coerceIn(0, len - 1)
                        val c = if (horizontal) src[line * w + j] else src[j * w + line]
                        rs += (c shr 16) and 0xff
                        gs += (c shr 8) and 0xff
                        bs += c and 0xff
                        n++
                    }
                    val idx = if (horizontal) line * w + i else i * w + line
                    out[idx] = (0xff shl 24) or ((rs / n) shl 16) or ((gs / n) shl 8) or (bs / n)
                }
            }
        }

        /** Draws the blurred source lined up with where [pane] sits on screen. */
        fun drawBehind(canvas: Canvas, pane: View) {
            val bitmap = blurred ?: return
            if (bitmap.isRecycled) return
            val from = drawSource
            from.getLocationOnScreen(sourceLoc)
            pane.getLocationOnScreen(paneLoc)
            val left = (sourceLoc[0] - paneLoc[0]).toFloat()
            val top = (sourceLoc[1] - paneLoc[1]).toFloat()
            dst.set(left, top, left + from.width, top + from.height)
            canvas.drawBitmap(bitmap, null, dst, paint)
        }
    }

    /** A pane's own background with the live blur drawn underneath, clipped to its shape. */
    private class BlurPaneDrawable(
        private val inner: Drawable,
        private val view: View,
        private val live: LiveBlur,
    ) : Drawable(), Drawable.Callback {
        private val outline = Outline()
        private val clip = Path()
        private val rect = Rect()

        init {
            inner.callback = this
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            outline.setEmpty()
            inner.getOutline(outline)
            clip.reset()
            if (outline.getRect(rect)) {
                val r = outline.radius
                clip.addRoundRect(RectF(rect), r, r, Path.Direction.CW)
            } else {
                clip.addRect(RectF(b), Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clip)
            live.drawBehind(canvas, view)
            canvas.restore()
            inner.draw(canvas)
        }

        override fun onBoundsChange(bounds: Rect) {
            inner.bounds = bounds
        }

        override fun onStateChange(state: IntArray) = inner.setState(state)
        override fun isStateful() = inner.isStateful
        override fun getOutline(outline: Outline) = inner.getOutline(outline)
        // apps that fade their bars in and out set 0..255; keep that relative to the glass
        override fun setAlpha(alpha: Int) {
            inner.alpha = alpha * PANE_ALPHA / 255
        }

        override fun getAlpha() = 255

        override fun setColorFilter(colorFilter: ColorFilter?) {
            inner.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun setHotspot(x: Float, y: Float) = inner.setHotspot(x, y)
        override fun setHotspotBounds(left: Int, top: Int, right: Int, bottom: Int) =
            inner.setHotspotBounds(left, top, right, bottom)

        override fun invalidateDrawable(who: Drawable) = invalidateSelf()
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) =
            scheduleSelf(what, `when`)

        override fun unscheduleDrawable(who: Drawable, what: Runnable) = unscheduleSelf(what)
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
