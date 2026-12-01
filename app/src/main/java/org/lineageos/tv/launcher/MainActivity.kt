/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.role.RoleManager
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.transition.Slide
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.leanback.widget.VerticalGridView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.lineageos.tv.launcher.adapter.AllAppsAdapter
import org.lineageos.tv.launcher.adapter.FavoritesAdapter
import org.lineageos.tv.launcher.adapter.MainVerticalAdapter
import org.lineageos.tv.launcher.adapter.PreviewProgramsAdapter
import org.lineageos.tv.launcher.adapter.WatchNextAdapter
import org.lineageos.tv.launcher.ext.favoriteApps
import org.lineageos.tv.launcher.ext.getIcon
import org.lineageos.tv.launcher.ext.homeRoleRequestDialogDismissed
import org.lineageos.tv.launcher.ext.roleCanBeRequested
import org.lineageos.tv.launcher.model.AppInfo
import org.lineageos.tv.launcher.model.InternalChannel
import org.lineageos.tv.launcher.model.MainRowItem
import org.lineageos.tv.launcher.notification.NotificationUtils
import org.lineageos.tv.launcher.notification.ServiceConnectionState
import org.lineageos.tv.launcher.utils.AppManager
import org.lineageos.tv.launcher.utils.PermissionsGatedCallback
import org.lineageos.tv.launcher.viewmodels.BatteryViewModel
import org.lineageos.tv.launcher.viewmodels.LauncherViewModel
import org.lineageos.tv.launcher.viewmodels.NotificationViewModel
import java.util.Locale

class MainActivity : AppCompatActivity(R.layout.activity_main),
    org.lineageos.tv.launcher.view.BackdropHost {
    // View models
    private val model: LauncherViewModel by viewModels()
    private val batteryModel: BatteryViewModel by viewModels()
    private val notificationViewModel: NotificationViewModel by viewModels()

    // Views
    private val assistantButtonsContainer by lazy { findViewById<LinearLayout>(R.id.assistant_buttons)!! }
    private val assistantHintImageView by lazy { findViewById<ImageView>(R.id.assistantHintImageView)!! }
    private val batteryPercentageTextView by lazy { findViewById<TextView>(R.id.batteryPercentageTextView)!! }
    private val keyboardAssistantButton by lazy { findViewById<ImageButton>(R.id.keyboard_assistant)!! }
    private val mainVerticalGridView by lazy { findViewById<VerticalGridView>(R.id.main_vertical_grid)!! }
    private val settingButton by lazy { findViewById<ImageButton>(R.id.settingsMaterialButton)!! }
    private val notificationCountTextView by lazy { findViewById<TextView>(R.id.notificationCountTextView)!! }
    private val topBarContainer by lazy { findViewById<LinearLayout>(R.id.top_bar)!! }
    private val voiceAssistantButton by lazy { findViewById<ImageButton>(R.id.voice_assistant)!! }

    // System services
    private val roleManager by lazy { getSystemService(RoleManager::class.java)!! }

    // Activity request launchers
    private val homeRoleActivityRequestLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // Do nothing
    }

    // Adapters
    private val allAppsAdapter by lazy { AllAppsAdapter() }
    private val favoritesAdapter by lazy { FavoritesAdapter() }
    private val mainVerticalAdapter by lazy { MainVerticalAdapter() }
    private val watchNextAdapter by lazy { WatchNextAdapter() }
    private val previewChannelAdapters = mutableMapOf<Long, PreviewProgramsAdapter>()

    private val sharedPreferences by lazy {
        PreferenceManager.getDefaultSharedPreferences(this)
    }

    private val permissionsGatedCallback = PermissionsGatedCallback(this) {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    model.watchNextPrograms,
                    model.channelsToPrograms,
                    org.lineageos.tv.launcher.utils.AppListPrefs.changes(this@MainActivity)
                ) { watchNextPrograms, allChannels, _ ->
                    // LightningOS: Kids profile shows only the All apps row
                    val kids = org.lineageos.tv.launcher.utils.KidsMode.isOn(this@MainActivity)
                    val channels = if (kids) {
                        allChannels.filter { it.first.id == InternalChannel.ALL_APPS.id }
                    } else {
                        allChannels
                    }
                    channels.mapNotNull { channel ->
                        // Check if "Watch Next" should be skipped
                        if (channel.first.id == InternalChannel.WATCH_NEXT.id && watchNextPrograms.isEmpty()) {
                            null
                        } else {
                            channel.first.id to MainRowItem(
                                channel.first.title,
                                when (channel.first.id) {
                                    InternalChannel.FAVORITE_APPS.id -> favoritesAdapter
                                    InternalChannel.WATCH_NEXT.id -> watchNextAdapter
                                    InternalChannel.ALL_APPS.id -> allAppsAdapter
                                    else -> previewChannelAdapters.getOrPut(channel.first.id) {
                                        PreviewProgramsAdapter()
                                    }.apply {
                                        channel.second?.let { previewPrograms ->
                                            submitList(previewPrograms)
                                        }
                                    }
                                }
                            )
                        }
                    } to watchNextPrograms
                }.collectLatest { (updatedList, watchNextPrograms) ->
                    mainVerticalAdapter.submitList(updatedList)
                    watchNextAdapter.submitList(watchNextPrograms)
                }
            }
        }

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // LightningOS: hide and sort All apps
                model.installedApps.combine(
                    org.lineageos.tv.launcher.utils.AppListPrefs.changes(this@MainActivity)
                ) { apps, _ -> apps }.collectLatest {
                    allAppsAdapter.submitList(
                        org.lineageos.tv.launcher.utils.AppListPrefs.apply(this@MainActivity, it)
                    )

                    if (it.isNotEmpty()) {
                        AppManager.updateFavoriteApps(this@MainActivity, it)
                    }
                }
            }
        }

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.favoriteApps.collectLatest {
                    favoritesAdapter.submitList(
                        it.mapNotNull {
                            runCatching {
                                AppInfo.create(this@MainActivity, it)
                            }.getOrNull()
                        } + listOf(
                            FavoritesAdapter.createAddFavoriteEntry(this@MainActivity),
                            FavoritesAdapter.createModifyChannelsEntry(this@MainActivity),
                        )
                    )
                }
            }
        }

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                batteryModel.batteryState.collect { batteryState ->
                    if (batteryState == null) {
                        batteryPercentageTextView.visibility = View.INVISIBLE
                    } else {
                        batteryPercentageTextView.text =
                            getString(R.string.battery_percentage, batteryState.percentage)
                        batteryPercentageTextView.setCompoundDrawablesWithIntrinsicBounds(
                            batteryState.getIcon(),
                            0,
                            0,
                            0
                        )
                    }
                }
            }
        }

        askForHomeRoleIfNeeded()
    }

    @Suppress("RestrictedApi")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // LightningOS: frosted glass
        glassApplied = FrostedGlass.isOn(this)
        FrostedGlass.applyIfOn(this)

        // LightningOS: What's new, once after each update
        if (savedInstanceState == null) {
            ChangelogActivity.showIfUpdated(this)
        }

        settingButton.setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.guard(this) {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            }
        }

        notificationCountTextView.setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.guard(this) {
                startActivity(Intent(this@MainActivity, SystemOptionsActivity::class.java))
            }
        }

        // LightningOS: weather pill
        findViewById<TextView>(R.id.weatherTextView).setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.guard(this) {
                org.lineageos.tv.launcher.utils.Weather.askForCity(this, lifecycleScope) {
                    updateWeather()
                }
            }
        }

        // LightningOS: blurred backdrop
        findViewById<ImageView>(R.id.backdrop).setRenderEffect(
            android.graphics.RenderEffect.createBlurEffect(
                80f, 80f, android.graphics.Shader.TileMode.CLAMP
            )
        )

        val assistIntent = Intent(Intent.ACTION_ASSIST)
        assistIntent.resolveActivity(packageManager)?.also {
            setupAssistantButtons(assistIntent)
        } ?: run {
            assistantHintImageView.isInvisible = true
            assistantButtonsContainer.isInvisible = true
        }

        mainVerticalGridView.adapter = mainVerticalAdapter

        favoritesAdapter.onFavoritesChangedCallback = {
            sharedPreferences.favoriteApps = it
        }

        settingButton.requestFocus()

        permissionsGatedCallback.runAfterPermissionsCheck()

        onBackPressedDispatcher.addCallback(object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                notificationViewModel.state.collect { state ->
                    when (state) {
                        ServiceConnectionState.Connected -> {}
                        ServiceConnectionState.Disconnected -> {
                            notificationCountTextView.text = ""
                        }

                        is ServiceConnectionState.Notifications -> {
                            if (state.notifications.isNotEmpty()) {
                                notificationCountTextView.text = String.format(
                                    Locale.getDefault(),
                                    "%d",
                                    state.notifications.count()
                                )
                            } else {
                                notificationCountTextView.text = ""
                            }
                        }
                    }
                }
            }
        }
    }

    // LightningOS: frosted glass as applied when this screen was built
    private var glassApplied = false

    override fun onResume() {
        super.onResume()
        if (glassApplied != FrostedGlass.isOn(this)) {
            recreate()
            return
        }
        updateContinueCard()
        updateWeather()
    }

    // LightningOS: weather pill text
    private fun updateWeather() {
        val pill = findViewById<TextView>(R.id.weatherTextView) ?: return
        org.lineageos.tv.launcher.utils.Weather.load(this, lifecycleScope) { text ->
            pill.text = text ?: getString(R.string.weather_add)
        }
    }

    // LightningOS: blurred backdrop of the focused app, cross-faded
    private val backdropHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingBackdrop: Runnable? = null

    override fun showBackdrop(drawable: android.graphics.drawable.Drawable?) {
        // the frosted glass backdrop replaces the app-art one
        if (glassApplied) return
        val backdrop = findViewById<ImageView>(R.id.backdrop) ?: return
        // a separate copy: the card's ImageView keeps using the original
        val copy = drawable?.constantState?.newDrawable(resources)?.mutate() ?: return
        pendingBackdrop?.let { backdropHandler.removeCallbacks(it) }
        pendingBackdrop = Runnable {
            backdrop.animate().cancel()
            backdrop.animate().alpha(0f).setDuration(120).withEndAction {
                backdrop.setImageDrawable(copy)
                backdrop.animate().alpha(1f).setDuration(300).start()
            }.start()
        }.also {
            // wait until focus settles, so fast scrolling doesn't flicker
            backdropHandler.postDelayed(it, 180)
        }
    }

    // LightningOS: Continue card for the last app launched from Catapult
    private fun updateContinueCard() {
        val card = findViewById<View>(R.id.continueCard) ?: return
        val packageName = org.lineageos.tv.launcher.utils.RecentApp.get(this)
        val launchIntent = packageName?.let {
            packageManager.getLeanbackLaunchIntentForPackage(it)
                ?: packageManager.getLaunchIntentForPackage(it)
        }
        val appInfo = packageName?.let {
            runCatching { packageManager.getApplicationInfo(it, 0) }.getOrNull()
        }
        if (packageName == null || launchIntent == null || appInfo == null ||
            !org.lineageos.tv.launcher.utils.KidsMode.isAllowed(this, packageName)
        ) {
            card.visibility = View.GONE
            return
        }

        val label = packageManager.getApplicationLabel(appInfo).toString()
        val icon = packageManager.getApplicationIcon(appInfo)
        findViewById<ImageView>(R.id.continueIcon).setImageDrawable(icon)
        findViewById<TextView>(R.id.continueTitle).text = label
        card.contentDescription = "${getString(R.string.continue_watching)} $label"

        org.lineageos.tv.launcher.utils.IconColors.dominant(packageName, icon)?.let { color ->
            val colors = org.lineageos.tv.launcher.utils.IconColors.forCard(this, color)
            card.backgroundTintList = android.content.res.ColorStateList.valueOf(colors.container)
            findViewById<TextView>(R.id.continueTitle).setTextColor(colors.content)
            findViewById<TextView>(R.id.continueSubtitle).setTextColor(colors.content)
        }

        card.setOnClickListener {
            runCatching { startActivity(launchIntent) }
        }
        card.visibility = View.VISIBLE
    }

    override fun onStart() {
        super.onStart()
        if (NotificationUtils.notificationPermissionGranted(this)) {
            notificationViewModel.bindService(this)
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        if (NotificationUtils.notificationPermissionGranted(this)) {
            notificationViewModel.unbindService(this)
        }
    }

    private fun setupAssistantButtons(assistIntent: Intent) {
        voiceAssistantButton.setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.guard(this) { startActivity(assistIntent) }
        }

        val keyboardAssistantIntent = Intent(assistIntent).apply {
            putExtra(Intent.EXTRA_ASSIST_INPUT_HINT_KEYBOARD, true)
        }
        keyboardAssistantButton.setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.guard(this) {
                startActivity(keyboardAssistantIntent)
            }
        }

        val transition = Slide().apply {
            slideEdge = Gravity.START
            duration = 400
        }
        // LightningOS: on touch screens there's no focus, so a tap opens the assistant
        assistantHintImageView.setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.guard(this) {
                runCatching { startActivity(assistIntent) }
            }
        }

        assistantHintImageView.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                transition.removeTarget(assistantHintImageView)
                transition.addTarget(assistantButtonsContainer)
                TransitionManager.beginDelayedTransition(topBarContainer, transition)
                assistantHintImageView.isVisible = false
                assistantButtonsContainer.isVisible = true
            }
        }

        val assistantButtonFocusListener = View.OnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                if (!keyboardAssistantButton.hasFocus() && !voiceAssistantButton.hasFocus()) {
                    transition.removeTarget(assistantButtonsContainer)
                    transition.addTarget(assistantHintImageView)
                    TransitionManager.beginDelayedTransition(topBarContainer, transition)
                    assistantButtonsContainer.isVisible = false
                    assistantHintImageView.isVisible = true
                }
            }
        }

        keyboardAssistantButton.onFocusChangeListener = assistantButtonFocusListener
        voiceAssistantButton.onFocusChangeListener = assistantButtonFocusListener
    }

    private fun askForHomeRoleIfNeeded() {
        if (!AppManager.isSystemApp(this) && roleManager.roleCanBeRequested(RoleManager.ROLE_HOME)
            && !sharedPreferences.homeRoleRequestDialogDismissed
        ) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.home_role_request_dialog_title)
                .setMessage(R.string.home_role_request_dialog_message)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    homeRoleActivityRequestLauncher.launch(
                        roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
                    )
                }
                .setNeutralButton(R.string.home_role_request_dialog_neutral) { _, _ ->
                    // Do nothing
                }
                .setNegativeButton(R.string.home_role_request_dialog_negative) { _, _ ->
                    sharedPreferences.homeRoleRequestDialogDismissed = true
                }
                .show().also {
                    it.getButton(DialogInterface.BUTTON_NEUTRAL).requestFocus()
                }
        }
    }
}
