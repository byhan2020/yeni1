
package com.g501.inputcapture

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.Context
import android.content.Intent
import android.os.*
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.Executor
import kotlin.concurrent.thread

class MouseBridgeService : Service() {

    companion object {
        const val ACTION_HID = "G501_HID"
        const val ACTION_CONNECT = "G501_CONNECT"
        const val ACTION_LIST = "G501_LIST"
        const val ACTION_CAPTURE = "G501_CAPTURE"
        const val ACTION_STOP = "G501_STOP"
        const val ACTION_SHUTDOWN = "G501_SHUTDOWN"

        const val EXTRA_ADDRESS = "address"

        private const val CHANNEL_ID = "g501_bridge"
        private const val NOTIFICATION_ID = 501
    }

    @Volatile private var process: Process? = null
    @Volatile private var running = false

    @Volatile private var connectedDevice: BluetoothDevice? = null
    @Volatile private var mouseButtons = 0

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var hidDevice: BluetoothHidDevice? = null
    private var hidReady = false

    private var wakeLock: PowerManager.WakeLock? = null

    private val hidExecutor: Executor =
        Executor { command ->
            Handler(Looper.getMainLooper()).post(command)
        }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        startForeground(
            NOTIFICATION_ID,
            createNotification()
        )

        when (intent?.action) {

            ACTION_HID -> startBluetoothHid()

            ACTION_CONNECT -> {
                val address = intent.getStringExtra(EXTRA_ADDRESS)
                if (address != null) connectComputer(address)
            }

            ACTION_LIST -> runCommand("--list")

            ACTION_CAPTURE -> {
                if (!running) runCommand("--capture-auto")
                else log("Yakalama zaten çalışıyor.")
            }

            ACTION_STOP -> stopCapture()

            ACTION_SHUTDOWN -> {
                stopCapture()
                stopBluetooth()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "G501 Mouse Bridge",
                NotificationManager.IMPORTANCE_LOW
            )

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("G501 Mouse Bridge")
            .setContentText("Bluetooth mouse köprüsü çalışıyor")
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun log(message: String) {
        val intent = Intent("G501_LOG")
        intent.setPackage(packageName)
        intent.putExtra("message", message)
        sendBroadcast(intent)
    }

    @SuppressLint("MissingPermission")
    private fun startBluetoothHid() {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            bluetoothAdapter = adapter

            if (adapter == null || !adapter.isEnabled) {
                log("HATA: Bluetooth bulunamadı veya kapalı.")
                return
            }

            log("Bluetooth HID profili isteniyor...")

            val result = adapter.getProfileProxy(
                this,
                profileListener,
                BluetoothProfile.HID_DEVICE
            )

            if (!result) {
                log("HATA: HID profili isteği başarısız.")
            }

        } catch (e: Exception) {
            log("Bluetooth hatası: ${e.message}")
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

                log("Bluetooth HID profili alındı.")
                registerHid()
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDevice = null
                    hidReady = false
                    connectedDevice = null
                    log("Bluetooth HID profili kesildi.")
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
            val hid = hidDevice ?: return

            val settings = BluetoothHidDeviceAppSdpSettings(
                "USBtoBLHid",
                "G501 Bluetooth Mouse",
                "G501",
                0x02,
                mouseDescriptor()
            )

            val accepted = hid.registerApp(
                settings,
                null,
                null,
                hidExecutor,
                hidCallback
            )

            log("HID kayıt isteği: $accepted")

        } catch (e: Exception) {
            log("HID kayıt hatası: ${e.message}")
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
                    log("HID profili başarıyla kaydedildi.")
                } else {
                    connectedDevice = null
                    log("HID profili kaydı kaldırıldı.")
                }
            }

            override fun onConnectionStateChanged(
                device: BluetoothDevice,
                state: Int
            ) {
                when (state) {

                    BluetoothProfile.STATE_CONNECTED -> {
                        connectedDevice = device
                        log("BAĞLANDI: ${device.name}")
                    }

                    BluetoothProfile.STATE_CONNECTING ->
                        log("Bilgisayara bağlanılıyor...")

                    BluetoothProfile.STATE_DISCONNECTED -> {
                        connectedDevice = null
                        mouseButtons = 0
                        log("Bluetooth bağlantısı kesildi.")
                    }

                    BluetoothProfile.STATE_DISCONNECTING ->
                        log("Bağlantı kesiliyor...")
                }
            }
        }

    @SuppressLint("MissingPermission")
    private fun connectComputer(address: String) {
        try {
            val hid = hidDevice

            if (hid == null || !hidReady) {
                log("ÖNCE Bluetooth HID profilini başlatın.")
                return
            }

            val device = bluetoothAdapter?.getRemoteDevice(address)

            if (device == null) {
                log("Bluetooth cihazı bulunamadı.")
                return
            }

            log("Bağlantı isteği: ${device.name}")
            log("Sonuç: ${hid.connect(device)}")

        } catch (e: Exception) {
            log("Bağlantı hatası: ${e.message}")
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

        hid.sendReport(device, 0, report)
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

    private val eventRegex =
        Regex("""EVENT type=(KEY|REL) code=(\d+) value=(-?\d+)""")

    private fun parseMouseEvent(line: String) {
        val match = eventRegex.find(line) ?: return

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

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return

            val powerManager =
                getSystemService(Context.POWER_SERVICE) as PowerManager

            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "G501:MouseBridge"
            )

            wakeLock?.acquire()

            log("İşlemci uyanık tutma kilidi etkin.")

        } catch (e: Exception) {
            log("WakeLock hatası: ${e.message}")
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            wakeLock = null
        } catch (_: Exception) {
        }
    }

    private fun helperAssetName(): String? {
        val abi = Build.SUPPORTED_ABIS.firstOrNull()
            ?: return null

        return when (abi) {
            "arm64-v8a" -> "input_capture-arm64-v8a"
            "armeabi-v7a" -> "input_capture-armeabi-v7a"
            else -> null
        }
    }

    private fun runCommand(mode: String) {
        if (running) return

        thread {
            try {
                val assetName = helperAssetName()

                if (assetName == null) {
                    log("Desteklenmeyen işlemci mimarisi.")
                    return@thread
                }

                if (mode == "--capture-auto") {
                    acquireWakeLock()
                }

                val helper = File(
                    codeCacheDir,
                    "input_capture"
                )

                assets.open(assetName).use { input ->
                    helper.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }

                val rootHelper =
                    "/data/local/tmp/g501_input_capture"

                val command =
                    "cp '${helper.absolutePath}' '$rootHelper' && " +
                    "chmod 700 '$rootHelper' && " +
                    "exec '$rootHelper' $mode"

                log("Magisk root izni isteniyor...")

                val p = Runtime.getRuntime().exec(
                    arrayOf("su", "-c", command)
                )

                process = p
                running = mode != "--list"

                thread {
                    try {
                        BufferedReader(
                            InputStreamReader(p.inputStream)
                        ).useLines { lines ->
                            lines.forEach { line ->
                                parseMouseEvent(line)

                                // Her fare hareketini arayüze yazmıyoruz.
                                if (
                                    line.startsWith("CAPTURE") ||
                                    line.startsWith("ERROR")
                                ) {
                                    log(line)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        log("Okuma hatası: ${e.message}")
                    }
                }

                thread {
                    try {
                        BufferedReader(
                            InputStreamReader(p.errorStream)
                        ).useLines { lines ->
                            lines.forEach {
                                log("ROOT HATASI: $it")
                            }
                        }
                    } catch (_: Exception) {
                    }
                }

                val code = p.waitFor()

                running = false
                process = null

                releaseWakeLock()

                log("İşlem sona erdi. Çıkış kodu: $code")

            } catch (e: Exception) {
                running = false
                process = null
                releaseWakeLock()

                log("Başlatma hatası: ${e.message}")
            }
        }
    }

    private fun stopCapture() {
        try {
            process?.destroy()
            process?.destroyForcibly()

            process = null
            running = false

            releaseWakeLock()

            log("Mouse yakalama durduruldu.")

        } catch (e: Exception) {
            log("Durdurma hatası: ${e.message}")
        }
    }

    private fun stopBluetooth() {
        try {
            hidDevice?.unregisterApp()

            bluetoothAdapter?.closeProfileProxy(
                BluetoothProfile.HID_DEVICE,
                hidDevice
            )

        } catch (_: Exception) {
        }

        hidDevice = null
        hidReady = false
        connectedDevice = null
    }

    override fun onDestroy() {
        stopCapture()
        stopBluetooth()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
