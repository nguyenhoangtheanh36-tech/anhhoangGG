package com.anhdepzai.luaenc

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class ServerSettings(
    val maintenance: Boolean = false,
    val title: String = "Thông báo hệ thống",
    val notice: String = "Sẵn sàng mã hóa Loader V5.1",
    val keepHeader: Boolean = true,
    val textWrapperComment: Boolean = true,
    val defaultOutputName: String = "Script_Protected [ E N C ].lua",
    val header: String = LuaEncEngine.DEFAULT_HEADER
)

class MainActivity : AppCompatActivity() {

    private lateinit var tvBannerNotice: TextView
    private lateinit var tvStatus: TextView
    private lateinit var etServerUrl: EditText
    private lateinit var etRawCode: EditText
    private lateinit var swKeepHeader: MaterialSwitch
    private lateinit var btnPickFile: Button
    private lateinit var btnEncryptText: Button

    private var currentSettings = ServerSettings()
    private val prefs by lazy { getSharedPreferences("anhhoang_gg_prefs", MODE_PRIVATE) }
    private val cacheFile by lazy { File(filesDir, "server_settings_cache.json") }

    private val pickLuaFile = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        if (currentSettings.maintenance) {
            showAlert("Đang bảo trì", currentSettings.notice)
            return@registerForActivityResult
        }
        val text = contentResolver.openInputStream(uri)?.use { it.bufferedReader(Charsets.UTF_8).readText() }
            ?: return@registerForActivityResult
        exportEncryptedLoader(text, currentSettings.defaultOutputName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvBannerNotice = findViewById(R.id.tvBannerNotice)
        tvStatus = findViewById(R.id.tvStatus)
        etServerUrl = findViewById(R.id.etServerUrl)
        etRawCode = findViewById(R.id.etRawCode)
        swKeepHeader = findViewById(R.id.swKeepHeader)
        btnPickFile = findViewById(R.id.btnPickFile)
        btnEncryptText = findViewById(R.id.btnEncryptText)

        val btnSyncServer: Button = findViewById(R.id.btnSyncServer)

        etServerUrl.setText(prefs.getString("server_url", ""))
        loadCachedSettings()
        startRgbStroke(findViewById(R.id.cardHeader))

        btnSyncServer.setOnClickListener {
            val url = etServerUrl.text.toString().trim()
            prefs.edit().putString("server_url", url).apply()
            if (url.isEmpty()) {
                showSnack("Chưa nhập URL Server Settings.")
                return@setOnClickListener
            }
            syncServerSettings(url, showPopup = true)
        }

        btnPickFile.setOnClickListener { pickLuaFile.launch("*/*") }

        btnEncryptText.setOnClickListener {
            if (currentSettings.maintenance) {
                showAlert("Đang bảo trì", currentSettings.notice)
                return@setOnClickListener
            }
            val src = etRawCode.text.toString()
            if (src.isBlank()) {
                showSnack("Vui lòng dán code Lua trước.")
                return@setOnClickListener
            }
            exportEncryptedLoader(src, currentSettings.defaultOutputName)
        }

        etServerUrl.text.toString().trim().takeIf { it.isNotEmpty() }?.let {
            syncServerSettings(it, showPopup = false)
        }
    }

    private fun startRgbStroke(view: android.view.View) {
        val bg = view.background as? GradientDrawable ?: return
        ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 6000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val hue = it.animatedValue as Float
                bg.setStroke(4, Color.HSVToColor(180, floatArrayOf(hue, 0.9f, 1f)))
            }
            start()
        }
    }

    private fun loadCachedSettings() {
        if (!cacheFile.exists()) return
        runCatching { applySettings(parseSettings(cacheFile.readText(Charsets.UTF_8)), showPopup = false) }
    }

    private fun syncServerSettings(urlStr: String, showPopup: Boolean) {
        tvStatus.text = "Đang tải cấu hình từ server..."
        Thread {
            val fetched = runCatching {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                cacheFile.writeText(raw, Charsets.UTF_8)
                parseSettings(raw)
            }.getOrNull()

            runOnUiThread {
                if (fetched != null) {
                    applySettings(fetched, showPopup)
                    showSnack("Đã đồng bộ Server Settings.")
                } else {
                    tvStatus.text = "Không kết nối được server, dùng cấu hình cục bộ."
                    showSnack("Sync thất bại.")
                }
            }
        }.start()
    }

    private fun parseSettings(raw: String): ServerSettings {
        val json = JSONObject(raw)
        return ServerSettings(
            maintenance = json.optBoolean("maintenance", false),
            title = json.optString("title", "Thông báo hệ thống"),
            notice = json.optString("notice", "Sẵn sàng mã hóa Loader V5.1"),
            keepHeader = json.optBoolean("keepHeader", true),
            textWrapperComment = json.optBoolean("textWrapperComment", true),
            defaultOutputName = json.optString("defaultOutputName", "Script_Protected [ E N C ].lua"),
            header = json.optString("header", LuaEncEngine.DEFAULT_HEADER)
        )
    }

    private fun applySettings(settings: ServerSettings, showPopup: Boolean) {
        currentSettings = settings
        swKeepHeader.isChecked = settings.keepHeader
        tvBannerNotice.text = if (settings.maintenance) "BẢO TRÌ: ${settings.notice}" else settings.notice
        val enabled = !settings.maintenance
        btnPickFile.isEnabled = enabled
        btnEncryptText.isEnabled = enabled
        if (showPopup || settings.maintenance) showAlert(settings.title, settings.notice)
    }

    private fun exportEncryptedLoader(sourceCode: String, fileName: String) {
        val safeName = fileName.ifBlank { "Script_Protected [ E N C ].lua" }
        val result = LuaEncEngine.encryptSourceToLoader(
            sourceCode = sourceCode,
            keepHeader = swKeepHeader.isChecked,
            textWrapperComment = currentSettings.textWrapperComment,
            customHeader = currentSettings.header
        )
        val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        val outFile = File(dir, safeName)
        outFile.writeText(result.outputText, Charsets.UTF_8)

        val info = "Đã xuất: ${outFile.absolutePath}\nSize: ${result.byteCount} bytes | Hash: ${result.hash}"
        tvStatus.text = info
        showAlert("Mã hóa thành công", info)
    }

    private fun showAlert(title: String, message: String) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showSnack(msg: String) {
        Snackbar.make(findViewById(android.R.id.content), msg, Snackbar.LENGTH_SHORT).show()
    }
}
