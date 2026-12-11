package ir.smartphonebook.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.ByteArrayOutputStream
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.WorkbookFactory
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var pendingSpeech = "search"
    private val speechRequest = 501
    private val importRequest = 502
    private val exportRequest = 503
    private val excelRequest = 504
    private val photoRequest = 505
    private val backgroundRequest = 506

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webChromeClient = WebChromeClient()
        web.webViewClient = WebViewClient()
        web.addJavascriptInterface(PhonebookBridge(), "PhonebookNative")
        setContentView(web)
        web.loadUrl("file:///android_asset/index.html")
    }

    inner class PhonebookBridge {
        @JavascriptInterface fun dial(number: String) { runOnUiThread {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
            startActivity(intent)
        } }

        @JavascriptInterface fun speak(mode: String) { runOnUiThread { startSpeech(mode) } }
        @JavascriptInterface fun exportData(json: String) { runOnUiThread {
            exportJson = json
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "phonebook-backup.json")
            }
            startActivityForResult(i, exportRequest)
        } }
        @JavascriptInterface fun shareData(json: String) { runOnUiThread {
            try {
                val folder = File(cacheDir, "shared").apply { mkdirs() }
                val backup = File(folder, "phonebook-backup.json")
                backup.writeText(json, Charsets.UTF_8)
                val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", backup)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = android.content.ClipData.newUri(contentResolver, "phonebook-backup.json", uri)
                }
                startActivity(Intent.createChooser(send, "اشتراک‌گذاری نسخه پشتیبان دفترچه تلفن"))
            } catch (e: Exception) {
                android.widget.Toast.makeText(this@MainActivity, "ساخت فایل اشتراک‌گذاری ناموفق بود", android.widget.Toast.LENGTH_LONG).show()
            }
        } }
        @JavascriptInterface fun importData() { runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
            }
            startActivityForResult(i, importRequest)
        } }
        @JavascriptInterface fun importExcel() { runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/vnd.ms-excel", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream"))
            }
            startActivityForResult(i, excelRequest)
        } }
        @JavascriptInterface fun choosePhoto() { runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(i, photoRequest)
        } }
        @JavascriptInterface fun chooseBackground() { runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }
            startActivityForResult(i, backgroundRequest)
        } }
    }

    private var exportJson = ""
    private fun startSpeech(mode: String) {
        pendingSpeech = mode
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            web.evaluateJavascript("window.voiceResult('تشخیص گفتار در این گوشی در دسترس نیست')", null)
            return
        }
        web.evaluateJavascript("window.setVoiceMode(" + org.json.JSONObject.quote(mode) + ")", null)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), speechRequest)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (mode == "search") "نام مخاطب را بگویید" else "اطلاعات مخاطب را بگویید")
        }
        try { startActivityForResult(intent, speechRequest) } catch (_: Exception) {
            web.evaluateJavascript("window.voiceResult('امکان شروع تشخیص صدا وجود ندارد')", null)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == speechRequest && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startSpeech(pendingSpeech)
    }

    @Deprecated("Deprecated in Android API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            speechRequest -> {
                val words = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
                val escaped = org.json.JSONObject.quote(words)
                web.evaluateJavascript("window.voiceResult($escaped)", null)
            }
            exportRequest -> data.data?.let { uri ->
                contentResolver.openOutputStream(uri)?.use { it.write(exportJson.toByteArray(Charsets.UTF_8)) }
            }
            importRequest -> data.data?.let { uri ->
                val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val escaped = org.json.JSONObject.quote(json)
                web.evaluateJavascript("window.receiveBackupData($escaped)", null)
            }
            excelRequest -> data.data?.let { uri ->
                try {
                    val rows = contentResolver.openInputStream(uri)?.use { stream ->
                        WorkbookFactory.create(stream).use { workbook ->
                            val sheet = workbook.getSheetAt(0)
                            val formatter = DataFormatter(java.util.Locale("fa", "IR"))
                            val result = org.json.JSONArray()
                            for (row in sheet) {
                                val cells = org.json.JSONArray()
                                val last = maxOf(row.lastCellNum.toInt(), 0)
                                for (column in 0 until last) {
                                    val cell = row.getCell(column, org.apache.poi.ss.usermodel.Row.MissingCellPolicy.RETURN_BLANK_AS_NULL)
                                    cells.put(if (cell == null) "" else formatter.formatCellValue(cell).trim())
                                }
                                result.put(cells)
                            }
                            result.toString()
                        }
                    } ?: "[]"
                    val escaped = org.json.JSONObject.quote(rows)
                    web.evaluateJavascript("window.receiveExcelRows($escaped)", null)
                } catch (e: Exception) {
                    val message = org.json.JSONObject.quote("خواندن اکسل انجام نشد: " + (e.message ?: "فرمت پشتیبانی نمی‌شود"))
                    web.evaluateJavascript("window.receiveExcelRows('[]')", null)
                }
            }
            photoRequest -> data.data?.let { uri ->
                try {
                    val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    if (bitmap != null) {
                        val scale = minOf(1f, 420f / maxOf(bitmap.width, bitmap.height))
                        val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
                        val out = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                        val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                        web.evaluateJavascript("window.receiveContactPhoto('data:image/jpeg;base64,$encoded')", null)
                    }
                } catch (_: Exception) { web.evaluateJavascript("window.receiveContactPhoto('')", null) }
            }
            backgroundRequest -> data.data?.let { uri ->
                try {
                    val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    if (bitmap != null) {
                        val scale = minOf(1f, 1100f / maxOf(bitmap.width, bitmap.height))
                        val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
                        val out = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 62, out)
                        val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                        web.evaluateJavascript("window.receiveBackgroundImage('data:image/jpeg;base64,$encoded')", null)
                    }
                } catch (_: Exception) { web.evaluateJavascript("window.receiveBackgroundImage('')", null) }
            }
        }
    }
}
