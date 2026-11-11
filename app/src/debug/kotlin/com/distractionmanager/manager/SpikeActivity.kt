package com.distractionmanager.manager

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class SpikeActivity : Activity() {
    private val reader = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll =
            ScrollView(this).apply {
                fitsSystemWindows = true
                addView(controls)
            }
        status = TextView(this)
        controls.addButton(R.string.spike_access) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        controls.addButton(R.string.spike_instant) { select(SpikeMode.INSTANT) }
        controls.addButton(R.string.spike_hold) { select(SpikeMode.HOLD) }
        controls.addButton(R.string.spike_delayed_hold) { select(SpikeMode.HOLD_WITH_DELAY) }
        controls.addButton(R.string.spike_fail_evaluation) { select(SpikeMode.FAIL_EVALUATION) }
        controls.addButton(R.string.spike_rollback) { select(SpikeMode.ROLLBACK_SAVE) }
        controls.addButton(R.string.spike_refresh) { refresh() }
        controls.addView(status)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        reader.shutdownNow()
        super.onDestroy()
    }

    private fun select(mode: SpikeMode) {
        spikePreferences().edit().putString(MODE_KEY, mode.name).apply()
        refresh()
    }

    private fun refresh() {
        reader.execute {
            val ids =
                try {
                    SpikeStore(applicationContext).use { it.recentIds().joinToString("\n") }
                } catch (_: android.database.sqlite.SQLiteException) {
                    getString(R.string.spike_read_failed)
                }
            runOnUiThread {
                if (!isDestroyed) {
                    val mode = spikePreferences().getString(MODE_KEY, SpikeMode.INSTANT.name)
                    status.text = getString(R.string.spike_status, mode, ids)
                }
            }
        }
    }

    private fun LinearLayout.addButton(
        label: Int,
        action: () -> Unit,
    ) {
        addView(
            Button(context).apply {
                setText(label)
                setOnClickListener { action() }
            },
        )
    }
}
