/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher.utils

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.lineageos.tv.launcher.R
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * LightningOS: current weather for a city the user picks, from Open-Meteo
 * (free, no account or API key, no location permission).
 */
object Weather {
    private const val KEY_LAT = "lightning_weather_lat"
    private const val KEY_LON = "lightning_weather_lon"
    private const val KEY_CITY = "lightning_weather_city"
    private const val KEY_TEXT = "lightning_weather_text"
    private const val KEY_TIME = "lightning_weather_time"
    private const val REFRESH_MS = 30 * 60 * 1000L

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)

    fun hasCity(context: Context) = prefs(context).contains(KEY_LAT)

    fun city(context: Context): String? = prefs(context).getString(KEY_CITY, null)

    private val fahrenheit: Boolean
        get() = Locale.getDefault().country in setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW")

    private fun get(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        return try {
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun describe(context: Context, code: Int) = context.getString(
        when (code) {
            0 -> R.string.weather_clear
            1, 2 -> R.string.weather_partly_cloudy
            3 -> R.string.weather_cloudy
            45, 48 -> R.string.weather_fog
            in 51..57 -> R.string.weather_drizzle
            in 61..67, in 80..82 -> R.string.weather_rain
            in 71..77, 85, 86 -> R.string.weather_snow
            in 95..99 -> R.string.weather_storm
            else -> R.string.weather_cloudy
        }
    )

    /** Shows the cached text, then refreshes it if older than 30 minutes. */
    fun load(context: Context, scope: CoroutineScope, show: (String?) -> Unit) {
        if (!hasCity(context)) {
            show(null)
            return
        }
        val prefs = prefs(context)
        show(prefs.getString(KEY_TEXT, null))
        if (System.currentTimeMillis() - prefs.getLong(KEY_TIME, 0L) < REFRESH_MS) return

        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val lat = prefs.getFloat(KEY_LAT, 0f)
                    val lon = prefs.getFloat(KEY_LON, 0f)
                    val unit = if (fahrenheit) "&temperature_unit=fahrenheit" else ""
                    val current = get(
                        "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                                "&current=temperature_2m,weather_code$unit"
                    ).getJSONObject("current")
                    val temp = Math.round(current.getDouble("temperature_2m"))
                    "$temp° ${describe(context, current.getInt("weather_code"))}"
                }.getOrNull()
            }
            if (text != null) {
                prefs.edit().putString(KEY_TEXT, text)
                    .putLong(KEY_TIME, System.currentTimeMillis()).apply()
                show(text)
            }
        }
    }

    /** Asks for a city name, looks it up and saves it. */
    fun askForCity(context: Context, scope: CoroutineScope, onSaved: () -> Unit) {
        val pad = (24 * context.resources.displayMetrics.density).toInt()
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setHint(R.string.weather_city_hint)
            isSingleLine = true
            setText(city(context).orEmpty())
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.weather_set_city)
            .setView(FrameLayout(context).apply {
                setPadding(pad, pad / 2, pad, 0)
                addView(input)
            })
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.weather_remove) { _, _ ->
                prefs(context).edit().remove(KEY_LAT).remove(KEY_LON).remove(KEY_CITY)
                    .remove(KEY_TEXT).remove(KEY_TIME).apply()
                onSaved()
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) return@setPositiveButton
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            get(
                                "https://geocoding-api.open-meteo.com/v1/search?count=1&name=" +
                                        URLEncoder.encode(name, "UTF-8")
                            ).getJSONArray("results").getJSONObject(0)
                        }.getOrNull()
                    }
                    if (result == null) {
                        Toast.makeText(context, R.string.weather_city_not_found, Toast.LENGTH_SHORT)
                            .show()
                        return@launch
                    }
                    prefs(context).edit()
                        .putFloat(KEY_LAT, result.getDouble("latitude").toFloat())
                        .putFloat(KEY_LON, result.getDouble("longitude").toFloat())
                        .putString(KEY_CITY, result.optString("name", name))
                        .remove(KEY_TEXT).remove(KEY_TIME)
                        .apply()
                    onSaved()
                }
            }
            .show()
        input.requestFocus()
    }
}
