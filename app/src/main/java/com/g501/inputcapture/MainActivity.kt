package com.g501.inputcapture

import android.app.Activity
import android.os.Bundle
import android.graphics.Typeface
import android.view.Gravity
import android.widget.*
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var output: TextView
    private lateinit var scroll: ScrollView
    @Volatile private var process: Process? = null
    @Volatile private var running = false

    private fun append(s: String) {
        runOnUiThread {
            output.append(s + "\n")
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
        }
        val title = TextView(this).apply {
            text = "G501 Input Capture Test 0.2"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        }
        val info = TextView(this).apply {
            text = "Android 11 • Magisk root • USB mouse input test\nMouse'u OTG ile bağlayın. Önce root ve cihaz taramasını çalıştırın."
            textSize = 14f
            setPadding(0, 10, 0, 12)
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
        layout.addView(listButton)
        layout.addView(captureButton)
        layout.addView(stopButton)
        layout.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(layout)
    }

    private fun helperAssetName(): String? {
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: return null
        return when {
            abi == "arm64-v8a" -> "input_capture-arm64-v8a"
            abi == "armeabi-v7a" -> "input_capture-armeabi-v7a"
            else -> null
        }
    }

    private fun runCommand(mode: String) {
        if (running) return
        thread {
            try {
                val assetName = helperAssetName()
                if (assetName == null) {
                    append("Desteklenmeyen işlemci mimarisi: ${android.os.Build.SUPPORTED_ABIS.joinToString()}")
                    return@thread
                }
                val helper = File(codeCacheDir, "input_capture")
                try {
                    assets.open(assetName).use { input ->
                        helper.outputStream().use { output -> input.copyTo(output) }
                    }
                } catch (e: Exception) {
                    append("YARDIMCI DOSYA APK İÇİNDE BULUNAMADI: $assetName")
                    append("Bu, APK'nın native ARM dosyası eklenmeden derlendiğini gösterir.")
                    append("Ayrıntı: ${e.javaClass.simpleName}: ${e.message}")
                    return@thread
                }

                val rootHelper = "/data/local/tmp/g501_input_capture"
                val command = "cp '${helper.absolutePath}' '$rootHelper' && chmod 700 '$rootHelper' && exec '$rootHelper' $mode"
                append("Magisk root izni isteniyor…")
                val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
                process = p
                running = mode != "--list"

                thread {
                    BufferedReader(InputStreamReader(p.inputStream)).useLines { lines ->
                        lines.forEach { append(it) }
                    }
                }
                thread {
                    BufferedReader(InputStreamReader(p.errorStream)).useLines { lines ->
                        lines.forEach { append("HATA: $it") }
                    }
                }
                val code = p.waitFor()
                running = false
                process = null
                append("İşlem sona erdi. Çıkış kodu: $code")
            } catch (e: Exception) {
                running = false
                process = null
                append("Başlatma hatası: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    private fun stopCapture() {
        try {
            process?.destroy()
            process?.destroyForcibly()
            process = null
            running = false
            append("Durdurma istendi. Yardımcı süreç kapanınca EVIOCGRAB serbest kalır.")
        } catch (e: Exception) {
            append("Durdurma hatası: ${e.message}")
        }
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }
}
