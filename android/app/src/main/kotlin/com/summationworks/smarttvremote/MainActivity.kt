package com.summationworks.smarttvremote

import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class MainActivity : FlutterActivity() {
    private val CHANNEL = "com.summationworks.smarttvremote/wake_on_lan"
    private var handGesturePlugin: HandGesturePlugin? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        handGesturePlugin = HandGesturePlugin(
            context = this,
            lifecycleOwner = this,
            messenger = flutterEngine.dartExecutor.binaryMessenger
        )

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL).setMethodCallHandler { call, result ->
            if (call.method == "sendMagicPacket") {
                val macAddress = call.argument<String>("macAddress")
                val broadcastIp = call.argument<String>("broadcastIp") ?: "255.255.255.255"
                val port = call.argument<Int>("port") ?: 9

                if (macAddress == null) {
                    result.error("INVALID_ARGUMENT", "MAC address is required", null)
                    return@setMethodCallHandler
                }

                Thread {
                    try {
                        sendWakeOnLanPacket(macAddress, broadcastIp, port)
                        runOnUiThread {
                            result.success(true)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            result.error("WOL_ERROR", e.message, null)
                        }
                    }
                }.start()
            } else {
                result.notImplemented()
            }
        }
    }

    override fun onDestroy() {
        handGesturePlugin?.dispose()
        super.onDestroy()
    }

    private fun sendWakeOnLanPacket(macStr: String, ipStr: String, port: Int) {
        val macBytes = getMacBytes(macStr)
        val bytes = ByteArray(6 + 16 * macBytes.size)
        for (i in 0..5) {
            bytes[i] = 0xff.toByte()
        }
        var i = 6
        while (i < bytes.size) {
            System.arraycopy(macBytes, 0, bytes, i, macBytes.size)
            i += macBytes.size
        }

        val address = InetAddress.getByName(ipStr)
        val packet = DatagramPacket(bytes, bytes.size, address, port)
        val socket = DatagramSocket()
        socket.broadcast = true
        socket.send(packet)
        socket.close()
    }

    private fun getMacBytes(macStr: String): ByteArray {
        val bytes = ByteArray(6)
        val hex = macStr.split(":", "-")
        if (hex.size != 6) {
            throw IllegalArgumentException("Invalid MAC address.")
        }
        try {
            for (i in 0..5) {
                bytes[i] = Integer.parseInt(hex[i], 16).toByte()
            }
        } catch (e: NumberFormatException) {
            throw IllegalArgumentException("Invalid hex digit in MAC address.")
        }
        return bytes
    }
}
