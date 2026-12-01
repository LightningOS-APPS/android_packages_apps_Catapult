/*
 * SPDX-FileCopyrightText: LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.tv.launcher

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.system.exitProcess

/**
 * LightningOS: shows the stack trace of a crash so it can be copied without adb.
 * Runs in its own process (see the manifest), so it survives the launcher crashing.
 */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val trace = intent.getStringExtra(EXTRA_TRACE).orEmpty()
        val pad = (24 * resources.displayMetrics.density).toInt()

        val traceView = TextView(this).apply {
            this.text = trace
            setTextIsSelectable(true)
            textSize = 12f
            typeface = Typeface.MONOSPACE
        }
        val copy = Button(this).apply {
            text = "Copy"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Catapult crash", trace))
                Toast.makeText(this@CrashActivity, "Copied", Toast.LENGTH_SHORT).show()
            }
        }
        val close = Button(this).apply {
            text = "Close"
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            this.text = "Catapult crashed"
            textSize = 22f
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            addView(title)
            addView(LinearLayout(this@CrashActivity).apply {
                addView(copy)
                addView(close)
            })
            addView(ScrollView(this@CrashActivity).apply { addView(traceView) })
        })
        copy.requestFocus()
    }

    companion object {
        private const val EXTRA_TRACE = "trace"

        fun install(app: Application) {
            // don't install inside the crash screen's own process
            if (Application.getProcessName().endsWith(":crash")) return

            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                runCatching {
                    val trace = "Catapult on ${Build.MANUFACTURER} ${Build.MODEL}, " +
                            "Android ${Build.VERSION.RELEASE}\nThread: ${thread.name}\n\n" +
                            error.stackTraceToString()
                    app.startActivity(
                        Intent(app, CrashActivity::class.java)
                            .putExtra(EXTRA_TRACE, trace)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    Process.killProcess(Process.myPid())
                    exitProcess(10)
                }
                previous?.uncaughtException(thread, error)
            }
        }
    }
}
