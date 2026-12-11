package ir.smartphonebook.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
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
        @JavascriptInterface fun importData() { runOnUiThread {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(i, importRequest)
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
                web.evaluateJavascript("window.importBackup($escaped)", null)
            }
        }
    }
}
