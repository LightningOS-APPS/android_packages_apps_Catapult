/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.utils

import android.content.Context
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.lineageos.tv.launcher.R
import java.security.MessageDigest

/**
 * LightningOS: Kids profile. Limits the launcher to chosen apps; settings, the quick panel
 * and turning it off need a 4-digit PIN. A soft lock: it controls what the launcher shows.
 */
object KidsMode {
    internal const val KEY_ON = "lightning_kids_on"
    internal const val KEY_ALLOWED = "lightning_kids_allowed"
    private const val KEY_PIN = "lightning_kids_pin"

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, false)

    fun allowed(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED, emptySet())?.toSet() ?: emptySet()

    fun isAllowed(context: Context, packageName: String) =
        !isOn(context) || packageName in allowed(context)

    private fun hash(context: Context, pin: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest("${context.packageName}:$pin".toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun pinField(context: Context, hint: Int): Pair<FrameLayout, EditText> {
        val pad = (24 * context.resources.displayMetrics.density).toInt()
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setHint(hint)
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
        }
        return FrameLayout(context).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        } to input
    }

    /** Runs [onOk] straight away when Kids profile is off, otherwise after the right PIN. */
    fun guard(context: Context, onOk: () -> Unit) {
        if (!isOn(context)) {
            onOk()
            return
        }
        val (view, input) = pinField(context, R.string.kids_enter_pin)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.kids_profile)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (hash(context, input.text.toString()) == prefs(context).getString(KEY_PIN, null)) {
                    onOk()
                } else {
                    Toast.makeText(context, R.string.kids_wrong_pin, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
        input.requestFocus()
    }

    /** Off: choose apps, then set a PIN. On: ask for the PIN, then turn off. */
    fun toggle(context: Context, onChanged: () -> Unit) {
        if (isOn(context)) {
            guard(context) {
                prefs(context).edit().putBoolean(KEY_ON, false).apply()
                onChanged()
            }
            return
        }
        chooseApps(context) { chosen ->
            setPin(context) { pinHash ->
                prefs(context).edit()
                    .putStringSet(KEY_ALLOWED, chosen)
                    .putString(KEY_PIN, pinHash)
                    .putBoolean(KEY_ON, true)
                    .apply()
                onChanged()
            }
        }
    }

    private fun chooseApps(context: Context, onChosen: (Set<String>) -> Unit) {
        val pm = context.packageManager
        val apps = (pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0
        ) + pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        ))
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        if (apps.isEmpty()) return

        val previous = allowed(context)
        val checked = BooleanArray(apps.size) { apps[it].first in previous }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.kids_choose_apps)
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on ->
                checked[i] = on
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.kids_next) { _, _ ->
                val chosen = apps.filterIndexed { i, _ -> checked[i] }.map { it.first }.toSet()
                if (chosen.isEmpty()) {
                    Toast.makeText(context, R.string.kids_choose_at_least_one, Toast.LENGTH_SHORT)
                        .show()
                } else {
                    onChosen(chosen)
                }
            }
            .show()
    }

    private fun setPin(context: Context, onSet: (String) -> Unit) {
        val (view, input) = pinField(context, R.string.kids_new_pin)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.kids_set_pin)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val pin = input.text.toString()
                if (pin.length != 4) {
                    Toast.makeText(context, R.string.kids_pin_length, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                confirmPin(context, pin, onSet)
            }
            .show()
        input.requestFocus()
    }

    private fun confirmPin(context: Context, pin: String, onSet: (String) -> Unit) {
        val (view, input) = pinField(context, R.string.kids_confirm_pin)
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.kids_set_pin)
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (input.text.toString() == pin) {
                    onSet(hash(context, pin))
                } else {
                    Toast.makeText(context, R.string.kids_pin_mismatch, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
        input.requestFocus()
    }
}
