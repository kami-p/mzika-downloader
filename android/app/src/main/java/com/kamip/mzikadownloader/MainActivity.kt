package com.kamip.mzikadownloader

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject

/** Shows the page shared with the desktop app (the repo's ui folder). */
class MainActivity : Activity() {
    private lateinit var page: WebView
    private lateinit var frame: FrameLayout
    private var sharedLink: String? = null
    private val settings by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        page = WebView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            getSettings().javaScriptEnabled = true
            getSettings().textZoom = 100 // the pixel font only looks right at its own size
            addJavascriptInterface(Bridge(), "MzikaAndroid")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                    assets.shouldInterceptRequest(request.url)

                // The page never needs to go anywhere else.
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

                // Android may end the page's process when memory is low. Show the page again
                // instead of letting that close the app and the running download.
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    recreate()
                    return true
                }
            }
        }
        frame = FrameLayout(this).apply {
            setBackgroundColor(settings.getInt("background", getColor(R.color.background)))
            addView(page)
        }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { view, insets ->
            val space = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(space.left, space.top, space.right, space.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(frame)
        readShare(intent)
        page.loadUrl("https://appassets.androidplatform.net/index.html")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
        page.evaluateJavascript("useSharedLink()", null)
    }

    private fun readShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        sharedLink = intent.getStringExtra(Intent.EXTRA_TEXT)?.let(Spotify::findLink)
    }

    override fun onDestroy() {
        page.destroy()
        super.onDestroy()
    }

    /** Answers the same requests as app.py. Runs on a background thread. */
    private inner class Bridge {
        @JavascriptInterface
        fun takeSharedLink(): String = sharedLink.orEmpty().also { sharedLink = null }

        @JavascriptInterface
        fun request(path: String, body: String): String = try {
            answer(path, JSONObject(body)).toString()
        } catch (e: UserError) {
            JSONObject().put("error", e.message).put("refused", true).toString()
        }
    }

    private fun answer(path: String, data: JSONObject): JSONObject = when (path) {
        "/api/state" -> Downloader.snapshot()
        "/api/settings" -> JSONObject()
            .put("folder", Library.ROOT).put("fixedFolder", true)
            .put("formats", JSONArray(Converter.FORMATS.keys))
            .put("format", settings.getString("format", "mp3"))
            .put("theme", settings.getString("theme", "arcade"))
        "/api/start" -> {
            val link = Spotify.findLink(data.optString("url"))
                ?: throw UserError("That doesn't look like a Spotify playlist, album or song link.")
            val format = data.optString("format")
            if (format !in Converter.FORMATS) throw UserError("Unknown format.")
            Downloader.start(this, link, format)
            settings.edit().putString("format", format).apply()
            runOnUiThread {
                askForNotifications()
                startForegroundService(Intent(this, DownloadService::class.java))
            }
            Downloader.snapshot()
        }
        "/api/stop" -> {
            Downloader.stop()
            Downloader.snapshot()
        }
        "/api/theme" -> {
            val background = Color.parseColor(data.getString("background"))
            settings.edit().putString("theme", data.getString("theme")).putInt("background", background).apply()
            runOnUiThread { frame.setBackgroundColor(background) }
            JSONObject()
        }
        else -> throw UserError("Unknown request.")
    }

    private fun askForNotifications() {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(permission), 0)
        }
    }
}
