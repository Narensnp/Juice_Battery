package com.juice.battery

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import com.juice.battery.service.BatteryMonitor
import com.juice.battery.ui.JuiceRoot

class MainActivity : ComponentActivity() {

    /** Device to open from a notification tap, consumed by the UI once shown. */
    private val pendingDeviceKey = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDeviceKey.value = intent?.getStringExtra(EXTRA_DEVICE_KEY)
        val container = juiceContainer
        setContent {
            JuiceRoot(
                container = container,
                pendingDeviceKey = pendingDeviceKey.value,
                onPendingDeviceHandled = { pendingDeviceKey.value = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_DEVICE_KEY)?.let { pendingDeviceKey.value = it }
    }

    override fun onStart() {
        super.onStart()
        // While Juice is on screen, monitor with low-latency scanning.
        juiceContainer.monitor.acquire(BatteryMonitor.TAG_UI)
    }

    override fun onResume() {
        super.onResume()
        juiceContainer.refreshPermissions()
    }

    override fun onStop() {
        juiceContainer.monitor.release(BatteryMonitor.TAG_UI)
        super.onStop()
    }

    companion object {
        const val EXTRA_DEVICE_KEY = "com.juice.battery.extra.DEVICE_KEY"
    }
}
