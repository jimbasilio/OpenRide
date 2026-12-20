package dev.digitalducktape.openride.core.ble

import dev.digitalducktape.openride.core.sensor.BikeDataSource
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Live status of OpenRide's optional BLE FTMS broadcaster. */
sealed interface FtmsBroadcastState {
    data object Off : FtmsBroadcastState
    data object Starting : FtmsBroadcastState
    data class Broadcasting(val connectedClients: Int) : FtmsBroadcastState
    data class Unavailable(val reason: String) : FtmsBroadcastState
}

/** Narrow lifecycle/publish surface implemented by [AndroidFtmsBroadcaster] and fakes in tests. */
interface FtmsBroadcaster {
    val state: StateFlow<FtmsBroadcastState>
    fun start()
    fun stop()
    fun publish(metrics: BikeMetrics)
}

/**
 * Coordinates [FtmsBroadcaster] with the rider's opt-in setting and app/ride activity:
 * starts broadcasting only when [settings] is enabled AND OpenRide is in front or actively
 * recording a ride ([wanted]), and pushes `0x2AD2` Indoor Bike Data at a steady 1 Hz cadence.
 */
class FtmsBroadcastController(
    settings: FtmsBroadcastSettings,
    private val bikeDataSource: BikeDataSource,
    private val broadcaster: FtmsBroadcaster,
    private val scope: CoroutineScope,
    wanted: Flow<Boolean> = flowOf(true),
    private val publishIntervalMs: Long = DEFAULT_PUBLISH_INTERVAL_MS,
) {
    val state: StateFlow<FtmsBroadcastState> = broadcaster.state

    private var publishJob: Job? = null
    private var running = false

    init {
        combine(settings.enabled, wanted) { enabled, isWanted -> enabled && isWanted }
            .distinctUntilChanged()
            .onEach { active -> if (active) startBroadcasting() else stopBroadcasting() }
            .launchIn(scope)
    }

    private fun startBroadcasting() {
        if (running) return
        running = true
        broadcaster.start()
        publishJob = scope.launch {
            while (isActive) {
                broadcaster.publish(bikeDataSource.metrics.value)
                delay(publishIntervalMs)
            }
        }
    }

    private fun stopBroadcasting() {
        if (!running) return
        running = false
        publishJob?.cancel()
        publishJob = null
        broadcaster.stop()
    }

    fun stop() = stopBroadcasting()

    companion object {
        const val DEFAULT_PUBLISH_INTERVAL_MS = 1_000L
    }
}
