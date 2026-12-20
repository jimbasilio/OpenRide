package dev.digitalducktape.openride.core.ble

import dev.digitalducktape.openride.core.sensor.BikeMetrics
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Pure Bluetooth SIG Fitness Machine Service (FTMS v1.0, `0x1826`) wire encoding for a
 * read-only indoor bike broadcast.
 *
 * Implemented directly from the public Bluetooth SIG FTMS specification so external cycling
 * apps and watches (Apple Watch, Garmin, Zwift, etc.) can read live speed, cadence, resistance,
 * and power without any custom protocol. Target-setting / ERG writes are intentionally omitted.
 */
object FtmsProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb")
    val FEATURE_UUID: UUID = UUID.fromString("00002acc-0000-1000-8000-00805f9b34fb")
    val INDOOR_BIKE_DATA_UUID: UUID = UUID.fromString("00002ad2-0000-1000-8000-00805f9b34fb")
    val RESISTANCE_RANGE_UUID: UUID = UUID.fromString("00002ad6-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Indoor Bike Data (0x2AD2) flags:
    //   bit 0 = 0 -> Instantaneous Speed present (uint16, 0.01 km/h)
    //   bit 2 = 1 -> Instantaneous Cadence present (uint16, 0.5 rpm)
    //   bit 5 = 1 -> Resistance Level present (sint16, unitless)
    //   bit 6 = 1 -> Instantaneous Power present (sint16, W)
    const val INDOOR_BIKE_FLAGS: Int = 0x0004 or 0x0020 or 0x0040

    // Fitness Machine Feature (0x2ACC) machine-features bitmask:
    //   bit 1  -> Cadence Supported
    //   bit 7  -> Resistance Level Supported
    //   bit 14 -> Power Measurement Supported
    private const val MACHINE_FEATURES: Int = (1 shl 1) or (1 shl 7) or (1 shl 14)
    private const val TARGET_SETTING_FEATURES: Int = 0

    private const val MPH_TO_KMH_HUNDREDTHS = 160.9344

    /** 8-byte Fitness Machine Feature (`0x2ACC`) payload: machine features + target features (LE). */
    fun encodeFeature(): ByteArray = ByteArray(8).apply {
        putUInt32LE(0, MACHINE_FEATURES)
        putUInt32LE(4, TARGET_SETTING_FEATURES)
    }

    /** 6-byte Supported Resistance Level Range (`0x2AD6`): min 0, max 100, step 1 (LE). */
    fun encodeResistanceRange(min: Int = 0, max: Int = 100, step: Int = 1): ByteArray = ByteArray(6).apply {
        putInt16LE(0, min)
        putInt16LE(2, max)
        putInt16LE(4, step)
    }

    /**
     * 10-byte Indoor Bike Data (`0x2AD2`) notification payload:
     * `[flags:u16, speed:u16 (0.01 km/h), cadence:u16 (0.5 rpm), resistance:s16, power:s16 (W)]`.
     */
    fun encodeIndoorBikeData(metrics: BikeMetrics): ByteArray {
        val speedRaw = (metrics.speedMph.coerceAtLeast(0.0) * MPH_TO_KMH_HUNDREDTHS)
            .roundToInt()
            .coerceIn(0, 0xFFFF)
        val cadenceRaw = (metrics.cadenceRpm.coerceAtLeast(0) * 2).coerceIn(0, 0xFFFF)
        val resistanceRaw = metrics.resistancePercent.coerceIn(0, 100)
        val powerRaw = metrics.powerWatts.coerceIn(0, Short.MAX_VALUE.toInt())

        return ByteArray(10).apply {
            putInt16LE(0, INDOOR_BIKE_FLAGS)
            putInt16LE(2, speedRaw)
            putInt16LE(4, cadenceRaw)
            putInt16LE(6, resistanceRaw)
            putInt16LE(8, powerRaw)
        }
    }

    private fun ByteArray.putInt16LE(offset: Int, value: Int) {
        this[offset] = (value and 0xFF).toByte()
        this[offset + 1] = ((value ushr 8) and 0xFF).toByte()
    }

    private fun ByteArray.putUInt32LE(offset: Int, value: Int) {
        this[offset] = (value and 0xFF).toByte()
        this[offset + 1] = ((value ushr 8) and 0xFF).toByte()
        this[offset + 2] = ((value ushr 16) and 0xFF).toByte()
        this[offset + 3] = ((value ushr 24) and 0xFF).toByte()
    }
}
