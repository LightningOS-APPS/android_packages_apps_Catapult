/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.view

import android.animation.AnimatorInflater
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.view.isInvisible
import org.lineageos.tv.launcher.R
import org.lineageos.tv.launcher.model.Launchable
import org.lineageos.tv.launcher.model.LeanbackAppInfo
import org.lineageos.tv.launcher.utils.AppManager
import kotlin.reflect.safeCast

abstract class AppCardCommon @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : Card(context, attrs, defStyleAttr) {
    abstract val menuResId: Int

    // Views
    protected val appGraphicContainer by lazy { findViewById<FrameLayout>(R.id.app_graphic_container)!! }
    private val bannerView by lazy { findViewById<ImageView>(R.id.app_banner)!! }
    private val iconContainer by lazy { findViewById<LinearLayout>(R.id.app_with_icon)!! }
    private val iconView by lazy { findViewById<ImageView>(R.id.app_icon)!! }
    protected val nameView by lazy { findViewById<TextView>(R.id.app_name)!! }
    private val labelView by lazy { findViewById<TextView>(R.id.app_label) }

    // LightningOS: icon cards show their name inside the card, so only banners need the
    // name underneath on focus
    private var hasBanner = false
    private var backdropArt: android.graphics.drawable.Drawable? = null

    private var uninstallable: Boolean = true

    init {
        setupNameMarquee()
    }

    private fun setupNameMarquee() {
        setOnFocusChangeListener { _, hasFocus ->
            nameView.isInvisible = !hasFocus || !hasBanner
            if (hasFocus) {
                // LightningOS: blurred backdrop of the focused app
                BackdropHost.from(context)?.showBackdrop(backdropArt)
                nameView.postDelayed({ nameView.isSelected = true }, 2000)
            } else {
                nameView.isSelected = false
            }
        }
    }

    override fun setCardInfo(appInfo: Launchable) {
        super.setCardInfo(appInfo)

        // Reset
        bannerView.visibility = GONE
        iconContainer.visibility = VISIBLE
        hasBanner = false

        nameView.text = appInfo.label
        iconView.setImageDrawable(appInfo.icon)
        backdropArt = appInfo.icon

        if (appInfo is LeanbackAppInfo) {
            uninstallable = appInfo.isUninstallable()

            if (appInfo.banner != null) {
                // App with a banner
                bannerView.setImageDrawable(appInfo.banner)
                backdropArt = appInfo.banner
                bannerView.visibility = VISIBLE
                iconContainer.visibility = GONE
                hasBanner = true
            }
        }

        if (!hasBanner) {
            styleIconCard(appInfo)
        }
    }

    // LightningOS: tint icon cards with the icon's colour and show the name inside
    private fun styleIconCard(appInfo: Launchable) {
        labelView?.text = appInfo.label
        val color = org.lineageos.tv.launcher.utils.IconColors
            .dominant(appInfo.packageName, appInfo.icon)
        if (color == null) {
            iconContainer.backgroundTintList = null
            labelView?.setTextColor(
                com.google.android.material.color.MaterialColors.getColor(
                    this, com.google.android.material.R.attr.colorOnSecondaryContainer
                )
            )
            return
        }
        val colors = org.lineageos.tv.launcher.utils.IconColors.forCard(context, color)
        iconContainer.backgroundTintList =
            android.content.res.ColorStateList.valueOf(colors.container)
        labelView?.setTextColor(colors.content)
    }

    fun showPopupMenu() {
        if (org.lineageos.tv.launcher.utils.KidsMode.isOn(context)) return

        val popupMenu = PopupMenu(context, this, Gravity.START, 0, R.style.PopupMenu)
        popupMenu.menuInflater.inflate(menuResId, popupMenu.menu)
        popupMenu.setForceShowIcon(true)

        // See if this card is already a favorite
        if (packageName in AppManager.getFavoriteApps(context)) {
            popupMenu.menu.removeItem(R.id.menu_mark_as_favorite)
        } else {
            popupMenu.menu.removeItem(R.id.menu_remove_favorite)
        }

        // LightningOS: only offer hidden apps when some are hidden
        if (org.lineageos.tv.launcher.utils.AppListPrefs.hidden(context).isEmpty()) {
            popupMenu.menu.removeItem(R.id.menu_hidden_apps)
        }

        // Disable uninstall on certain packages
        if (!uninstallable) {
            popupMenu.menu.removeItem(R.id.menu_uninstall)
        }

        popupMenu.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.menu_uninstall -> {
                    AppManager.uninstallApp(context, packageName)
                    true
                }

                R.id.menu_mark_as_favorite -> {
                    AppManager.toggleFavoriteApp(context, packageName, true)
                    true
                }

                R.id.menu_remove_favorite -> {
                    AppManager.toggleFavoriteApp(context, packageName, false)
                    true
                }

                R.id.menu_hide_app -> {
                    org.lineageos.tv.launcher.utils.AppListPrefs.setHidden(context, packageName, true)
                    true
                }

                R.id.menu_hidden_apps -> {
                    org.lineageos.tv.launcher.utils.AppListDialogs.showHiddenApps(context)
                    true
                }

                R.id.menu_sort_apps -> {
                    org.lineageos.tv.launcher.utils.AppListDialogs.showSort(context)
                    true
                }

                R.id.menu_move -> {
                    FavoriteCard::class.safeCast(this)?.setMoving()
                    true
                }

                else -> false
            }
        }

        popupMenu.show()
    }
}
