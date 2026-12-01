/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.ArrayRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.google.android.material.color.MaterialColors

/** LightningOS: "What's new" screen. Scrolls with the remote's up and down keys. */
class ChangelogActivity : AppCompatActivity() {

    private data class Release(
        val version: String,
        @StringRes val title: Int,
        @ArrayRes val items: Int,
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(96), dp(40), dp(96), dp(48))
        }
        list.addView(TextView(this).apply {
            setText(R.string.whats_new)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_DisplaySmall)
            setTextColor(color(com.google.android.material.R.attr.colorOnSurface))
            setPadding(0, 0, 0, dp(8))
        })
        RELEASES.forEach { list.addView(releaseCard(it)) }

        val scroll = ScrollView(this).apply {
            isFocusable = true
            isFocusableInTouchMode = false
            addView(list)
        }
        setContentView(scroll)
        FrostedGlass.applyIfOn(this) // LightningOS
        scroll.requestFocus()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun color(attr: Int) = MaterialColors.getColor(this, attr, 0)

    private fun releaseCard(release: Release): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.continue_card_background)
            setPadding(dp(28), dp(22), dp(28), dp(22))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(16) }
        }
        card.addView(TextView(this).apply {
            text = getString(R.string.changelog_version, release.version)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
            setTextColor(color(com.google.android.material.R.attr.colorPrimary))
        })
        card.addView(TextView(this).apply {
            setText(release.title)
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
            setTextColor(color(com.google.android.material.R.attr.colorOnSecondaryContainer))
            setPadding(0, dp(2), 0, dp(10))
        })
        resources.getStringArray(release.items).forEach { item ->
            card.addView(TextView(this).apply {
                text = "•  $item"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setTextColor(color(com.google.android.material.R.attr.colorOnSecondaryContainer))
                setPadding(0, dp(4), 0, dp(4))
            })
        }
        return card
    }

    companion object {
        /** Newest first. */
        private val RELEASES = listOf(
            Release("1.0", R.string.changelog_1_0_title, R.array.changelog_1_0),
        )

        private const val KEY_SEEN = "lightning_changelog_seen_version"

        /** Opens the changelog once after each update (not on a fresh install). */
        fun showIfUpdated(context: Context) {
            val current = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
            }.getOrDefault(0L)
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            val seen = prefs.getLong(KEY_SEEN, -1L)
            prefs.edit().putLong(KEY_SEEN, current).apply()
            if (seen != -1L && seen < current) {
                context.startActivity(Intent(context, ChangelogActivity::class.java))
            }
        }
    }
}
