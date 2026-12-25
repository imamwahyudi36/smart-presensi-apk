package id.sch.smartpresensi.portal

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val PREFS_NAME = "smart_presensi_prefs"
        private const val KEY_PORTAL_URL = "portal_url"

        // Kosongkan agar menjadi APK Universal (bisa scan QR / tempel link sekolah mana saja).
        // Atau isi URL Portal di bawah ini jika ingin khusus 1 sekolah.
        private const val DEFAULT_PORTAL_URL = ""
    }

    private lateinit var webContainer: FrameLayout
    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var errorLayout: LinearLayout
    private lateinit var tvErrorDesc: TextView
    private lateinit var setupLayout: ScrollView
    private lateinit var etPortalUrl: EditText
    private lateinit var btnBackToWeb: MaterialButton

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var cameraPhotoUri: Uri? = null
    private var cameraPhotoFile: File? = null
    private var pendingPermissionRequest: PermissionRequest? = null

    private val externalHosts = setOf(
        "wa.me",
        "api.whatsapp.com",
        "chat.whatsapp.com",
        "play.google.com",
        "maps.google.com"
    )

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val req = pendingPermissionRequest
            pendingPermissionRequest = null
            if (req != null) {
                if (granted) {
                    req.grant(req.resources)
                } else {
                    req.deny()
                    toast("Izin kamera diperlukan untuk mengambil foto.")
                }
            }
        }

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val callback = filePathCallback
            filePathCallback = null
            if (callback == null) {
                cleanupTempCameraFile()
                return@registerForActivityResult
            }

            var results: Array<Uri>? = null
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data
                val clipData = data?.clipData
                if (clipData != null && clipData.itemCount > 0) {
                    results = Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
                } else if (data?.data != null) {
                    results = arrayOf(data.data!!)
                } else if (cameraPhotoUri != null && cameraPhotoFile != null && cameraPhotoFile!!.length() > 0L) {
                    results = arrayOf(cameraPhotoUri!!)
                }
            }

            if (results == null) {
                cleanupTempCameraFile()
            } else {
                cameraPhotoUri = null
                cameraPhotoFile = null
            }
            callback.onReceiveValue(results)
        }

    private val qrScannerLauncher =
        registerForActivityResult(ScanContract()) { result ->
            val raw = result.contents?.trim()
            if (raw.isNullOrEmpty()) return@registerForActivityResult
            val normalized = normalizePortalUrl(raw)
            if (normalized != null) {
                savePortalUrl(normalized)
                etPortalUrl.setText(normalized)
                toast("QR Code terbaca! Membuka Portal...")
                openPortal(normalized)
            } else {
                toast("QR Code bukan link web yang valid: $raw")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webContainer = findViewById(R.id.webContainer)
        webView = findViewById(R.id.webView)
        progressBar = findViewById(R.id.progressBar)
        errorLayout = findViewById(R.id.errorLayout)
        tvErrorDesc = findViewById(R.id.tvErrorDesc)
        setupLayout = findViewById(R.id.setupLayout)
        etPortalUrl = findViewById(R.id.etPortalUrl)
        btnBackToWeb = findViewById(R.id.btnBackToWeb)

        configureWebView()
        bindButtons()
        registerBackNavigation()

        val initialUrl = getSavedPortalUrl()
        if (initialUrl.isNotEmpty()) {
            openPortal(initialUrl)
        } else {
            showSetupScreen()
        }
    }

    private fun bindButtons() {
        findViewById<MaterialButton>(R.id.btnScanQr).setOnClickListener {
            val options = ScanOptions().apply {
                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                setPrompt("Arahkan kamera ke QR Code Portal Sekolah")
                setBeepEnabled(true)
                setOrientationLocked(true)
            }
            qrScannerLauncher.launch(options)
        }

        findViewById<MaterialButton>(R.id.btnSaveUrl).setOnClickListener {
            val raw = etPortalUrl.text?.toString()?.trim().orEmpty()
            val normalized = normalizePortalUrl(raw)
            if (normalized == null) {
                toast("Masukkan link Portal Sekolah yang valid (awalan https://)")
                return@setOnClickListener
            }
            savePortalUrl(normalized)
            openPortal(normalized)
        }

        btnBackToWeb.setOnClickListener {
            val saved = getSavedPortalUrl()
            if (saved.isNotEmpty()) {
                showWebScreen()
                if (webView.url.isNullOrEmpty()) {
                    webView.loadUrl(saved)
                }
            }
        }

        findViewById<MaterialButton>(R.id.btnRetry).setOnClickListener {
            val target = webView.url?.takeIf { it.isNotBlank() } ?: getSavedPortalUrl()
            if (target.isNotEmpty()) {
                openPortal(target)
            } else {
                showSetupScreen()
            }
        }

        findViewById<MaterialButton>(R.id.btnChangeUrlFromError).setOnClickListener {
            showSetupScreen()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = false
            displayZoomControls = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)

        webView.addJavascriptInterface(DownloadBridge(), "AndroidBridge")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                return handleUrlNavigation(url, loadInMain = false)
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                errorLayout.visibility = View.GONE
                if (setupLayout.visibility != View.VISIBLE) {
                    webContainer.visibility = View.VISIBLE
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                try {
                    CookieManager.getInstance().flush()
                } catch (_: Exception) {
                }
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString() ?: "Koneksi terputus"
                    tvErrorDesc.text = "Gagal terhubung ($desc). Periksa internet atau link Portal Anda."
                    webContainer.visibility = View.GONE
                    errorLayout.visibility = View.VISIBLE
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                val needsCamera = request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
                if (!needsCamera) {
                    runOnUiThread { request.grant(request.resources) }
                    return
                }
                val hasCam = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED

                if (hasCam) {
                    runOnUiThread { request.grant(request.resources) }
                } else {
                    pendingPermissionRequest = request
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }

            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                launchFileAndCameraChooser(fileChooserParams)
                return true
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val tempWebView = WebView(this@MainActivity)
                var handled = false
                tempWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        if (!handled) {
                            handled = true
                            val url = request?.url?.toString()
                            if (!url.isNullOrBlank()) {
                                handleUrlNavigation(url, loadInMain = true)
                            }
                            tempWebView.destroy()
                        }
                        return true
                    }

                    override fun onPageStarted(
                        v: WebView?,
                        url: String?,
                        favicon: android.graphics.Bitmap?
                    ) {
                        if (!handled && !url.isNullOrBlank() && url != "about:blank") {
                            handled = true
                            handleUrlNavigation(url, loadInMain = true)
                            tempWebView.destroy()
                        }
                    }
                }
                transport.webView = tempWebView
                resultMsg.sendToTarget()
                return true
            }
        }

        webView.setDownloadListener(DownloadListener { url, _, contentDisposition, mimeType, _ ->
            if (url.isNullOrBlank()) return@DownloadListener
            val guessedName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            when {
                url.startsWith("data:", ignoreCase = true) -> {
                    saveDataUrlToDownloads(url, guessedName)
                }
                url.startsWith("blob:", ignoreCase = true) -> {
                    fetchBlobAndSave(url, guessedName)
                }
                else -> {
                    downloadHttpFile(url, guessedName, mimeType)
                }
            }
        })
    }

    private fun handleUrlNavigation(url: String, loadInMain: Boolean): Boolean {
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: ""

        if (scheme == "http" || scheme == "https") {
            val host = uri.host?.lowercase(Locale.ROOT) ?: ""
            if (externalHosts.contains(host)) {
                openExternalUri(uri)
                return true
            }
            if (loadInMain) {
                webView.loadUrl(url)
                return true
            }
            return false
        }

        if (scheme == "intent") {
            return try {
                val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                if (intent.resolveActivity(packageManager) != null) {
                    startActivity(intent)
                } else {
                    val fallback = intent.getStringExtra("browser_fallback_url")
                    if (!fallback.isNullOrBlank()) webView.loadUrl(fallback)
                }
                true
            } catch (_: Exception) {
                true
            }
        }

        openExternalUri(uri)
        return true
    }

    private fun openExternalUri(uri: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri)
            startActivity(intent)
        } catch (_: Exception) {
            toast("Tidak ada aplikasi yang mendukung tautan ini.")
        }
    }

    private fun launchFileAndCameraChooser(params: WebChromeClient.FileChooserParams?) {
        cleanupTempCameraFile()
        val acceptTypes = params?.acceptTypes?.filter { it.isNotBlank() }.orEmpty()
        val allowImages = acceptTypes.isEmpty() || acceptTypes.any {
            it.contains("image", ignoreCase = true) || it == "*/*"
        }

        var cameraIntent: Intent? = null
        if (allowImages && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            cameraIntent = createCameraIntent()
        }

        val contentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (acceptTypes.size == 1 && acceptTypes[0].contains("/")) {
                acceptTypes[0]
            } else if (allowImages && acceptTypes.isNotEmpty() && acceptTypes.all { it.contains("image") }) {
                "image/*"
            } else {
                "*/*"
            }
        }

        val chooser = Intent(Intent.ACTION_CHOOSER).apply {
            putExtra(Intent.EXTRA_INTENT, contentIntent)
            putExtra(Intent.EXTRA_TITLE, "Pilih File atau Ambil Foto")
            if (cameraIntent != null) {
                putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(cameraIntent))
            }
        }

        try {
            fileChooserLauncher.launch(chooser)
        } catch (_: Exception) {
            filePathCallback?.onReceiveValue(null)
            filePathCallback = null
            cleanupTempCameraFile()
            toast("Gagal membuka pemilih file.")
        }
    }

    private fun createCameraIntent(): Intent? {
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File.createTempFile("SP_${stamp}_", ".jpg", cacheDir)
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            cameraPhotoFile = file
            cameraPhotoUri = uri
            Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        } catch (_: Exception) {
            cleanupTempCameraFile()
            null
        }
    }

    private fun cleanupTempCameraFile() {
        cameraPhotoUri = null
        try {
            cameraPhotoFile?.delete()
        } catch (_: Exception) {
        }
        cameraPhotoFile = null
    }

    private fun downloadHttpFile(url: String, fileName: String, mimeType: String?) {
        try {
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType ?: "*/*")
                setTitle(fileName)
                setDescription("Mengunduh dari Smart Presensi")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            toast("Mengunduh $fileName...")
        } catch (_: Exception) {
            openExternalUri(Uri.parse(url))
        }
    }

    private fun fetchBlobAndSave(blobUrl: String, fileName: String) {
        val safeUrl = blobUrl.replace("'", "\\'")
        val safeName = fileName.replace("'", "\\'")
        val js = """
            (function() {
              fetch('$safeUrl')
                .then(function(r) { return r.blob(); })
                .then(function(blob) {
                  var reader = new FileReader();
                  reader.onloadend = function() {
                    if (window.AndroidBridge && reader.result) {
                      window.AndroidBridge.saveDataUrl(reader.result, '$safeName');
                    }
                  };
                  reader.readAsDataURL(blob);
                });
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun saveDataUrlToDownloads(dataUrl: String, rawFileName: String) {
        try {
            val commaIdx = dataUrl.indexOf(',')
            if (commaIdx <= 0) return
            val header = dataUrl.substring(5, commaIdx)
            val mime = header.substringBefore(';').ifBlank { "application/octet-stream" }
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
                mime.contains("pdf") -> "pdf"
                mime.contains("spreadsheetml") -> "xlsx"
                mime.contains("ms-excel") -> "xls"
                mime.contains("json") -> "json"
                mime.contains("zip") -> "zip"
                else -> "bin"
            }
            val cleanName = if (rawFileName.contains(".") && !rawFileName.endsWith(".bin", ignoreCase = true)) {
                rawFileName
            } else {
                "SmartPresensi_${System.currentTimeMillis()}.$ext"
            }
            val bytes = Base64.decode(dataUrl.substring(commaIdx + 1), Base64.DEFAULT)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore null")
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            } else {
                val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
                val outFile = File(dir, cleanName)
                FileOutputStream(outFile).use { it.write(bytes) }
            }
            runOnUiThread { toast("Tersimpan: $cleanName") }
        } catch (_: Exception) {
            runOnUiThread { toast("Gagal menyimpan file ke perangkat.") }
        }
    }

    inner class DownloadBridge {
        @JavascriptInterface
        fun saveDataUrl(dataUrl: String, fileName: String) {
            saveDataUrlToDownloads(dataUrl, fileName)
        }
    }

    private fun registerBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (setupLayout.visibility == View.VISIBLE) {
                    if (getSavedPortalUrl().isNotEmpty() && !webView.url.isNullOrEmpty()) {
                        showWebScreen()
                    } else {
                        finish()
                    }
                    return
                }
                if (webContainer.visibility == View.VISIBLE && webView.canGoBack()) {
                    webView.goBack()
                    return
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Smart Presensi Sekolah")
                    .setMessage("Keluar dari aplikasi atau ganti link Portal sekolah?")
                    .setPositiveButton("Keluar") { _, _ -> finish() }
                    .setNeutralButton("Ganti Link") { _, _ -> showSetupScreen() }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        })
    }

    override fun onPause() {
        super.onPause()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    override fun onStop() {
        super.onStop()
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
    }

    private fun normalizePortalUrl(raw: String): String? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        if (!text.startsWith("http://", ignoreCase = true) && !text.startsWith("https://", ignoreCase = true)) {
            if (text.contains(".")) {
                text = "https://$text"
            } else {
                return null
            }
        }
        val uri = Uri.parse(text)
        return if (uri.host.isNullOrBlank()) null else text
    }

    private fun getSavedPortalUrl(): String {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_PORTAL_URL, "")?.trim().orEmpty()
        return if (saved.isNotEmpty()) saved else DEFAULT_PORTAL_URL
    }

    private fun savePortalUrl(url: String) {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PORTAL_URL, url)
            .apply()
    }

    private fun openPortal(url: String) {
        showWebScreen()
        webView.loadUrl(url)
    }

    private fun showWebScreen() {
        setupLayout.visibility = View.GONE
        errorLayout.visibility = View.GONE
        webContainer.visibility = View.VISIBLE
    }

    private fun showSetupScreen() {
        val saved = getSavedPortalUrl()
        etPortalUrl.setText(saved)
        btnBackToWeb.visibility = if (saved.isNotEmpty() && !webView.url.isNullOrEmpty()) View.VISIBLE else View.GONE
        webContainer.visibility = View.GONE
        errorLayout.visibility = View.GONE
        setupLayout.visibility = View.VISIBLE
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
