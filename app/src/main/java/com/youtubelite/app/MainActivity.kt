package com.youtubelite.app

import android.app.Activity
import android.app.Dialog
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError

class MainActivity : Activity() {

    private lateinit var rootLayout: FrameLayout
    private lateinit var geckoView: GeckoView
    private lateinit var geckoSession: GeckoSession
    private lateinit var progressBar: ProgressBar
    private lateinit var offlineOverlay: LinearLayout
    private lateinit var offlineListContainer: LinearLayout
    private lateinit var offlineHeaderTitle: TextView
    private lateinit var offlineHeaderAction: TextView
    private lateinit var offlineBackBtn: TextView
    private var offlineOpenedFromYouTab = false

    private var isFullscreen = false
    private var canGoBackState = false
    private var currentUrl = HOME_URL
    private var currentTitle = "YouTube Lite"
    private var backCallback: OnBackInvokedCallback? = null

    companion object {
        private const val HOME_URL = "https://m.youtube.com"
        private const val EXT_URI = "resource://android/assets/yt_adblock/"
        private const val EXT_ID = "yt-adblock@youtubelite.app"

        @Volatile
        private var sharedRuntime: GeckoRuntime? = null
        private var installedExtension: WebExtension? = null

        fun getOrCreateRuntime(activity: Activity): GeckoRuntime {
            return sharedRuntime ?: synchronized(this) {
                sharedRuntime ?: GeckoRuntime.create(
                    activity.applicationContext,
                    GeckoRuntimeSettings.Builder()
                        .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
                        .build()
                ).also { sharedRuntime = it }
            }
        }
    }

    private val inAppHosts = setOf(
        "youtube.com",
        "m.youtube.com",
        "www.youtube.com",
        "youtu.be",
        "accounts.google.com",
        "accounts.youtube.com",
        "myaccount.google.com",
        "gds.google.com"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#0F0F0F"))
        }

        setupSystemBarInsets()

        geckoView = GeckoView(this).apply {
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            overScrollMode = View.OVER_SCROLL_NEVER
        }

        progressBar = ProgressBar(
            this,
            null,
            android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            visibility = View.GONE
            progressDrawable.setTint(Color.parseColor("#FF0033"))
        }

        val density = resources.displayMetrics.density
        val progressParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (2.5f * density).toInt(),
            Gravity.TOP
        )

        rootLayout.addView(
            geckoView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        rootLayout.addView(progressBar, progressParams)
        setupOfflineOverlay(density)
        setContentView(rootLayout)

        setupGecko()
        registerBackHandler()

        val initialUrl = extractTargetUrl(intent) ?: HOME_URL
        if (isNetworkAvailable()) {
            geckoSession.loadUri(initialUrl)
        } else {
            showOfflineOverlay(autoOpenSheet = true)
        }

        AppUpdater.showCreditDialog(this)
        AppUpdater.checkForUpdate(this, currentVersionCode = 4)
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun setupOfflineOverlay(d: Float) {
        offlineOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F0F0F"))
            visibility = View.GONE
        }

        // YouTube-style Downloads Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        }
        offlineBackBtn = TextView(this).apply {
            text = "←"
            setTextColor(Color.WHITE)
            textSize = 22f
            setPadding((4 * d).toInt(), 0, (12 * d).toInt(), 0)
            setOnClickListener { offlineOverlay.visibility = View.GONE }
        }
        topBar.addView(offlineBackBtn)

        val ytIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher)
        }
        topBar.addView(ytIcon, LinearLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt()))

        offlineHeaderTitle = TextView(this).apply {
            text = "Downloads"
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setPadding((8 * d).toInt(), 0, 0, 0)
        }
        topBar.addView(offlineHeaderTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val retryBg = GradientDrawable().apply {
            setColor(Color.parseColor("#272727"))
            cornerRadius = 18f * d
        }
        offlineHeaderAction = TextView(this).apply {
            text = "Retry"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            background = retryBg
            setPadding((14 * d).toInt(), (7 * d).toInt(), (14 * d).toInt(), (7 * d).toInt())
            setOnClickListener {
                offlineOverlay.visibility = View.GONE
                geckoSession.loadUri(currentUrl)
            }
        }
        topBar.addView(offlineHeaderAction)
        offlineOverlay.addView(topBar)

        offlineOverlay.addView(
            View(this).apply { setBackgroundColor(Color.parseColor("#222222")) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (1 * d).toInt())
        )

        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        offlineListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (20 * d).toInt())
        }
        scroll.addView(offlineListContainer)
        offlineOverlay.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        rootLayout.addView(
            offlineOverlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
    }

    private fun showOfflineOverlay(autoOpenSheet: Boolean, fromYouTab: Boolean = false, dark: Boolean = true) {
        offlineOpenedFromYouTab = fromYouTab
        offlineBackBtn.visibility = if (fromYouTab) View.VISIBLE else View.GONE
        offlineHeaderAction.visibility = if (fromYouTab) View.GONE else View.VISIBLE
        renderOfflineDownloadsList(dark)
        offlineOverlay.visibility = View.VISIBLE
    }

    private fun renderOfflineDownloadsList(dark: Boolean) {
        val d = resources.displayMetrics.density
        val bg = if (dark) Color.parseColor("#0F0F0F") else Color.WHITE
        val fg = if (dark) Color.parseColor("#F1F1F1") else Color.parseColor("#0F0F0F")
        val subFg = if (dark) Color.parseColor("#AAAAAA") else Color.parseColor("#606060")
        val thumbBgColor = if (dark) Color.parseColor("#212121") else Color.parseColor("#E5E5E5")

        offlineOverlay.setBackgroundColor(bg)
        offlineHeaderTitle.setTextColor(fg)
        offlineBackBtn.setTextColor(fg)

        offlineListContainer.removeAllViews()
        val videos = VideoDownloadManager.listOfflineVideos(this)
        if (videos.isEmpty()) {
            offlineListContainer.addView(TextView(this).apply {
                text = "No downloads yet\n\nVideos you download will appear here with thumbnails so you can watch them offline."
                setTextColor(subFg)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding((20 * d).toInt(), (80 * d).toInt(), (20 * d).toInt(), (20 * d).toInt())
            })
            return
        }

        videos.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(0, (8 * d).toInt(), 0, (10 * d).toInt())
                setOnClickListener {
                    startActivity(
                        Intent(this@MainActivity, OfflinePlayerActivity::class.java).apply {
                            putExtra(OfflinePlayerActivity.EXTRA_FILE_PATH, item.file.absolutePath)
                        }
                    )
                }
            }

            // 16:9 Rounded Thumbnail with Duration Badge
            val thumbFrame = FrameLayout(this)
            val thumbBg = GradientDrawable().apply {
                setColor(thumbBgColor)
                cornerRadius = 8f * d
            }
            val thumb = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = thumbBg
                clipToOutline = true
            }
            val thumbW = (156 * d).toInt()
            val thumbH = (88 * d).toInt()
            thumbFrame.addView(thumb, FrameLayout.LayoutParams(thumbW, thumbH))

            val durBg = GradientDrawable().apply {
                setColor(Color.argb(215, 0, 0, 0))
                cornerRadius = 4f * d
            }
            val durView = TextView(this).apply {
                setTextColor(Color.WHITE)
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                background = durBg
                visibility = View.GONE
                setPadding((5 * d).toInt(), (1 * d).toInt(), (5 * d).toInt(), (1 * d).toInt())
            }
            val durLp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).apply {
                setMargins(0, 0, (6 * d).toInt(), (6 * d).toInt())
            }
            thumbFrame.addView(durView, durLp)
            OfflineThumbnails.load(item.file, thumb, durView)
            card.addView(thumbFrame)

            // Title + Size/Format metadata
            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((12 * d).toInt(), (2 * d).toInt(), (4 * d).toInt(), 0)
            }
            infoCol.addView(TextView(this).apply {
                text = item.title
                setTextColor(fg)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            infoCol.addView(TextView(this).apply {
                text = "${item.sizeText}  •  Offline"
                setTextColor(subFg)
                textSize = 12f
                setPadding(0, (4 * d).toInt(), 0, 0)
            })
            card.addView(infoCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            // More / Delete button
            card.addView(TextView(this).apply {
                text = "⋮"
                setTextColor(subFg)
                textSize = 18f
                setPadding((10 * d).toInt(), (2 * d).toInt(), (4 * d).toInt(), (8 * d).toInt())
                setOnClickListener {
                    val (sheet, sheetContainer) = createYouTubeBottomSheet(dark)
                    sheetContainer.addView(TextView(this@MainActivity).apply {
                        text = item.title
                        setTextColor(fg)
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, 0, 0, (12 * d).toInt())
                    })
                    sheetContainer.addView(TextView(this@MainActivity).apply {
                        text = "🗑   Delete from downloads"
                        setTextColor(fg)
                        textSize = 15f
                        setPadding(0, (12 * d).toInt(), 0, (12 * d).toInt())
                        setOnClickListener {
                            item.file.delete()
                            sheet.dismiss()
                            renderOfflineDownloadsList(dark)
                        }
                    })
                    sheet.show()
                }
            })

            offlineListContainer.addView(card)
        }
    }

    private fun createYouTubeBottomSheet(dark: Boolean): Pair<Dialog, LinearLayout> {
        val d = resources.displayMetrics.density
        val sheetBgColor = if (dark) Color.parseColor("#212121") else Color.WHITE
        val sheetBg = GradientDrawable().apply {
            setColor(sheetBgColor)
            cornerRadii = floatArrayOf(16f * d, 16f * d, 16f * d, 16f * d, 0f, 0f, 0f, 0f)
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = sheetBg
            setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (20 * d).toInt())
        }

        // YouTube drag handle
        val handleBg = GradientDrawable().apply {
            setColor(if (dark) Color.argb(90, 255, 255, 255) else Color.argb(60, 0, 0, 0))
            cornerRadius = 2f * d
        }
        val handle = View(this).apply { background = handleBg }
        val handleLp = LinearLayout.LayoutParams((38 * d).toInt(), (4 * d).toInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, 0, 0, (14 * d).toInt())
        }
        container.addView(handle, handleLp)

        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(container)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                setGravity(Gravity.BOTTOM)
                setDimAmount(0.55f)
            }
        }
        return dialog to container
    }

    private fun openDownloadQualityPicker(dark: Boolean) {
        val d = resources.displayMetrics.density
        val fg = if (dark) Color.parseColor("#F1F1F1") else Color.parseColor("#0F0F0F")
        val subFg = if (dark) Color.parseColor("#AAAAAA") else Color.parseColor("#606060")
        val dividerColor = if (dark) Color.parseColor("#333333") else Color.parseColor("#E5E5E5")

        val (dialog, container) = createYouTubeBottomSheet(dark)

        val titleView = TextView(this).apply {
            text = "Download video"
            setTextColor(fg)
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, (12 * d).toInt())
        }
        container.addView(titleView)

        val spinner = ProgressBar(this).apply {
            indeterminateDrawable.setTint(Color.parseColor("#FF0033"))
        }
        val spinnerLp = LinearLayout.LayoutParams((32 * d).toInt(), (32 * d).toInt()).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setMargins(0, (18 * d).toInt(), 0, (18 * d).toInt())
        }
        container.addView(spinner, spinnerLp)

        val statusText = TextView(this).apply {
            text = "Loading available qualities..."
            setTextColor(subFg)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (16 * d).toInt())
        }
        container.addView(statusText)
        dialog.show()

        VideoDownloadManager.fetchOptions(
            videoUrl = currentUrl,
            onResult = { title, options ->
                if (isFinishing || isDestroyed || !dialog.isShowing) return@fetchOptions
                container.removeView(spinner)
                container.removeView(statusText)

                if (options.isEmpty()) {
                    titleView.text = "Unavailable"
                    container.addView(TextView(this).apply {
                        text = "No downloadable streams found for this video."
                        setTextColor(subFg)
                        textSize = 14f
                        setPadding(0, 0, 0, (14 * d).toInt())
                    })
                    return@fetchOptions
                }

                titleView.text = title
                titleView.maxLines = 2
                titleView.ellipsize = TextUtils.TruncateAt.END

                val scroll = ScrollView(this)
                val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                options.forEach { opt ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding((4 * d).toInt(), (13 * d).toInt(), (4 * d).toInt(), (13 * d).toInt())
                        setOnClickListener {
                            dialog.dismiss()
                            VideoDownloadManager.startDownload(this@MainActivity, title, opt)
                        }
                    }
                    row.addView(TextView(this).apply {
                        text = "⬇"
                        setTextColor(fg)
                        textSize = 16f
                        setPadding(0, 0, (16 * d).toInt(), 0)
                    })
                    row.addView(TextView(this).apply {
                        text = opt.label
                        setTextColor(fg)
                        textSize = 15f
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    list.addView(row)
                    list.addView(View(this).apply { setBackgroundColor(dividerColor) },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (0.7f * d).toInt()))
                }
                scroll.addView(list)
                container.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            },
            onError = { err ->
                if (isFinishing || isDestroyed || !dialog.isShowing) return@fetchOptions
                container.removeView(spinner)
                statusText.text = err
            }
        )
    }

    private fun openOfflineLibrary(dark: Boolean) {
        showOfflineOverlay(autoOpenSheet = false, fromYouTab = true, dark = dark)
    }

    private fun setupSystemBarInsets() {
        rootLayout.setOnApplyWindowInsetsListener { view, insets ->
            if (isFullscreen) {
                view.setPadding(0, 0, 0, 0)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            insets
        }
    }

    private fun attachExtensionMessageDelegate(ext: WebExtension) {
        ext.setMessageDelegate(object : WebExtension.MessageDelegate {
            override fun onMessage(
                nativeApp: String,
                message: Any,
                sender: WebExtension.MessageSender
            ): GeckoResult<Any>? {
                val json = message as? JSONObject
                val action = json?.optString("action")
                val dark = json?.optBoolean("dark", false) ?: false
                when (action) {
                    "download" -> runOnUiThread { openDownloadQualityPicker(dark) }
                    "offline" -> runOnUiThread { openOfflineLibrary(dark) }
                }
                return null
            }
        }, "youtubelite")
    }

    private fun setupGecko() {
        val runtime = getOrCreateRuntime(this)

        val existingExt = installedExtension
        if (existingExt == null) {
            runtime.webExtensionController.ensureBuiltIn(EXT_URI, EXT_ID).accept { ext ->
                if (ext != null) {
                    installedExtension = ext
                    attachExtensionMessageDelegate(ext)
                }
            }
        } else {
            attachExtensionMessageDelegate(existingExt)
        }

        geckoSession = GeckoSession()

        geckoSession.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onProgressChange(session: GeckoSession, progress: Int) {
                if (progress in 1..99 && !isInPictureInPictureMode) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = progress
                } else {
                    progressBar.visibility = View.GONE
                }
            }
        }

        geckoSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank()) {
                    currentTitle = title
                }
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                isFullscreen = fullScreen
                requestedOrientation = if (fullScreen) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
                setImmersiveMode(fullScreen)
                rootLayout.requestApplyInsets()
            }
        }

        geckoSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                canGoBackState = canGoBack
            }

            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean
            ) {
                if (!url.isNullOrBlank()) {
                    currentUrl = url
                }
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                val uri = Uri.parse(request.uri)
                val host = uri.host?.lowercase() ?: return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                if (inAppHosts.any { host == it || host.endsWith(".$it") }) {
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW ||
                    request.isDirectNavigation
                ) {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }

            override fun onLoadError(
                session: GeckoSession,
                uri: String?,
                error: WebRequestError
            ): GeckoResult<String>? {
                if (error.category == WebRequestError.ERROR_CATEGORY_NETWORK) {
                    runOnUiThread { showOfflineOverlay(autoOpenSheet = true) }
                }
                return GeckoResult.fromValue("data:text/html,<html><body style='background:#0f0f0f'></body></html>")
            }
        }

        geckoSession.open(runtime)
        geckoView.setSession(geckoSession)
    }

    private fun registerBackHandler() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { handleBackNavigation() }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback
            )
        }
    }

    private fun handleBackNavigation() {
        if (offlineOverlay.visibility == View.VISIBLE && offlineOpenedFromYouTab) {
            offlineOverlay.visibility = View.GONE
            return
        }
        if (isFullscreen) {
            geckoSession.exitFullScreen()
            return
        }
        if (canGoBackState) {
            geckoSession.goBack()
            return
        }
        finish()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        val url = extractTargetUrl(intent) ?: return
        geckoSession.loadUri(url)
    }

    private fun extractTargetUrl(intent: Intent?): String? {
        val data: Uri = intent?.data ?: return null
        val scheme = data.scheme?.lowercase() ?: return null
        return if (scheme == "http" || scheme == "https") data.toString() else null
    }

    private fun isWatchingVideo(): Boolean {
        return isFullscreen || currentUrl.contains("/watch") || currentUrl.contains("/shorts")
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (isWatchingVideo() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration?
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            progressBar.visibility = View.GONE
            rootLayout.setPadding(0, 0, 0, 0)
        } else {
            rootLayout.requestApplyInsets()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBackNavigation()
    }

    override fun onResume() {
        super.onResume()
        stopService(Intent(this, MediaPlaybackService::class.java))
    }

    override fun onStop() {
        super.onStop()
        if (!isFinishing && isWatchingVideo()) {
            val serviceIntent = Intent(this, MediaPlaybackService::class.java).apply {
                putExtra(MediaPlaybackService.EXTRA_TITLE, currentTitle)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        }
    }

    override fun onDestroy() {
        stopService(Intent(this, MediaPlaybackService::class.java))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        }
        geckoView.releaseSession()
        geckoSession.close()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun setImmersiveMode(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = window.insetsController ?: return
            if (enabled) {
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else {
                controller.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
        } else {
            window.decorView.systemUiVisibility = if (enabled) {
                (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
        }
    }
}
