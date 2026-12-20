package dev.digitalducktape.openride.core.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import dev.digitalducktape.openride.core.sensor.BikeMetrics
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android BLE peripheral broadcasting standard read-only FTMS (`0x1826`) Indoor Bike Data
 * (`0x2AD2`). Waits for [BluetoothGattServerCallback.onServiceAdded] before starting BLE
 * advertising to avoid Android 11 GATT registration races, and tracks CCCD subscriptions per
 * connected client address.
 */
@SuppressLint("MissingPermission")
class AndroidFtmsBroadcaster(
    private val context: Context,
) : FtmsBroadcaster {

    private val _state = MutableStateFlow<FtmsBroadcastState>(FtmsBroadcastState.Off)
    override val state: StateFlow<FtmsBroadcastState> = _state.asStateFlow()

    private val lock = Any()
    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var indoorBikeCharacteristic: BluetoothGattCharacteristic? = null
    private var advertising = false
    private var started = false

    private val subscribedClients = ConcurrentHashMap<String, BluetoothDevice>()

    private val featureBytes = FtmsProtocol.encodeFeature()
    private val resistanceRangeBytes = FtmsProtocol.encodeResistanceRange()

    override fun start() {
        synchronized(lock) {
            if (started) return
            if (!hasBroadcastPermissions(context)) {
                _state.value = FtmsBroadcastState.Unavailable("Bluetooth permission needed")
                return
            }

            val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = manager?.adapter
            if (adapter == null || !adapter.isEnabled) {
                _state.value = FtmsBroadcastState.Unavailable("Bluetooth is off")
                return
            }
            if (!adapter.isMultipleAdvertisementSupported) {
                _state.value = FtmsBroadcastState.Unavailable("Bluetooth advertising not supported")
                return
            }
            val leAdvertiser = adapter.bluetoothLeAdvertiser
            if (leAdvertiser == null) {
                _state.value = FtmsBroadcastState.Unavailable("Bluetooth advertiser unavailable")
                return
            }

            val server = runCatching { manager.openGattServer(context, gattCallback) }.getOrNull()
            if (server == null) {
                _state.value = FtmsBroadcastState.Unavailable("Couldn't start Bluetooth server")
                return
            }

            started = true
            gattServer = server
            advertiser = leAdvertiser
            subscribedClients.clear()
            _state.value = FtmsBroadcastState.Starting

            val service = buildFtmsService()
            val added = runCatching { server.addService(service) }.getOrDefault(false)
            if (!added) {
                Log.w(TAG, "BluetoothGattServer.addService(FTMS) returned false")
                teardownLocked()
                _state.value = FtmsBroadcastState.Unavailable("Couldn't register FTMS service")
            }
        }
    }

    override fun stop() {
        synchronized(lock) {
            if (!started && gattServer == null) {
                _state.value = FtmsBroadcastState.Off
                return
            }
            teardownLocked()
            _state.value = FtmsBroadcastState.Off
        }
    }

    @Suppress("DEPRECATION")
    override fun publish(metrics: BikeMetrics) {
        val server: BluetoothGattServer
        val characteristic: BluetoothGattCharacteristic
        synchronized(lock) {
            if (!started) return
            server = gattServer ?: return
            characteristic = indoorBikeCharacteristic ?: return
        }
        val clients = subscribedClients.values.toList()
        if (clients.isEmpty()) return

        val payload = FtmsProtocol.encodeIndoorBikeData(metrics)
        for (device in clients) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    server.notifyCharacteristicChanged(device, characteristic, false, payload)
                } else {
                    characteristic.value = payload
                    server.notifyCharacteristicChanged(device, characteristic, false)
                }
            }.onFailure { err ->
                Log.w(TAG, "FTMS notify failed for ${device.address}: ${err.message}")
            }
        }
    }

    private fun buildFtmsService(): BluetoothGattService {
        val service = BluetoothGattService(
            FtmsProtocol.SERVICE_UUID,
            BluetoothGattService.SERVICE_TYPE_PRIMARY,
        )

        val feature = BluetoothGattCharacteristic(
            FtmsProtocol.FEATURE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        val resistanceRange = BluetoothGattCharacteristic(
            FtmsProtocol.RESISTANCE_RANGE_UUID,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        val indoorBike = BluetoothGattCharacteristic(
            FtmsProtocol.INDOOR_BIKE_DATA_UUID,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        ).apply {
            addDescriptor(
                BluetoothGattDescriptor(
                    FtmsProtocol.CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
                ),
            )
        }

        indoorBikeCharacteristic = indoorBike
        service.addCharacteristic(feature)
        service.addCharacteristic(resistanceRange)
        service.addCharacteristic(indoorBike)
        return service
    }

    private fun startAdvertisingLocked() {
        val leAdvertiser = advertiser ?: return
        if (!started || advertising) return

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .build()

        // Primary packet carries the 16-bit FTMS UUID (0x1826); scan response carries the
        // tablet's Bluetooth device name so legacy 31-byte packets never overflow.
        val advData = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(FtmsProtocol.SERVICE_UUID))
            .build()
        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()

        runCatching {
            leAdvertiser.startAdvertising(settings, advData, scanResponse, advertiseCallback)
            advertising = true
        }.onFailure { err ->
            Log.w(TAG, "FTMS startAdvertising failed: ${err.message}")
            teardownLocked()
            _state.value = FtmsBroadcastState.Unavailable("Couldn't advertise over Bluetooth")
        }
    }

    private fun teardownLocked() {
        started = false
        subscribedClients.clear()
        if (advertising) {
            advertising = false
            runCatching { advertiser?.stopAdvertising(advertiseCallback) }
        }
        val server = gattServer
        gattServer = null
        advertiser = null
        indoorBikeCharacteristic = null
        // Close directly without calling clearServices() first (avoids Android 11 BtGatt race).
        runCatching { server?.close() }
    }

    private fun publishClientCountLocked() {
        if (!started) return
        _state.value = FtmsBroadcastState.Broadcasting(subscribedClients.size)
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            synchronized(lock) { publishClientCountLocked() }
        }

        override fun onStartFailure(errorCode: Int) {
            Log.w(TAG, "FTMS advertising failed with errorCode=$errorCode")
            synchronized(lock) {
                advertising = false
                if (started) {
                    teardownLocked()
                    _state.value = FtmsBroadcastState.Unavailable("Bluetooth advertise error ($errorCode)")
                }
            }
        }
    }

    private val gattCallback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            synchronized(lock) {
                if (!started) return
                if (status == BluetoothGatt.GATT_SUCCESS && service?.uuid == FtmsProtocol.SERVICE_UUID) {
                    startAdvertisingLocked()
                } else {
                    teardownLocked()
                    _state.value = FtmsBroadcastState.Unavailable("FTMS service failed ($status)")
                }
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                subscribedClients.remove(device.address)
                synchronized(lock) { publishClientCountLocked() }
            }
        }

        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val payload = when (characteristic.uuid) {
                FtmsProtocol.FEATURE_UUID -> featureBytes
                FtmsProtocol.RESISTANCE_RANGE_UUID -> resistanceRangeBytes
                else -> null
            }
            val server = synchronized(lock) { gattServer } ?: return
            if (payload == null) {
                runCatching { server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null) }
            } else {
                val slice = if (offset >= payload.size) ByteArray(0) else payload.copyOfRange(offset, payload.size)
                runCatching { server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice) }
            }
        }

        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor,
        ) {
            val server = synchronized(lock) { gattServer } ?: return
            if (descriptor.uuid != FtmsProtocol.CCCD_UUID) {
                runCatching { server.sendResponse(device, requestId, BluetoothGatt.GATT_READ_NOT_PERMITTED, offset, null) }
                return
            }
            val value = if (subscribedClients.containsKey(device.address)) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
            }
            runCatching { server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value) }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?,
        ) {
            val server = synchronized(lock) { gattServer } ?: return
            if (descriptor.uuid != FtmsProtocol.CCCD_UUID ||
                descriptor.characteristic?.uuid != FtmsProtocol.INDOOR_BIKE_DATA_UUID
            ) {
                if (responseNeeded) {
                    runCatching { server.sendResponse(device, requestId, BluetoothGatt.GATT_WRITE_NOT_PERMITTED, offset, null) }
                }
                return
            }
            val enabling = value != null &&
                value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            if (enabling) {
                subscribedClients[device.address] = device
            } else {
                subscribedClients.remove(device.address)
            }
            synchronized(lock) { publishClientCountLocked() }
            if (responseNeeded) {
                runCatching { server.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null) }
            }
        }
    }

    companion object {
        private const val TAG = "OpenRideFtms"

        /** Runtime permissions required to advertise FTMS on Android 12+; empty on API 29-30. */
        fun requiredBroadcastPermissions(sdkInt: Int = Build.VERSION.SDK_INT): Array<String> =
            if (sdkInt >= Build.VERSION_CODES.S) {
                arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                emptyArray()
            }

        fun hasBroadcastPermissions(context: Context): Boolean =
            requiredBroadcastPermissions().all { permission ->
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            }
    }
}
