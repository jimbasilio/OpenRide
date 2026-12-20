package dev.digitalducktape.openride.core.ble

import dev.digitalducktape.openride.core.sensor.BikeMetrics
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class FtmsProtocolTest {

    @Test
    fun `encodeIndoorBikeData encodes speed, cadence, resistance, and power per FTMS v1_0`() {
        val bytes = FtmsProtocol.encodeIndoorBikeData(
            BikeMetrics(cadenceRpm = 85, resistancePercent = 42, powerWatts = 195, speedMph = 20.0),
        )
        assertEquals(10, bytes.size)

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(FtmsProtocol.INDOOR_BIKE_FLAGS, buf.short.toInt() and 0xFFFF)
        // 20.0 mph * 1.609344 km/h * 100 = 3218.688 -> 3219 (32.19 km/h)
        assertEquals(3219, buf.short.toInt() and 0xFFFF)
        // 85 rpm * 2 = 170 (0.5 rpm units)
        assertEquals(170, buf.short.toInt() and 0xFFFF)
        assertEquals(42, buf.short.toInt())
        assertEquals(195, buf.short.toInt())
    }

    @Test
    fun `encodeIndoorBikeData clamps negative and extreme readings safely`() {
        val low = FtmsProtocol.encodeIndoorBikeData(
            BikeMetrics(cadenceRpm = -5, resistancePercent = -10, powerWatts = -20, speedMph = -3.0),
        )
        val lowBuf = ByteBuffer.wrap(low).order(ByteOrder.LITTLE_ENDIAN)
        lowBuf.short // flags
        assertEquals(0, lowBuf.short.toInt() and 0xFFFF)
        assertEquals(0, lowBuf.short.toInt() and 0xFFFF)
        assertEquals(0, lowBuf.short.toInt())
        assertEquals(0, lowBuf.short.toInt())

        val high = FtmsProtocol.encodeIndoorBikeData(
            BikeMetrics(cadenceRpm = 200, resistancePercent = 140, powerWatts = 50_000, speedMph = 40.0),
        )
        val highBuf = ByteBuffer.wrap(high).order(ByteOrder.LITTLE_ENDIAN)
        highBuf.short // flags
        assertEquals(6437, highBuf.short.toInt() and 0xFFFF)
        assertEquals(400, highBuf.short.toInt() and 0xFFFF)
        assertEquals(100, highBuf.short.toInt())
        assertEquals(Short.MAX_VALUE.toInt(), highBuf.short.toInt())
    }

    @Test
    fun `encodeFeature advertises cadence, resistance, and power as read-only`() {
        val bytes = FtmsProtocol.encodeFeature()
        assertEquals(8, bytes.size)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals((1 shl 1) or (1 shl 7) or (1 shl 14), buf.int)
        assertEquals(0, buf.int)
    }

    @Test
    fun `encodeResistanceRange encodes 0 to 100 in steps of 1`() {
        val bytes = FtmsProtocol.encodeResistanceRange()
        assertEquals(6, bytes.size)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0, buf.short.toInt())
        assertEquals(100, buf.short.toInt())
        assertEquals(1, buf.short.toInt() and 0xFFFF)
    }
}
