package com.kawah.browser

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Debug
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webContainer: FrameLayout
    private lateinit var urlInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var meterApiBadge: TextView
    private lateinit var btnTabs: Button
    private lateinit var btnAdblock: Button

    private val webViews = mutableMapOf<Long, WebView>()
    private var activeTabId: Long = 1L
    private var adblockEnabled: Boolean = true
    private var memoryLimitMb: Int = 350

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            checkEmberTabs()
            updateMemoryMeter()
            handler.postDelayed(this, 5000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        webContainer = findViewById(R.id.webContainer)
        urlInput = findViewById(R.id.urlInput)
        progressBar = findViewById(R.id.progressBar)
        meterApiBadge = findViewById(R.id.meterApiBadge)
        btnTabs = findViewById(R.id.btnTabs)
        btnAdblock = findViewById(R.id.btnAdblock)

        findViewById<ImageButton>(R.id.btnHome).setOnClickListener {
            navigateActiveTab("kawah://home")
        }
        findViewById<Button>(R.id.btnBack).setOnClickListener {
            val wv = webViews[activeTabId]
            if (wv != null && wv.canGoBack()) wv.goBack()
        }
        findViewById<Button>(R.id.btnNewTab).setOnClickListener {
            openNewTab("kawah://home", isEmber = false, emberMinutes = 0)
        }
        findViewById<Button>(R.id.btnEmberTab).setOnClickListener {
            showEmberDurationDialog()
        }
        btnTabs.setOnClickListener { showTabSwitcher() }
        meterApiBadge.setOnClickListener { sleepOtherTabs() }
        btnAdblock.setOnClickListener { toggleAdblock() }

        urlInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                val normalized = RustCore.normalizeInputUrl(urlInput.text.toString())
                navigateActiveTab(normalized)
                true
            } else {
                false
            }
        }

        // Open initial tab synced with RustCore state
        val initialUrl = intent?.dataString?.takeIf { it.isNotBlank() } ?: "kawah://home"
        switchToTab(activeTabId, isEmber = false, url = initialUrl)
        refreshTabCount()
        updateMemoryMeter()
    }

    override fun onResume() {
        super.onResume()
        handler.postDelayed(ticker, 3000L)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebViewForTab(tabId: Long, isEmber: Boolean): WebView {
        return WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = !isEmber
            settings.databaseEnabled = !isEmber
            settings.cacheMode = if (isEmber) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false

            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tabId == activeTabId) {
                        progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                        progressBar.progress = newProgress
                    }
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        RustCore.updateTab(tabId, title, view?.url ?: "", System.currentTimeMillis())
                    }
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    if (RustCore.shouldBlockUrl(reqUrl)) {
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            ByteArrayInputStream(ByteArray(0))
                        )
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (tabId == activeTabId && !url.isNullOrBlank()) {
                        urlInput.setText(if (url.startsWith("file:///android_asset/home.html")) "" else url)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!url.isNullOrBlank()) {
                        val displayUrl = if (url.startsWith("file:///android_asset/home.html")) "kawah://home" else url
                        RustCore.updateTab(tabId, view?.title ?: "", displayUrl, System.currentTimeMillis())
                        if (displayUrl == "kawah://home") {
                            pushStatsToHome(this@apply)
                        }
                    }
                }
            }
        }
    }

    private fun openNewTab(url: String, isEmber: Boolean, emberMinutes: Int) {
        val raw = RustCore.createTab(url, isEmber, emberMinutes, System.currentTimeMillis())
        val obj = JSONObject(raw)
        val newId = obj.optLong("id", activeTabId)
        switchToTab(newId, isEmber = isEmber, url = url)
        refreshTabCount()
        if (isEmber) {
            Toast.makeText(this, "Tab Bara aktif ($emberMinutes menit)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun switchToTab(tabId: Long, isEmber: Boolean, url: String) {
        activeTabId = tabId
        val wv = webViews.getOrPut(tabId) {
            createWebViewForTab(tabId, isEmber).also { created ->
                loadUrlInto(created, url)
            }
        }
        webContainer.removeAllViews()
        webContainer.addView(wv)
        val current = wv.url ?: url
        urlInput.setText(
            if (current == "kawah://home" || current.startsWith("file:///android_asset/home.html")) ""
            else current
        )
        if (current.startsWith("file:///android_asset/home.html")) {
            pushStatsToHome(wv)
        }
    }

    private fun navigateActiveTab(url: String) {
        val wv = webViews[activeTabId] ?: return
        loadUrlInto(wv, url)
        RustCore.updateTab(activeTabId, "", url, System.currentTimeMillis())
    }

    private fun loadUrlInto(wv: WebView, url: String) {
        if (url == "kawah://home") {
            wv.loadUrl("file:///android_asset/home.html")
        } else {
            wv.loadUrl(url)
        }
    }

    private fun showEmberDurationDialog() {
        val labels = arrayOf("5 menit", "15 menit", "30 menit", "60 menit")
        val mins = intArrayOf(5, 15, 30, 60)
        AlertDialog.Builder(this)
            .setTitle("🔥 Tab Bara (hapus otomatis)")
            .setItems(labels) { _, which ->
                openNewTab("kawah://home", isEmber = true, emberMinutes = mins[which])
            }
            .show()
    }

    private fun showTabSwitcher() {
        val state = JSONObject(RustCore.getStateJson())
        val tabs = state.optJSONArray("tabs") ?: JSONArray()
        val titles = Array(tabs.length()) { i ->
            val t = tabs.getJSONObject(i)
            val prefix = when {
                t.optBoolean("is_ember") -> "🔥 "
                t.optBoolean("sleeping") -> "💤 "
                else -> ""
            }
            "$prefix${t.optString("title", "Tab")}"
        }
        AlertDialog.Builder(this)
            .setTitle("Daftar Tab (${tabs.length()})")
            .setItems(titles) { _, which ->
                val t = tabs.getJSONObject(which)
                switchToTab(
                    t.getLong("id"),
                    isEmber = t.optBoolean("is_ember"),
                    url = t.optString("url", "kawah://home")
                )
            }
            .setNeutralButton("Tidurkan Lainnya") { _, _ -> sleepOtherTabs() }
            .show()
    }

    private fun sleepOtherTabs() {
        val sleptJson = RustCore.sleepBackgroundTabs(activeTabId)
        val arr = JSONArray(sleptJson)
        var count = 0
        for (i in 0 until arr.length()) {
            val id = arr.getLong(i)
            val wv = webViews.remove(id)
            if (wv != null) {
                wv.stopLoading()
                wv.destroy()
                count++
            }
        }
        Toast.makeText(this, "Meter Api: $count tab ditidurkan", Toast.LENGTH_SHORT).show()
        updateMemoryMeter()
    }

    private fun checkEmberTabs() {
        val expiredJson = RustCore.collectExpiredEmberTabs(System.currentTimeMillis())
        val arr = JSONArray(expiredJson)
        if (arr.length() > 0) {
            for (i in 0 until arr.length()) {
                val id = arr.getLong(i)
                webViews.remove(id)?.apply {
                    clearHistory()
                    clearCache(true)
                    destroy()
                }
            }
            CookieManager.getInstance().removeSessionCookies(null)
            WebStorage.getInstance().deleteAllData()

            val st = JSONObject(RustCore.getStateJson())
            val fallbackId = st.optLong("active_tab_id", 1L)
            switchToTab(fallbackId, isEmber = false, url = "kawah://home")
            refreshTabCount()
            Toast.makeText(this, "Tab Bara kedaluwarsa & dibersihkan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleAdblock() {
        adblockEnabled = !adblockEnabled
        RustCore.setAdblockEnabled(adblockEnabled)
        btnAdblock.text = if (adblockEnabled) "🛡 ON" else "🛡 OFF"
        btnAdblock.setTextColor(if (adblockEnabled) 0xFF74E39A.toInt() else 0xFF8E89A3.toInt())
    }

    private fun getAppRamMb(): Int {
        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        return (memInfo.totalPss / 1024).coerceAtLeast(1)
    }

    private fun updateMemoryMeter() {
        val ramMb = getAppRamMb()
        meterApiBadge.text = "🔥 ${ramMb}MB"
        if (RustCore.shouldAutoSleep(ramMb) && webViews.size > 1) {
            sleepOtherTabs()
        }
        webViews[activeTabId]?.let { wv ->
            if (wv.url?.startsWith("file:///android_asset/home.html") == true) {
                pushStatsToHome(wv)
            }
        }
    }

    private fun pushStatsToHome(wv: WebView) {
        val st = JSONObject(RustCore.getStateJson())
        val tabCount = st.optJSONArray("tabs")?.length() ?: 1
        val blocked = RustCore.getBlockedCount()
        val ramMb = getAppRamMb()
        wv.evaluateJavascript(
            "window.updateKawahStats && window.updateKawahStats($ramMb, $blocked, $tabCount, $memoryLimitMb);",
            null
        )
    }

    private fun refreshTabCount() {
        val st = JSONObject(RustCore.getStateJson())
        val count = st.optJSONArray("tabs")?.length() ?: 1
        btnTabs.text = "Tab ($count)"
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        webViews.values.forEach { it.destroy() }
        webViews.clear()
        super.onDestroy()
    }
}
