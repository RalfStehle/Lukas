package de.project.lukas.model

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.le.ScanResult
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The ESP32 with the IR diode (ESPHome, package lego_pf.yaml). It is found by the Bluetooth scan
 * like a LEGO hub and turns each command into a LEGO Power Functions IR signal.
 *
 * A command is 3 bytes: channel (1-4), red and blue (-7 … +7 as signed bytes). The IR channels
 * themselves are [PowerFunctionsIrSender] cards; they all send through this bridge.
 */
@SuppressLint("MissingPermission")
class IrBridge(context: Context, private val device: BluetoothDevice) : Device() {

    override val address: String get() = device.address

    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private val sendLock = Mutex()

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothGatt.STATE_DISCONNECTED -> {
                    // Close the connection for good: otherwise Android reconnects silently in
                    // the background (e.g. after the ESP restarts), the ESP stays occupied and
                    // a new scan cannot find it. A new "Scan & Connect" creates a fresh one.
                    characteristic = null
                    gatt.close()
                    this@IrBridge.gatt = null
                    setConnected(false)
                }
                BluetoothGatt.STATE_CONNECTED -> {
                    setConnected(true)
                    // Same as the hubs: wait a little before service discovery.
                    Handler(Looper.getMainLooper())
                        .postDelayed({ this@IrBridge.gatt?.discoverServices() }, 500)
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            characteristic = gatt.getService(SERVICE_UUID)?.getCharacteristic(COMMAND_UUID)
            setMessage(if (characteristic == null) "Service not found" else "")
        }
    }

    init {
        setName(device.name ?: "IR")
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    /**
     * Sends one command; returns false if the ESP is not ready. Commands are sent one after the
     * other with a pause, because the ESP needs about 300 ms per IR transmission.
     */
    suspend fun send(channel: Int, red: Int, blue: Int): Boolean = sendLock.withLock {
        val gatt = gatt ?: return@withLock false
        val characteristic = characteristic ?: return@withLock false
        val data = byteArrayOf(channel.toByte(), red.toByte(), blue.toByte())

        val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeCharacteristic(
                characteristic,
                data,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            ) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                characteristic.value = data
                gatt.writeCharacteristic(characteristic)
            }
        }
        if (!ok) Log.e("IrBridge", "Write failed")
        delay(SEND_PAUSE_MS)
        ok
    }

    override fun disconnect() {
        gatt?.disconnect()
        gatt?.close()
    }

    override fun switchOff() = disconnect()

    companion object {
        private val SERVICE_UUID = UUID.fromString("4c45474f-4952-4c55-4b41-530000000000")
        private val COMMAND_UUID = UUID.fromString("4c45474f-4952-4c55-4b41-530000000001")

        /** Time the ESP needs for one IR transmission (both outputs, 3 times each). */
        private const val SEND_PAUSE_MS = 400L

        fun canConnect(scanResult: ScanResult): Boolean =
            scanResult.scanRecord?.serviceUuids?.contains(ParcelUuid(SERVICE_UUID)) == true
    }
}
