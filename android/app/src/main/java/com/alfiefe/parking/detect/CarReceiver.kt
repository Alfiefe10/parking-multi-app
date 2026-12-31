package com.alfiefe.parking.detect

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbAccessory
import android.hardware.usb.UsbManager
import androidx.core.content.IntentCompat
import com.alfiefe.parking.App
import com.alfiefe.parking.app
import com.alfiefe.parking.model.LinkKind
import kotlinx.coroutines.launch

/** El coche se conecta o se separa del móvil. */
class CarReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val now = System.currentTimeMillis()
        val app = context.app
        val pending = goAsync()
        app.scope.launch {
            try {
                app.ready()
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> intent.device()?.let { app.carConnected(it, now) }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> intent.device()?.let {
                        app.carDisconnected(LinkKind.BLUETOOTH, it.address, now)
                    }

                    UsbManager.ACTION_USB_ACCESSORY_DETACHED -> {
                        val accessory = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_ACCESSORY, UsbAccessory::class.java)
                        app.log.add("USB desenchufado: ${accessory?.manufacturer} ${accessory?.model}")
                        if (accessory?.model == ANDROID_AUTO) app.carDisconnected(LinkKind.CABLE, CABLE_KEY, now)
                    }
                }
            } catch (error: Exception) {
                app.log.add("Fallo al atender ${intent.action}: $error")
            } finally {
                pending.finish()
            }
        }
    }

    /** Un equipo doble avisa también por Bluetooth LE: ese no cuenta. */
    private fun Intent.device(): BluetoothDevice? {
        val transport = getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO)
        if (transport == BluetoothDevice.TRANSPORT_LE) return null
        return IntentCompat.getParcelableExtra(this, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
    }

    private suspend fun App.carConnected(device: BluetoothDevice, now: Long) {
        val result = parkings.connected(LinkKind.BLUETOOTH, device.address, now)
        if (result == null) {
            log.add("Conectado un Bluetooth que no es de ningún coche")
            return
        }
        log.add("${result.car.name} conectado" + if (result.cancelled != null) ": era un corte, anulo lo guardado" else "")
        result.cancelled?.let { notices.cancel(it.id) }
    }

    private suspend fun App.carDisconnected(kind: LinkKind, key: String, now: Long) {
        val parking = parkings.disconnected(kind, key, now, locator.lastKnown())
        if (parking == null) {
            val car = parkings.carFor(kind, key)
            log.add(if (car == null) "Desconectado por $kind algo que no es de ningún coche" else "${car.name}: aviso repetido de $kind, no guardo otro")
            return
        }
        log.add("Desconectado por $kind; provisional ${parking.place ?: "sin posición"}")
        CaptureService.start(this, parking)
    }

    private companion object {
        const val ANDROID_AUTO = "Android Auto"
        const val CABLE_KEY = "usb"
    }
}
