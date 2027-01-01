
package com.g501.inputcapture

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.graphics.Typeface
import android.bluetooth.BluetoothAdapter
import android.content.*
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {

    private lateinit var output: TextView
    private lateinit var scroll: ScrollView

    private var receiverRegistered = false

    private val logReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val message = intent?.getStringExtra("message")
                ?: return

            append(message)
        }
    }

    private fun append(message: String) {
        runOnUiThread {
            output.append(message + "\n")
            scroll.post {
                scroll.fullScroll(ScrollView.FOCUS_DOWN)
            }
        }
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(
            this,
            MouseBridgeService::class.java
        ).apply {
            this.action = action
        }

        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
        }

        val title = TextView(this).apply {
            text = "G501 Bluetooth HID Test 0.3"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }

        val info = TextView(this).apply {
            text = "Android 11 • Magisk root • Foreground Service\nUSB mouse'u OTG ile bağlayın."
            textSize = 14f
            setPadding(0, 10, 0, 12)
        }

        val bluetoothButton = Button(this).apply {
            text = "Bluetooth HID profilini başlat"
            setOnClickListener {
                sendServiceAction(MouseBridgeService.ACTION_HID)
            }
        }

        val connectButton = Button(this).apply {
            text = "Windows bilgisayara bağlan"
            setOnClickListener {
                chooseComputer()
            }
        }

        val listButton = Button(this).apply {
            text = "Root kontrolü ve mouse cihazlarını tara"
            setOnClickListener {
                sendServiceAction(MouseBridgeService.ACTION_LIST)
            }
        }

        val captureButton = Button(this).apply {
            text = "Mouse olaylarını yakala"
            setOnClickListener {
                sendServiceAction(MouseBridgeService.ACTION_CAPTURE)
            }
        }

        val stopButton = Button(this).apply {
            text = "Yakalamayı durdur / mouse'u bırak"
            setOnClickListener {
                sendServiceAction(MouseBridgeService.ACTION_STOP)
            }
        }

        val shutdownButton = Button(this).apply {
            text = "Bluetooth köprüsünü tamamen kapat"
            setOnClickListener {
                sendServiceAction(MouseBridgeService.ACTION_SHUTDOWN)
            }
        }

        scroll = ScrollView(this)

        output = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            text = "Hazır.\n"
            setTextIsSelectable(true)
        }

        scroll.addView(output)

        layout.addView(title)
        layout.addView(info)
        layout.addView(bluetoothButton)
        layout.addView(connectButton)
        layout.addView(listButton)
        layout.addView(captureButton)
        layout.addView(stopButton)
        layout.addView(shutdownButton)

        layout.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(layout)
    }

    @SuppressLint("MissingPermission")
    private fun chooseComputer() {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()

            if (adapter == null || !adapter.isEnabled) {
                append("Bluetooth kapalı.")
                return
            }

            val devices = adapter.bondedDevices.toList()

            if (devices.isEmpty()) {
                append("Eşleştirilmiş cihaz bulunamadı.")
                return
            }

            val names = devices.map {
                "${it.name ?: "İsimsiz cihaz"} (${it.address})"
            }.toTypedArray()

            android.app.AlertDialog.Builder(this)
                .setTitle("Windows bilgisayarını seç")
                .setItems(names) { _, which ->

                    val selected = devices[which]

                    val intent = Intent(
                        this,
                        MouseBridgeService::class.java
                    ).apply {
                        action = MouseBridgeService.ACTION_CONNECT
                        putExtra(
                            MouseBridgeService.EXTRA_ADDRESS,
                            selected.address
                        )
                    }

                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        startForegroundService(intent)
                    } else {
                        startService(intent)
                    }
                }
                .setNegativeButton("İptal", null)
                .show()

        } catch (e: Exception) {
            append("Cihaz seçme hatası: ${e.message}")
        }
    }

    override fun onStart() {
        super.onStart()

        val filter = IntentFilter("G501_LOG")

        registerReceiver(logReceiver, filter)
        receiverRegistered = true
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(logReceiver)
            receiverRegistered = false
        }

        super.onStop()
    }
}
