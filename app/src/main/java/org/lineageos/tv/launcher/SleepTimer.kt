/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * LightningOS: puts the TV to sleep after 15 to 120 minutes. Uses the same system call as
 * the quick panel's Sleep button, so it needs Catapult to be a system app.
 */
object SleepTimer {
    private const val KEY_END = "lightning_sleep_timer_end"
    private val MINUTES = intArrayOf(15, 30, 60, 90, 120)

    private fun pendingIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, SleepTimerReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Minutes left, or null when no timer is set. */
    fun remainingMinutes(context: Context): Int? {
        val end = PreferenceManager.getDefaultSharedPreferences(context).getLong(KEY_END, 0L)
        val left = end - SystemClock.elapsedRealtime()
        return if (end == 0L || left <= 0) null else ((left + 59_999) / 60_000).toInt()
    }

    fun set(context: Context, minutes: Int) {
        val end = SystemClock.elapsedRealtime() + minutes * 60_000L
        context.getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end, pendingIntent(context))
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putLong(KEY_END, end).apply()
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(pendingIntent(context))
        PreferenceManager.getDefaultSharedPreferences(context).edit().remove(KEY_END).apply()
    }

    fun showDialog(context: Context, onChanged: () -> Unit) {
        val labels = arrayOf(context.getString(R.string.sleep_timer_off)) +
                MINUTES.map { context.getString(R.string.sleep_timer_minutes, it) }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.sleep_timer)
            .setItems(labels) { _, which ->
                if (which == 0) cancel(context) else set(context, MINUTES[which - 1])
                onChanged()
            }
            .show()
    }

    internal fun sleepNow(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().remove(KEY_END).apply()
        runCatching {
            context.getSystemService(PowerManager::class.java).goToSleep(
                SystemClock.uptimeMillis(),
                PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON,
                0
            )
        }
    }
}

class SleepTimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SleepTimer.sleepNow(context)
    }
}
