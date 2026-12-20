package dev.digitalducktape.openride.core.ble

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether OpenRide broadcasts live bike metrics over standard Bluetooth FTMS (`0x1826`) so
 * external apps or watches can read speed, cadence, resistance, and power.
 *
 * Off by default so OpenRide never collides with another BLE broadcaster (such as Grupetto)
 * unless the rider explicitly enables it in Settings.
 */
interface FtmsBroadcastSettings {
    val enabled: StateFlow<Boolean>
    fun set(on: Boolean)
}

/** In-memory store for unit tests. */
class InMemoryFtmsBroadcastSettings(initial: Boolean = false) : FtmsBroadcastSettings {
    private val state = MutableStateFlow(initial)
    override val enabled: StateFlow<Boolean> = state.asStateFlow()
    override fun set(on: Boolean) {
        state.value = on
    }
}

/** SharedPreferences-backed store. Off by default. */
class SharedPrefsFtmsBroadcastSettings(context: Context) : FtmsBroadcastSettings {
    private val prefs = context.applicationContext.getSharedPreferences("ble_ftms", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    override val enabled: StateFlow<Boolean> = state.asStateFlow()

    override fun set(on: Boolean) {
        if (on == state.value) return
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        state.value = on
    }

    private companion object {
        const val KEY_ENABLED = "ftms_broadcast_enabled"
    }
}
