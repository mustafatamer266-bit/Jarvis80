package com.jarvis.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var pendingFileChooser: ValueCallback<Array<android.net.Uri>>? = null
    private val tools by lazy { PhoneTools(this) }
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(3)

    /** Uygulamanin isteyebilecegi butun calisma zamani izinleri. */
    private fun allPerms(): List<String> {
        val l = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA, Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS, Manifest.permission.READ_CALL_LOG,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT < 30) { l.add(Manifest.permission.READ_EXTERNAL_STORAGE); l.add(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
        return l
    }
    fun askPerms(p: Array<String>) { runOnUiThread { try { permLauncher.launch(p) } catch (e: Exception) {} } }

    /** Hangi yetkiler verilmis: arayuzdeki YETKILER paneli ve yetki_durumu araci icin. */
    fun permStatus(): String {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val listeners = android.provider.Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        val accs = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return JSONObject()
            .put("temel", allPerms().all { hasPerm(it) })
            .put("eksik", allPerms().filter { !hasPerm(it) }.joinToString(", ") { it.substringAfterLast('.') })
            .put("erisilebilirlik", JarvisAccessibility.instance != null || accs.contains(packageName))
            .put("bildirim", listeners.contains(packageName))
            .put("dosya", if (Build.VERSION.SDK_INT >= 30) android.os.Environment.isExternalStorageManager() else hasPerm(Manifest.permission.WRITE_EXTERNAL_STORAGE))
            .put("ayar", android.provider.Settings.System.canWrite(this))
            .put("ustte", android.provider.Settings.canDrawOverlays(this))
            .put("rahatsiz", nm.isNotificationPolicyAccessGranted)
            .toString()
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        emit("permissions", JSONObject().put("ok", hasPerm(Manifest.permission.RECORD_AUDIO) && hasPerm(Manifest.permission.CAMERA)).toString())
    }
    private val pickLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        val uris = if (r.resultCode == RESULT_OK && data != null) WebChromeClient.FileChooserParams.parseResult(r.resultCode, data) else null
        pendingFileChooser?.onReceiveValue(uris); pendingFileChooser = null
    }

    private fun hasPerm(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        web = WebView(this)
        setContentView(web)
        web.setBackgroundColor(0xFF02080F.toInt())
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
        }
        web.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        web.addJavascriptInterface(Bridge(), "Native")
        web.webViewClient = object : WebViewClient() {
            // kendi dosyamiz disindaki sayfalar da uygulama icinde acilsin (PC paneli vb.)
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = false
            // PC panelinin kendinden imzali sertifikasi: kullanici bilerek baglandi, devam et
            override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: android.net.http.SslError) {
                if (e.url.startsWith("https://192.") || e.url.startsWith("https://10.") || e.url.startsWith("https://172.")) h.proceed() else h.cancel()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread { request.grant(request.resources) } // izinler zaten uygulamaya bir kez verildi
            }
            override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<android.net.Uri>>, p: FileChooserParams): Boolean {
                pendingFileChooser?.onReceiveValue(null); pendingFileChooser = cb
                return try { pickLauncher.launch(p.createIntent()); true } catch (e: Exception) { pendingFileChooser = null; false }
            }
        }

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = Locale("tr", "TR")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { emit("speakDone", "\"\"") }
                    @Deprecated("") override fun onError(id: String?) { emit("speakDone", "\"\"") }
                })
            }
        }

        // Izinler: yalnizca eksik olanlar, ilk acilista BIR KEZ sorulur
        val need = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA).filter { !hasPerm(it) }
        if (need.isNotEmpty()) permLauncher.launch(need.toTypedArray())

        web.loadUrl("file:///android_asset/index.html")
    }

    private fun emit(type: String, jsonData: String) {
        runOnUiThread { web.evaluateJavascript("window.onNative && window.onNative('$type', $jsonData)", null) }
    }

    inner class Bridge {
        private val prefs get() = getSharedPreferences("jarvis", Context.MODE_PRIVATE)

        @JavascriptInterface fun getPref(k: String): String = prefs.getString(k, "") ?: ""
        @JavascriptInterface fun setPref(k: String, v: String) { prefs.edit().putString(k, v).apply() }

        /** Yedek ses: Android'in kendi TTS'i (internet yokken). mode: jarvis | ultron */
        @JavascriptInterface fun speak(text: String, mode: String) {
            if (!ttsReady) { emit("speakDone", "\"\""); return }
            val ultron = mode == "ultron"
            tts?.setPitch(if (ultron) 0.45f else 0.78f)
            tts?.setSpeechRate(if (ultron) 0.82f else 0.95f)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "u" + System.nanoTime())
        }
        @JavascriptInterface fun stopSpeak() { tts?.stop() }

        @JavascriptInterface fun listen() {
            runOnUiThread {
                if (!hasPerm(Manifest.permission.RECORD_AUDIO)) { emit("listenError", "\"izin yok\""); return@runOnUiThread }
                if (!SpeechRecognizer.isRecognitionAvailable(this@MainActivity)) { emit("listenError", "\"Konusma tanima servisi yok\""); return@runOnUiThread }
                recognizer?.destroy()
                recognizer = SpeechRecognizer.createSpeechRecognizer(this@MainActivity).also { r ->
                    r.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(p: Bundle?) { emit("listenState", "\"ready\"") }
                        override fun onBeginningOfSpeech() { emit("listenState", "\"speaking\"") }
                        override fun onRmsChanged(rms: Float) { emit("rms", rms.toString()) }
                        override fun onBufferReceived(b: ByteArray?) {}
                        override fun onEndOfSpeech() { emit("listenState", "\"end\"") }
                        override fun onError(e: Int) { emit("listenError", "\"kod $e\"") }
                        override fun onPartialResults(p: Bundle?) {
                            p?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { emit("partial", JSONObject.quote(it)) }
                        }
                        override fun onResults(res: Bundle?) {
                            val t = res?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                            emit("heard", JSONObject.quote(t))
                        }
                        override fun onEvent(t: Int, p: Bundle?) {}
                    })
                    r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    })
                }
            }
        }
        @JavascriptInterface fun stopListen() { runOnUiThread { recognizer?.stopListening() } }

        /** Dosyayi telefona kaydet: Downloads/JARVIS klasoru (izin istemeden, MediaStore). */
        @JavascriptInterface fun saveFile(name: String, mime: String, base64: String): String {
            return try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                if (Build.VERSION.SDK_INT >= 29) {
                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/JARVIS")
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return "HATA"
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    "Download/JARVIS/$name"
                } else {
                    val dir = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "JARVIS")
                    dir.mkdirs(); java.io.File(dir, name).writeBytes(bytes); "Download/JARVIS/$name"
                }
            } catch (e: Exception) { "HATA: ${e.message}" }
        }

        /** Bir telefon aracini arka planda calistirir; sonuc 'toolResult' olayi ile doner. */
        @JavascriptInterface fun tool(id: String, name: String, argsJson: String) {
            pool.execute {
                val r = try { tools.run(name, JSONObject(if (argsJson.isBlank()) "{}" else argsJson)) } catch (e: Throwable) { "HATA: ${e.message}" }
                emit("toolResult", JSONObject().put("id", id).put("r", r).toString())
            }
        }
        @JavascriptInterface fun permStatus(): String = this@MainActivity.permStatus()
        @JavascriptInterface fun requestAllPermissions() {
            val need = allPerms().filter { !hasPerm(it) }
            if (need.isNotEmpty()) askPerms(need.toTypedArray())
        }
        /** Ozel yetki sayfalarini acar (Android bunlari yalnizca kullanicinin elle acmasina izin verir). */
        @JavascriptInterface fun openGrant(which: String) {
            val pkg = android.net.Uri.parse("package:$packageName")
            val i = when (which) {
                "erisilebilirlik" -> Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                "bildirim" -> Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                "dosya" -> if (Build.VERSION.SDK_INT >= 30) Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg) else null
                "ayar" -> Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
                "ustte" -> Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
                "rahatsiz" -> Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                "uygulama" -> Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
                else -> null
            }
            runOnUiThread {
                if (i == null) { requestAllPermissions(); return@runOnUiThread }
                try { startActivity(i) } catch (e: Exception) { try { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) } catch (e2: Exception) {} }
            }
        }

        @JavascriptInterface fun requestPermissions() {
            runOnUiThread {
                val need = listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA).filter { !hasPerm(it) }
                if (need.isNotEmpty()) permLauncher.launch(need.toTypedArray())
            }
        }
    }

    override fun onBackPressed() {
        web.evaluateJavascript("window.onBackKey ? window.onBackKey() : false") { r ->
            if (r != "true") { if (web.canGoBack()) web.goBack() else super.onBackPressed() }
        }
    }
    override fun onResume() { super.onResume(); emit("resume", "\"\"") }
    override fun onDestroy() { pool.shutdownNow(); tts?.shutdown(); recognizer?.destroy(); super.onDestroy() }
}
