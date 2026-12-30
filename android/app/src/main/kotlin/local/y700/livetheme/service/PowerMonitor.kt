package local.y700.livetheme.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import local.y700.livetheme.core.PowerPolicy

/**
 * Monitors AC/USB/wireless/dock power attachment and battery percentage.
 *
 * CRITICAL Y700 INVARIANT:
 * Always determine plugged state exclusively via BatteryManager.EXTRA_PLUGGED != 0
 * (PowerPolicy.isPlugged). NEVER check BATTERY_STATUS_CHARGING, because Lenovo Y700
 * 60% charge-protection mode reports BATTERY_STATUS_NOT_CHARGING while plugged in.
 */
class PowerMonitor(
    private val context: Context,
    private val onPowerChanged: (plugged: Boolean, batteryPct: Int) -> Unit,
) {
    @Volatile
    var isPlugged: Boolean = false
        private set

    @Volatile
    var batteryPct: Int = 100
        private set

    private var started = false
    private var initialized = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBatteryIntent(intent, forceNotify = false)
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                -> {
                    val sticky = context.registerReceiver(
                        null,
                        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                        Context.RECEIVER_NOT_EXPORTED,
                    )
                    handleBatteryIntent(sticky, forceNotify = false)
                }
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        val sticky = context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        handleBatteryIntent(sticky, forceNotify = true)
    }

    fun stop() {
        if (!started) return
        started = false
        try {
            context.unregisterReceiver(receiver)
        } catch (_: IllegalArgumentException) {
            // Receiver was already unregistered.
        }
    }

    private fun handleBatteryIntent(intent: Intent?, forceNotify: Boolean) {
        if (intent == null) {
            if (forceNotify && !initialized) {
                initialized = true
                onPowerChanged(isPlugged, batteryPct)
            }
            return
        }

        val extraPlugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val newPlugged = PowerPolicy.isPlugged(extraPlugged)

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val newPct = if (level >= 0 && scale > 0) {
            ((level * 100) / scale).coerceIn(0, 100)
        } else {
            batteryPct
        }

        val changed = !initialized || newPlugged != isPlugged || newPct != batteryPct
        isPlugged = newPlugged
        batteryPct = newPct
        initialized = true

        if (changed || forceNotify) {
            onPowerChanged(isPlugged, batteryPct)
        }
    }
}
