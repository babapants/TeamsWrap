package com.teamswrap

import android.Manifest
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Toast
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import android.webkit.*
import android.widget.Button
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var pendingPerm: PermissionRequest? = null
    private val prefs by lazy { getSharedPreferences("wrap", MODE_PRIVATE) }
    private var width: Int
        get() = prefs.getInt("width", 1100)
        set(v) { prefs.edit().putInt("width", v).apply() }

    private val startUrl = "https://teams.microsoft.com"
    private val desktopUa = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    private val allowed = listOf(
        "microsoft.com", "microsoftonline.com", "microsoftonline-p.com", "live.com", "office.com",
        "office365.com", "sharepoint.com", "cloud.microsoft", "msauth.net", "msftauth.net",
        "skype.com", "windows.net", "azureedge.net", "microsoft365.com"
    )

    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCb = null
    }
    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        pendingPerm?.let { p -> p.grant(p.resources) }
        pendingPerm = null
    }

    private fun isAllowed(host: String?) =
        host != null && allowed.any { host == it || host.endsWith(".$it") }

    private fun applyWidth() {
        val js = "(function(){var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m);}" +
            "m.content='width=$width';})();"
        web.evaluateJavascript(js, null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#464EB8")
        web = WebView(this)
        val root = FrameLayout(this)
        root.addView(web, ViewGroup.LayoutParams(-1, -1))

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            userAgentString = desktopUa
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(web.settings, emptySet())

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "http" || u.scheme == "https") {
                    if (isAllowed(u.host) || r.isRedirect || !r.hasGesture()) return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                    return true
                }
                Toast.makeText(this@MainActivity, "Blocked: ${u.scheme}://${u.host}", Toast.LENGTH_LONG).show()
                return true
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) Toast.makeText(this@MainActivity,
                    "Failed: ${r.url} (${e.description})", Toast.LENGTH_LONG).show()
            }
            override fun onPageStarted(v: WebView, url: String?, f: android.graphics.Bitmap?) = applyWidth()
            override fun onPageCommitVisible(v: WebView, url: String?) = applyWidth()
            override fun onPageFinished(v: WebView, url: String?) = applyWidth()
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
            ): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try { chooser.launch(p.createIntent()); true }
                catch (e: Exception) { fileCb = null; false }
            }
            override fun onPermissionRequest(req: PermissionRequest) {
                runOnUiThread {
                    pendingPerm = req
                    perms.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                }
            }
        }

        web.setDownloadListener { url, ua, cd, mime, _ ->
            val name = URLUtil.guessFileName(url, cd, mime)
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url) ?: "")
                addRequestHeader("User-Agent", ua)
                setMimeType(mime)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
        }

        val density = resources.displayMetrics.density
        val btn = Button(this).apply {
            text = "\u2699"
            alpha = 0.45f
            setOnClickListener { showMenu() }
        }
        root.addView(btn, FrameLayout.LayoutParams((44 * density).toInt(), (44 * density).toInt(),
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, (8 * density).toInt(), (80 * density).toInt()) })

        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })

        if (savedInstanceState == null) web.loadUrl(startUrl) else web.restoreState(savedInstanceState)
    }

    private fun showMenu() {
        val opts = arrayOf("Fit: narrow (900)", "Fit: medium (1100)", "Fit: wide (1300)",
            "Fit: extra wide (1500)", "Reload", "Sign out / clear data")
        AlertDialog.Builder(this).setTitle("Teams options").setItems(opts) { _, i ->
            when (i) {
                0 -> { width = 900; web.reload() }
                1 -> { width = 1100; web.reload() }
                2 -> { width = 1300; web.reload() }
                3 -> { width = 1500; web.reload() }
                4 -> web.reload()
                5 -> {
                    CookieManager.getInstance().removeAllCookies(null)
                    web.clearCache(true)
                    WebStorage.getInstance().deleteAllData()
                    web.loadUrl(startUrl)
                }
            }
        }.show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() { super.onPause(); CookieManager.getInstance().flush(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
}
