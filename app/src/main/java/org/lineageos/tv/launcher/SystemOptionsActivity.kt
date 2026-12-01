/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.ActivityOptions
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.icu.text.DateFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TransportInfo
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.SpannableString
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManagerGlobal
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.viewModels
import androidx.appcompat.content.res.AppCompatResources
import androidx.leanback.widget.VerticalGridView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch
import org.lineageos.tv.launcher.ext.NetworkState
import org.lineageos.tv.launcher.ext.getIcon
import org.lineageos.tv.launcher.ext.networkCallbackFlow
import org.lineageos.tv.launcher.notification.NotificationAdapter
import org.lineageos.tv.launcher.notification.NotificationUtils
import org.lineageos.tv.launcher.notification.ServiceConnectionState
import org.lineageos.tv.launcher.utils.AppManager
import org.lineageos.tv.launcher.view.NotificationItemView
import org.lineageos.tv.launcher.view.TwoLineButton
import org.lineageos.tv.launcher.viewmodels.BatteryViewModel
import org.lineageos.tv.launcher.viewmodels.NotificationViewModel
import java.util.Calendar

class SystemOptionsActivity : ModalActivity(R.layout.activity_system_options),
    NotificationAdapter.OnItemActionListener {
    // View model
    private val notificationViewModel: NotificationViewModel by viewModels()
    private val batteryModel: BatteryViewModel by viewModels()

    // Views
    private val allowNotificationAccessMaterialButton by lazy { findViewById<MaterialButton>(R.id.allowNotificationAccessMaterialButton)!! }
    private val bluetoothTwoLineButton by lazy { findViewById<TwoLineButton>(R.id.bluetoothTwoLineButton)!! }
    private val batteryPercentageTextView by lazy { findViewById<TextView>(R.id.batteryPercentageTextView)!! }
    private val dateTextView by lazy { findViewById<TextView>(R.id.dateTextView)!! }
    private val networkTwoLineButton by lazy { findViewById<TwoLineButton>(R.id.networkTwoLineButton)!! }
    private val noNotificationAccessLinearLayout by lazy { findViewById<LinearLayout>(R.id.noNotificationAccessLinearLayout)!! }
    private val noNotificationsTextView by lazy { findViewById<TextView>(R.id.noNotificationsTextView)!! }
    private val notificationsVerticalGridView by lazy { findViewById<VerticalGridView>(R.id.notificationsVerticalGridView)!! }
    private val powerMaterialButton by lazy { findViewById<MaterialButton>(R.id.powerMaterialButton)!! }
    private val settingsButton by lazy { findViewById<MaterialButton>(R.id.settingsMaterialButton)!! }
    private val sleepMaterialButton by lazy { findViewById<MaterialButton>(R.id.sleepMaterialButton)!! }
    private val whatsNewButton by lazy { findViewById<MaterialButton>(R.id.whatsNewMaterialButton)!! }
    private val sleepTimerButton by lazy { findViewById<MaterialButton>(R.id.sleepTimerMaterialButton)!! }
    private val screensaverButton by lazy { findViewById<MaterialButton>(R.id.screensaverMaterialButton)!! }
    private val inputsButton by lazy { findViewById<MaterialButton>(R.id.inputsMaterialButton)!! }
    private val kidsButton by lazy { findViewById<MaterialButton>(R.id.kidsMaterialButton)!! }
    private val glassButton by lazy { findViewById<MaterialButton>(R.id.glassMaterialButton)!! }

    // LightningOS: Kids profile tile label
    private val kidsDefaultBackground by lazy { kidsButton.backgroundTintList }
    private val kidsDefaultIcon by lazy { kidsButton.iconTint }

    private fun updateKidsButton() {
        val on = org.lineageos.tv.launcher.utils.KidsMode.isOn(this)
        kidsDefaultBackground
        kidsDefaultIcon
        kidsButton.contentDescription = getString(
            if (on) R.string.kids_profile_on else R.string.kids_profile_off
        )
        kidsButton.tooltipText = kidsButton.contentDescription
        if (on) {
            kidsButton.backgroundTintList = android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(
                    kidsButton, com.google.android.material.R.attr.colorPrimary
                )
            )
            kidsButton.iconTint = android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(
                    kidsButton, com.google.android.material.R.attr.colorOnPrimary
                )
            )
        } else {
            kidsButton.backgroundTintList = kidsDefaultBackground
            kidsButton.iconTint = kidsDefaultIcon
        }
    }

    // LightningOS: HDMI and other passthrough inputs (TVs only)
    private fun passthroughInputs(): List<android.media.tv.TvInputInfo> = runCatching {
        getSystemService(android.media.tv.TvInputManager::class.java)
            ?.tvInputList.orEmpty()
            .filter { it.isPassthroughInput }
    }.getOrDefault(emptyList())

    private fun showInputs() {
        val inputs = passthroughInputs()
        if (inputs.isEmpty()) {
            android.widget.Toast.makeText(this, R.string.no_inputs, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.inputs)
            .setItems(inputs.map { it.loadLabel(this).toString() }.toTypedArray()) { _, which ->
                runCatching {
                    startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.media.tv.TvContract.buildChannelUriForPassthroughInput(
                                inputs[which].id
                            )
                        )
                    )
                    finish()
                }
            }
            .show()
    }

    // LightningOS: start the screensaver now
    private fun startScreensaver() {
        // When no screensaver is turned on, Android silently ignores the request,
        // so send the user to the screensaver settings instead.
        val enabled = runCatching {
            android.provider.Settings.Secure.getInt(contentResolver, "screensaver_enabled") != 0
        }.getOrDefault(true)
        val started = enabled && runCatching {
            startActivity(
                android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .setClassName("com.android.systemui", "com.android.systemui.Somnambulator")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        if (!started) {
            runCatching {
                startActivity(android.content.Intent(android.provider.Settings.ACTION_DREAM_SETTINGS))
            }
        }
        finish()
    }

    // LightningOS
    private fun updateSleepTimerButton() {
        sleepTimerButton.text = SleepTimer.remainingMinutes(this)?.let {
            getString(R.string.sleep_timer_remaining, it)
        } ?: getString(R.string.sleep_timer)
    }

    private val notificationAdapter: NotificationAdapter by lazy { NotificationAdapter(this) }

    private val connectivityManager by lazy { getSystemService(ConnectivityManager::class.java)!! }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // LightningOS: frosted glass switch (lit up while on)
        if (FrostedGlass.isOn(this)) {
            glassButton.backgroundTintList = android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(
                    glassButton, com.google.android.material.R.attr.colorPrimary
                )
            )
            glassButton.iconTint = android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(
                    glassButton, com.google.android.material.R.attr.colorOnPrimary
                )
            )
        }
        glassButton.setOnClickListener {
            // the home screen behind rebuilds itself when it comes back
            FrostedGlass.set(this, !FrostedGlass.isOn(this))
        }
        FrostedGlass.applyIfOn(this)

        // LightningOS: screensaver, inputs, Kids profile
        screensaverButton.setOnClickListener { startScreensaver() }
        inputsButton.setOnClickListener { showInputs() }
        inputsButton.visibility =
            if (passthroughInputs().isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        updateKidsButton()
        kidsButton.setOnClickListener {
            org.lineageos.tv.launcher.utils.KidsMode.toggle(this) { updateKidsButton() }
        }

        // LightningOS
        whatsNewButton.setOnClickListener {
            startActivity(android.content.Intent(this, ChangelogActivity::class.java))
        }

        // Animate
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                OVERRIDE_TRANSITION_OPEN,
                R.anim.slide_in_right,
                R.anim.slide_out_right
            )
            overrideActivityTransition(
                OVERRIDE_TRANSITION_CLOSE,
                R.anim.slide_in_right,
                R.anim.slide_out_right
            )
        }

        // Date
        val currentDate = Calendar.getInstance().time
        dateTextView.text = DateFormat.getPatternInstance(DateFormat.YEAR_ABBR_MONTH_WEEKDAY_DAY)
            .format(currentDate)

        // Wi-Fi & Bluetooth
        setNetworkButton()
        setBluetoothButton()

        settingsButton.setOnClickListener {
            startActivity(SETTINGS)
        }

        allowNotificationAccessMaterialButton.setOnClickListener {
            startActivity(NOTIFICATION_SETTINGS)
        }

        notificationsVerticalGridView.adapter = notificationAdapter

        if (AppManager.isSystemApp(this)) {
            sleepMaterialButton.setOnClickListener {
                val pm: PowerManager = getSystemService(PowerManager::class.java) as PowerManager
                pm.goToSleep(
                    SystemClock.uptimeMillis(),
                    PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON,
                    0
                )
            }

            powerMaterialButton.setOnClickListener {
                val wm = WindowManagerGlobal.getWindowManagerService()
                wm?.showGlobalActions()
            }

            // LightningOS: sleep timer
            updateSleepTimerButton()
            sleepTimerButton.setOnClickListener {
                SleepTimer.showDialog(this) { updateSleepTimerButton() }
            }
        } else {
            sleepMaterialButton.visibility = View.GONE
            powerMaterialButton.visibility = View.GONE
            sleepTimerButton.visibility = View.GONE
        }

        // Wi-Fi callbacks
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()

        lifecycleScope.launch {
            connectivityManager.networkCallbackFlow(request).collect {
                when (it) {
                    is NetworkState.Available -> setNetworkButton(
                        capabilities = connectivityManager.getNetworkCapabilities(it.network)
                    )

                    is NetworkState.Lost -> setNetworkButton(
                        capabilities = connectivityManager.getNetworkCapabilities(it.network)
                    )

                    is NetworkState.CapabilitiesChanged ->
                        setNetworkButton(
                            transportInfo = it.networkCapabilities.transportInfo,
                            capabilities = it.networkCapabilities
                        )
                }
            }
        }

        networkTwoLineButton.setOnClickListener {
            startActivity(WIFI_SETTINGS)
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                notificationViewModel.state.collect { state ->
                    when (state) {
                        is ServiceConnectionState.Connected -> {
                            // Ignore
                        }

                        is ServiceConnectionState.Disconnected -> {
                            if (NotificationUtils.notificationPermissionGranted(this@SystemOptionsActivity)) {
                                notificationAdapter.submitList(emptyList())
                                noNotificationsTextView.visibility = View.VISIBLE
                            } else {
                                noNotificationAccessLinearLayout.visibility = View.VISIBLE
                                noNotificationsTextView.visibility = View.GONE
                            }
                            notificationsVerticalGridView.visibility = View.GONE
                        }

                        is ServiceConnectionState.Notifications -> {
                            if (state.notifications.isEmpty() || state.currentRanking == null) {
                                noNotificationsTextView.visibility = View.VISIBLE
                                notificationsVerticalGridView.visibility = View.GONE
                                return@collect
                            }

                            val statusBarNotifications = ArrayList<StatusBarNotification>()
                            for (key in state.currentRanking.orderedKeys) {
                                val sbn: StatusBarNotification? = state.notifications[key]
                                if (sbn != null) {
                                    statusBarNotifications.add(sbn)
                                }
                            }

                            notificationAdapter.submitList(statusBarNotifications)
                            noNotificationsTextView.visibility = View.GONE
                            notificationsVerticalGridView.visibility = View.VISIBLE
                        }
                    }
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
    }

    override fun onStart() {
        super.onStart()
        if (!NotificationUtils.notificationPermissionGranted(this)) {
            noNotificationAccessLinearLayout.visibility = View.VISIBLE
            noNotificationsTextView.visibility = View.GONE
            notificationsVerticalGridView.visibility = View.GONE
            return
        }

        notificationViewModel.bindService(this)
    }

    override fun onResume() {
        super.onResume()
        if (NotificationUtils.notificationPermissionGranted(this)) {
            noNotificationAccessLinearLayout.visibility = View.GONE
        } else {
            noNotificationAccessLinearLayout.visibility = View.VISIBLE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (NotificationUtils.notificationPermissionGranted(this)) {
            notificationViewModel.unbindService(this)
        }
    }

    private fun setNetworkButton(
        transportInfo: TransportInfo? = null,
        capabilities: NetworkCapabilities? = connectivityManager.getNetworkCapabilities(
            connectivityManager.activeNetwork
        )
    ) {
        val networkString: String
        val networkIcon: Int
        if (capabilities == null ||
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
            !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        ) {
            // No internet connection
            networkString = resources.getString(R.string.not_connected)
            networkIcon = R.drawable.ic_wifi_not_connected
        } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            // Ethernet connection
            networkString = resources.getString(R.string.connected)
            networkIcon = R.drawable.ic_ethernet
        } else if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            // Wi-Fi connection
            if (transportInfo is WifiInfo) {
                val wifiManager = getSystemService(WifiManager::class.java)!!
                val wifiStrength = wifiManager.calculateSignalLevel(transportInfo.rssi)
                networkString = resources.getString(R.string.connected)
                networkIcon = wifiIcons[wifiStrength.coerceIn(0, wifiIcons.size - 1)]
            } else {
                networkString = resources.getString(R.string.not_connected)
                networkIcon = R.drawable.ic_wifi_not_connected
            }
        } else {
            // Unknown transport type
            networkString = resources.getString(R.string.unknown)
            networkIcon = R.drawable.ic_wifi_not_connected
        }

        networkTwoLineButton.icon = AppCompatResources.getDrawable(this, networkIcon)

        val networkSpan =
            SpannableString(resources.getString(R.string.network_status, networkString))
        networkTwoLineButton.setSpan(networkSpan)
    }

    private fun setBluetoothButton() {
        var btString = resources.getString(R.string.disabled)
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (bluetoothAdapter != null && bluetoothAdapter.isEnabled) {
            btString = resources.getString(R.string.enabled)
        }

        val btSpan = SpannableString(resources.getString(R.string.bluetooth_status, btString))
        bluetoothTwoLineButton.setSpan(btSpan)

        bluetoothTwoLineButton.setOnClickListener {
            startActivity(BLUETOOTH_SETTINGS)
        }
    }

    override fun onItemClick(view: NotificationItemView) {
        val notification = view.statusBarNotification?.notification ?: return
        try {
            if (notification.contentIntent != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val activityOptions = ActivityOptions.makeBasic()
                    activityOptions.pendingIntentBackgroundActivityStartMode =
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                    notification.contentIntent?.send(activityOptions.toBundle())
                } else {
                    notification.contentIntent?.send()
                }
            }

            view.statusBarNotification?.let {
                if (NotificationUtils.shouldAutoCancel(it.notification)) {
                    notificationViewModel.cancelNotification(it.key)
                }
            }
        } catch (e: PendingIntent.CanceledException) {
            Log.d(
                "SystemOptionsActivity",
                "Pending intent canceled for : ${notification.contentIntent}"
            )
        }
    }

    override fun onKey(view: NotificationItemView, keyCode: Int, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) {
            return false
        }

        if (view.statusBarNotification?.isClearable == false) {
            return false
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (view.swipeStatus == NotificationItemView.SwipeStatus.LEFT) {
                    view.resetState()
                    view.statusBarNotification?.let { notificationViewModel.cancelNotification(it.key) }
                } else {
                    view.animateDismissLeft()
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (view.swipeStatus == NotificationItemView.SwipeStatus.RIGHT) {
                    view.resetState()
                    view.statusBarNotification?.let { notificationViewModel.cancelNotification(it.key) }
                } else {
                    view.animateDismissRight()
                }
                return true
            }

            KeyEvent.KEYCODE_DPAD_CENTER -> {
                if (view.swipeStatus != NotificationItemView.SwipeStatus.NONE) {
                    view.resetState()
                    view.statusBarNotification?.let { notificationViewModel.cancelNotification(it.key) }
                    return true
                }
                return false
            }

            else -> {
                if (view.swipeStatus != NotificationItemView.SwipeStatus.NONE) {
                    view.animateCloseDismiss()
                }
                return false
            }
        }
    }

    companion object {
        val SETTINGS: Intent = Intent(Settings.ACTION_SETTINGS)
        val WIFI_SETTINGS: Intent = Intent(Settings.ACTION_WIFI_SETTINGS)
        val BLUETOOTH_SETTINGS: Intent = Intent().apply {
            setClassName("com.android.tv.settings", "com.android.tv.settings.slice.SliceActivity")
            putExtra(
                "slice_uri",
                "content://com.android.tv.settings.accessories.sliceprovider/general"
            )
        }
        val NOTIFICATION_SETTINGS: Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

        val wifiIcons = intArrayOf(
            R.drawable.ic_wifi_signal_0,
            R.drawable.ic_wifi_signal_1,
            R.drawable.ic_wifi_signal_2,
            R.drawable.ic_wifi_signal_3,
            R.drawable.ic_wifi_signal_4
        )
    }
}
