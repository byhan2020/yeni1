
package com.g501.inputcapture

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.graphics.Typeface
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.view.Gravity
import android.widget.*
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.Executor
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var output: TextView
    private lateinit var scroll: ScrollView

    @Volatile private var process: Process? = null
    @Volatile private var running = false

    @Volatile private var connectedDevice: BluetoothDevice? = null
    @Volatile private var mouseButtons = 0

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var hidDevice: BluetoothHidDevice? = null
    private var hidReady = false

    private val hidExecutor: Executor
        get() = Executor { command -> runOnUiThread(command) }

    private fun append(s: String) {
        runOnUiThread {
            output.append(s + "\n")
            scroll.post {
                scroll.fullScroll(ScrollView.FOCUS_DOWN)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
        }

        val title = TextView(this).apply {
            text = "G501 Bluetooth HID Test 0.2"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }

        val info = TextView(this).apply {
            text = "Android 11 • Magisk root • Bluetooth HID test\nÖnce Bluetooth profilini kaydedin."
            textSize = 14f
            setPadding(0, 10, 0, 12)
        }

        val bluetoothButton = Button(this).apply {
            text = "Bluetooth HID profilini başlat"
            setOnClickListener { startBluetoothHid() }
        }

        val connectButton = Button(this).apply {
            text = "Windows bilgisayara bağlan"
            setOnClickListener { chooseComputer() }
        }

        val listButton = Button(this).apply {
            text = "Root kontrolü ve mouse cihazlarını tara"
            setOnClickListener { runCommand("--list") }
        }

        val captureButton = Button(this).apply {
            text = "Mouse olaylarını yakala"
            setOnClickListener {
                if (running) append("Yakalama zaten çalışıyor.")
                else runCommand("--capture-auto")
            }
        }

        val stopButton = Button(this).apply {
            text = "Yakalamayı durdur / mouse'u bırak"
            setOnClickListener { stopCapture() }
        }

        scroll = ScrollView(this)

        output = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            text = "Hazır. USB mouse'u OTG ile bağlayın.\n"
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
        layout.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(layout)
    }

    private fun startBluetoothHid() {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            bluetoothAdapter = adapter

            if (adapter == null) {
                append("HATA: Telefonda Bluetooth adaptörü bulunamadı.")
                return
            }

            if (!adapter.isEnabled) {
                append("ÖNCE BLUETOOTH'U TELEFON AYARLARINDAN AÇIN.")
                return
            }

            append("Bluetooth HID Device profili isteniyor...")

            val result = adapter.getProfileProxy(
                this,
                profileListener,
                BluetoothProfile.HID_DEVICE
            )

            if (!result) {
                append("HATA: HID profili isteği başarısız.")
            }

        } catch (e: Exception) {
            append("Bluetooth başlatma hatası: ${e.message}")
        }
    }

    private val profileListener =
        object : BluetoothProfile.ServiceListener {

            override fun onServiceConnected(
                profile: Int,
                proxy: BluetoothProfile
            ) {
                if (profile != BluetoothProfile.HID_DEVICE) return

                hidDevice = proxy as BluetoothHidDevice

                append("Bluetooth HID profili alındı.")

                registerHid()
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDevice = null
                    hidReady = false
                    connectedDevice = null
                    append("Bluetooth HID profili bağlantısı kesildi.")
                }
            }
        }

    private fun mouseDescriptor(): ByteArray {
        return byteArrayOf(
            0x05, 0x01,
            0x09, 0x02,
            0xA1.toByte(), 0x01,
            0x09, 0x01,
            0xA1.toByte(), 0x00,
            0x05, 0x09,
            0x19, 0x01,
            0x29, 0x03,
            0x15, 0x00,
            0x25, 0x01,
            0x95.toByte(), 0x03,
            0x75, 0x01,
            0x81.toByte(), 0x02,
            0x95.toByte(), 0x01,
            0x75, 0x05,
            0x81.toByte(), 0x01,
            0x05, 0x01,
            0x09, 0x30,
            0x09, 0x31,
            0x09, 0x38,
            0x15, 0x81.toByte(),
            0x25, 0x7F,
            0x75, 0x08,
            0x95.toByte(), 0x03,
            0x81.toByte(), 0x06,
            0xC0.toByte(),
            0xC0.toByte()
        )
    }

    @SuppressLint("MissingPermission")
    private fun registerHid() {
        try {
            val hid = hidDevice ?: run {
                append("HATA: HID servisi bulunamadı.")
                return
            }

            val settings = BluetoothHidDeviceAppSdpSettings(
                "USBtoBLHid",
                "G501 Bluetooth Mouse",
                "G501",
                0x02,
                mouseDescriptor()
            )

            append("HID mouse profili kaydediliyor...")

            val accepted = hid.registerApp(
                settings,
                null,
                null,
                hidExecutor,
                hidCallback
            )

            append("Kayıt isteği sonucu: $accepted")

            if (!accepted) {
                append("HATA: HID kayıt isteği kabul edilmedi.")
            }

        } catch (e: Exception) {
            append("HID kayıt hatası: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private val hidCallback =
        object : BluetoothHidDevice.Callback() {

            override fun onAppStatusChanged(
                pluggedDevice: BluetoothDevice?,
                registered: Boolean
            ) {
                hidReady = registered

                if (registered) {
                    append("BAŞARILI: Bluetooth HID mouse profili kaydedildi.")
                    append("Windows bilgisayarla bağlantı kurabilirsiniz.")
                } else {
                    connectedDevice = null
                    append("HATA: Bluetooth HID profili kaydı kaldırıldı.")
                }
            }

            override fun onConnectionStateChanged(
                device: BluetoothDevice,
                state: Int
            ) {
                when (state) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        connectedDevice = device
                        append("BAĞLANDI: ${device.name}")
                    }

                    BluetoothProfile.STATE_CONNECTING ->
                        append("Bilgisayara bağlanılıyor...")

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        connectedDevice = null
                        mouseButtons = 0
                        append("Bluetooth bağlantısı kesildi.")
                    }

                    BluetoothProfile.STATE_DISCONNECTING ->
                        append("Bağlantı kesiliyor...")
                }
            }
        }

    @SuppressLint("MissingPermission")
    private fun chooseComputer() {
        val hid = hidDevice

        if (hid == null || !hidReady) {
            append("ÖNCE Bluetooth HID profilini başlatın.")
            return
        }

        try {
            val devices = bluetoothAdapter?.bondedDevices
                ?.toList()
                ?: emptyList()

            if (devices.isEmpty()) {
                append("Eşleştirilmiş Bluetooth cihazı bulunamadı.")
                return
            }

            val names = devices.map {
                "${it.name ?: "İsimsiz cihaz"} (${it.address})"
            }.toTypedArray()

            AlertDialogHelper.show(
                this,
                names
            ) { index ->
                val selected = devices[index]
                append("Bağlantı isteği: ${selected.name}")
                val result = hid.connect(selected)
                append("Bağlantı isteği sonucu: $result")
            }

        } catch (e: Exception) {
            append("Cihaz seçme hatası: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendMouseReport(
        x: Int = 0,
        y: Int = 0,
        wheel: Int = 0
    ) {
        val device = connectedDevice ?: return
        val hid = hidDevice ?: return

        if (!hidReady) return

        val report = byteArrayOf(
            mouseButtons.toByte(),
            x.toByte(),
            y.toByte(),
            wheel.toByte()
        )

        val sent = hid.sendReport(device, 0, report)

        if (!sent) {
            append("UYARI: Bluetooth mouse raporu gönderilemedi.")
        }
    }

    private fun sendMovement(axis: String, value: Int) {
        var remaining = value

        while (remaining != 0) {
            val step = remaining.coerceIn(-127, 127)

            when (axis) {
                "X" -> sendMouseReport(x = step)
                "Y" -> sendMouseReport(y = step)
            }

            remaining -= step
        }
    }

    private fun parseMouseEvent(line: String) {
        val match = Regex(
            """EVENT type=(KEY|REL) code=(\d+) value=(-?\d+)"""
        ).find(line) ?: return

        val type = match.groupValues[1]
        val code = match.groupValues[2].toInt()
        val value = match.groupValues[3].toInt()

        if (type == "KEY") {
            val mask = when (code) {
                272 -> 1
                273 -> 2
                274 -> 4
                else -> return
            }

            mouseButtons = if (value != 0) {
                mouseButtons or mask
            } else {
                mouseButtons and mask.inv()
            }

            sendMouseReport()
            return
        }

        if (type == "REL") {
            when (code) {
                0 -> sendMovement("X", value)
                1 -> sendMovement("Y", value)
                8 -> sendMouseReport(
                    wheel = value.coerceIn(-127, 127)
                )
            }
        }
    }

    private fun helperAssetName(): String? {
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull()
            ?: return null

        return when {
            abi == "arm64-v8a" ->
                "input_capture-arm64-v8a"

            abi == "armeabi-v7a" ->
                "input_capture-armeabi-v7a"

            else -> null
        }
    }

    private fun runCommand(mode: String) {
        if (running) return

        thread {
            try {
                val assetName = helperAssetName()

                if (assetName == null) {
                    append("Desteklenmeyen işlemci mimarisi.")
                    return@thread
                }

                val helper = File(codeCacheDir, "input_capture")

                try {
                    assets.open(assetName).use { input ->
                        helper.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                } catch (e: Exception) {
                    append("YARDIMCI DOSYA APK İÇİNDE BULUNAMADI: $assetName")
                    append("Ayrıntı: ${e.message}")
                    return@thread
                }

                val rootHelper = "/data/local/tmp/g501_input_capture"

                val command =
                    "cp '${helper.absolutePath}' '$rootHelper' && " +
                    "chmod 700 '$rootHelper' && " +
                    "exec '$rootHelper' $mode"

                append("Magisk root izni isteniyor...")

                val p = Runtime.getRuntime().exec(
                    arrayOf("su", "-c", command)
                )

                process = p
                running = mode != "--list"

                thread {
                    BufferedReader(
                        InputStreamReader(p.inputStream)
                    ).useLines { lines ->
                        lines.forEach {
                            parseMouseEvent(it)
                            append(it)
                        }
                    }
                }

                thread {
                    BufferedReader(
                        InputStreamReader(p.errorStream)
                    ).useLines { lines ->
                        lines.forEach {
                            append("HATA: $it")
                        }
                    }
                }

                val code = p.waitFor()

                running = false
                process = null

                append("İşlem sona erdi. Çıkış kodu: $code")

            } catch (e: Exception) {
                running = false
                process = null
                append("Başlatma hatası: ${e.message}")
            }
        }
    }

    private fun stopCapture() {
        try {
            process?.destroy()
            process?.destroyForcibly()
            process = null
            running = false

            append("Durdurma istendi. EVIOCGRAB serbest bırakılacak.")

        } catch (e: Exception) {
            append("Durdurma hatası: ${e.message}")
        }
    }

    override fun onDestroy() {
        stopCapture()

        try {
            bluetoothAdapter?.closeProfileProxy(
                BluetoothProfile.HID_DEVICE,
                hidDevice
            )
        } catch (_: Exception) {
        }

        super.onDestroy()
    }
}

private object AlertDialogHelper {

    fun show(
        activity: Activity,
        items: Array<String>,
        onSelect: (Int) -> Unit
    ) {
        android.app.AlertDialog.Builder(activity)
            .setTitle("Windows bilgisayarını seç")
            .setItems(items) { _, which ->
                onSelect(which)
            }
            .setNegativeButton("İptal", null)
            .show()
    }
}
