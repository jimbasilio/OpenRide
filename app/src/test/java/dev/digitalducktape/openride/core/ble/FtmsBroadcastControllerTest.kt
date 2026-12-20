@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.digitalducktape.openride.core.ble

import dev.digitalducktape.openride.core.ride.FakeBikeDataSource
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FtmsBroadcastControllerTest {

    private class FakeFtmsBroadcaster : FtmsBroadcaster {
        private val _state = MutableStateFlow<FtmsBroadcastState>(FtmsBroadcastState.Off)
        override val state: StateFlow<FtmsBroadcastState> = _state.asStateFlow()
        var startCalls = 0
        var stopCalls = 0
        val published = mutableListOf<BikeMetrics>()

        override fun start() {
            startCalls++
            _state.value = FtmsBroadcastState.Broadcasting(connectedClients = 0)
        }

        override fun stop() {
            stopCalls++
            _state.value = FtmsBroadcastState.Off
        }

        override fun publish(metrics: BikeMetrics) {
            published += metrics
        }
    }

    @Test
    fun `stays off by default when setting is disabled`() = runTest {
        val settings = InMemoryFtmsBroadcastSettings(initial = false)
        val bike = FakeBikeDataSource()
        val broadcaster = FakeFtmsBroadcaster()

        FtmsBroadcastController(settings, bike, broadcaster, backgroundScope)
        advanceTimeBy(3_000)
        runCurrent()

        assertEquals(0, broadcaster.startCalls)
        assertTrue(broadcaster.published.isEmpty())
        assertEquals(FtmsBroadcastState.Off, broadcaster.state.value)
    }

    @Test
    fun `starts broadcasting when enabled and wanted, publishes at 1 Hz, and stops cleanly`() = runTest {
        val settings = InMemoryFtmsBroadcastSettings(initial = false)
        val wanted = MutableStateFlow(true)
        val bike = FakeBikeDataSource()
        val broadcaster = FakeFtmsBroadcaster()
        bike.setMetrics(cadenceRpm = 88, resistancePercent = 45, powerWatts = 210, speedMph = 19.5)

        FtmsBroadcastController(settings, bike, broadcaster, backgroundScope, wanted = wanted)
        runCurrent()
        assertEquals(0, broadcaster.startCalls)

        settings.set(true)
        runCurrent()
        assertEquals(1, broadcaster.startCalls)
        assertEquals(1, broadcaster.published.size)
        assertEquals(210, broadcaster.published.last().powerWatts)

        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(3, broadcaster.published.size)

        // Backgrounded with no active ride -> stops advertising immediately.
        wanted.value = false
        runCurrent()
        assertEquals(1, broadcaster.stopCalls)
        assertEquals(FtmsBroadcastState.Off, broadcaster.state.value)

        // Returning to foreground resumes broadcasting.
        wanted.value = true
        runCurrent()
        assertEquals(2, broadcaster.startCalls)
    }
}
