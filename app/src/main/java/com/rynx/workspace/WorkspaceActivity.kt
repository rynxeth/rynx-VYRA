package com.rynx.workspace

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.webkit.WebResourceResponse
import android.content.res.ColorStateList
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.inputmethod.InputMethodManager
import android.webkit.WebStorage
import android.widget.ImageView
import android.widget.ScrollView
import java.io.File
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.media.MediaScannerConnection
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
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
import android.widget.Toast
import android.net.http.SslError
import android.webkit.PermissionRequest
import android.webkit.MimeTypeMap
import android.content.ContentValues
import android.provider.MediaStore
import android.print.PrintManager
import android.print.PrintDocumentAdapter
import android.print.PrintAttributes
import android.print.PageRange
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.os.CancellationSignal
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.io.OutputStream

abstract class WorkspaceActivity : Activity() {
    protected open val defaultWorkspaceId: Int = 1

    private var workspaceId: Int = 1
    private var workspaceName: String = "Workspace 1"
    private lateinit var address: EditText
    private lateinit var lock: ImageView
    private var errorView: View? = null
    private lateinit var progress: ProgressBar
    private lateinit var pageContainer: FrameLayout
    private lateinit var root: LinearLayout
    private lateinit var browserScreen: LinearLayout
    private lateinit var startScreen: ScrollView
    private var showingStart = true
    private class Tab(var url: String, var title: String = "", var web: WebView? = null, var used: Long = 0) {
        var state: Bundle? = null // back/forward history while the page is unloaded
        var opener: Tab? = null // the tab whose link opened this one
        var error: String? = null // why the last page load failed
        var errorUrl: String? = null
    }

    private val tabs = mutableListOf<Tab>()
    private var current = 0
    private var clock = 0L
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private val web: WebView? get() = tabs.getOrNull(current)?.web
    private val tabCounters = mutableListOf<TextView>()
    private val settings by lazy { Settings(this) }
    private val incognito get() = workspaceId == 0
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("workspace_$workspaceId", MODE_PRIVATE) }
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var filePickerActive = false
    private var pendingDownload: PendingDownload? = null
    private var permissionDone: (() -> Unit)? = null
    private var immersive = false
    private lateinit var toolbarView: View
    private var saving = 0
    /** Public sites the person agreed to open without HTTPS. Read from WebView's network thread too. */
    private val insecureHosts: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** HTTPS attempts in progress for http:// addresses: page to the original address. */
    private val upgrading = java.util.WeakHashMap<WebView, String>()
    private val privateSites = mutableMapOf<String, Boolean>() // Incognito choices stay in memory
    private val privatePermissions = mutableMapOf<String, Boolean>()
    private val mobileAgent by lazy { browserUserAgent(WebSettings.getDefaultUserAgent(this)) }
    private val popupWebViews = mutableSetOf<WebView>()
    @Volatile private var policy = UrlPolicy() // also read from WebView's network thread
    private var listening = false
    private val policyChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = applyPolicy()
    }

    private data class PendingDownload(
        val url: String,
        val userAgent: String?,
        val contentDisposition: String?,
        val mimeType: String?,
        val view: WebView,
        val gallery: Boolean = false, // save to Pictures instead of Downloads
        val name: String? = null // the name the page gave the file
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        workspaceId = intent.getIntExtra(EXTRA_WORKSPACE_ID, defaultWorkspaceId).coerceIn(0, Settings.MAX_HUBS)
        workspaceName = intent.getStringExtra(EXTRA_WORKSPACE_NAME) ?: "Workspace $workspaceId"
        policy = Managed.load(this)
        if (incognito && policy.incognitoOff) {
            Toast.makeText(this, "Incognito is turned off by your device policy", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val changes = IntentFilter(Intent.ACTION_APPLICATION_RESTRICTIONS_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(policyChanged, changes, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(policyChanged, changes)
        listening = true
        // Incognito starts empty, even if the last session was killed.
        if (incognito && savedInstanceState == null) clearData(quiet = true)
        val reset = HubData.resetMarker(this, workspaceId)
        if (reset.exists()) {
            prefs.edit().remove(KEY_LAST_URL).remove(KEY_TABS).remove(KEY_CURRENT).apply()
            reset.delete()
        }
        loadTabs()
        buildChrome()
        val link = if (savedInstanceState == null) intent.getStringExtra(EXTRA_URL) else null
        if (savedInstanceState?.getBoolean(KEY_SHOWING_START, true) == false && tabs.isNotEmpty()) showBrowser()
        else showStart()
        if (link != null) {
            // A Launchpad icon goes back to the tab already on that site instead of adding another.
            val open = if (!intent.getBooleanExtra(EXTRA_REUSE_TAB, false)) -1
            else tabs.indexOfFirst { hostOf(it.url) == hostOf(link) }
            if (open >= 0) selectTab(open) else newTab(clean(link))
        }
    }

    private fun hostOf(url: String) = Uri.parse(url).host.orEmpty().lowercase()

    /** Plain HTTP that may load as it is: local addresses, and sites the person accepted. */
    private fun httpAllowed(url: String) = BrowserUrl.isLocalHttp(url) ||
        (url.startsWith("http://", true) && hostOf(url) in insecureHosts)

    /** Public http:// is tried over HTTPS first. */
    private fun load(view: WebView, url: String) {
        upgrading.remove(view) // a new address replaces any attempt still waiting
        if (!BrowserUrl.isPublicHttp(url) || httpAllowed(url)) view.loadUrl(url)
        else upgrade(view, url)
    }

    private fun upgrade(view: WebView, url: String) {
        upgrading[view] = url
        view.loadUrl("https://" + url.substring(7))
    }

    private fun askInsecure(view: WebView, url: String) {
        val host = hostOf(url)
        modal("Connection is not secure", "Continue",
            "$host does not support HTTPS. Others on the network could read or change what you send and see.",
            danger = true) {
            if (view.parent == null) return@modal
            insecureHosts.add(host)
            view.loadUrl(url)
        }
    }

    /** True when the failed HTTPS load was our own upgrade, so the person is asked instead. */
    private fun upgradeFailed(view: WebView, failed: String): Boolean {
        if (!failed.startsWith("https://", true)) return false
        val original = upgrading.remove(view) ?: return false
        askInsecure(view, original)
        return true
    }

    private fun clean(url: String) =
        policy.safeSearch(if (settings.flag(Settings.TRACKING, true)) Tracking.strip(url) else url)

    /**
     * Shows the blocked page when the policy forbids [url]. The view's tag holds the blocked
     * address, which also stops the blocked page from being loaded over and over.
     */
    private fun guard(view: WebView, url: String): Boolean {
        if (!url.startsWith("http")) return false
        if (!policy.blocks(url)) {
            view.tag = null
            return false
        }
        if (view.tag != url) {
            view.tag = url
            view.stopLoading()
            view.post {
                if (view.tag == url) view.loadDataWithBaseURL(url, blockedPage(url), "text/html", "utf-8", url)
            }
        }
        return true
    }

    private fun blockedPage(url: String): String {
        val host = TextUtils.htmlEncode(Uri.parse(url).host.orEmpty())
        fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)
        return "<meta name=viewport content='width=device-width,initial-scale=1'>" +
            "<body style='margin:0;padding:96px 28px;font-family:sans-serif;text-align:center;" +
            "background:${hex(BG)};color:${hex(TEXT)}'><h2>This site is blocked</h2>" +
            "<p style='color:${hex(MUTED)}'>$host is not allowed by your device policy.</p></body>"
    }

    /** Replaces frames and pages the policy forbids before they reach the network. */
    private fun blockedResponse(request: WebResourceRequest): WebResourceResponse? {
        val page = request.isForMainFrame || request.requestHeaders["Accept"]?.startsWith("text/html") == true
        val url = request.url.toString()
        // A public http:// page must not load before the person agrees. Files inside pages are
        // covered by MIXED_CONTENT_NEVER_ALLOW on secure pages.
        if (request.isForMainFrame && BrowserUrl.isPublicHttp(url) && !httpAllowed(url))
            return WebResourceResponse("text/plain", "utf-8", "".byteInputStream())
        if (!page || !policy.blocks(url)) return null
        return WebResourceResponse("text/html", "utf-8", blockedPage(url).byteInputStream())
    }

    /** Applies new rules to pages that are already open, and reopens ones no longer blocked. */
    private fun applyPolicy() {
        policy = Managed.load(this)
        if (incognito && policy.incognitoOff) {
            finish()
            return
        }
        (tabs.mapNotNull { it.web } + popupWebViews).forEach { view ->
            val blocked = view.tag as? String
            if (blocked == null) view.url?.let { guard(view, it) }
            else if (!policy.blocks(blocked)) {
                view.tag = null
                view.loadUrl(blocked)
            }
        }
    }

    /** A link sent to this hub while it was already open; loaded once the hub is back on screen. */
    private var pendingLink: String? = null

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_URL)?.let { pendingLink = it }
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(releaseLater)
        // The timer above pauses while the phone sleeps, so the real time away is checked as well.
        if (stoppedAt != 0L && SystemClock.elapsedRealtime() - stoppedAt >= KEEP_PAGES_MS && canRelease()) releaseBrowser()
        stoppedAt = 0L
        if (!filePickerActive && !showingStart && !isFinishing) createBrowserIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        if (listening) applyPolicy()
        (listOfNotNull(web) + popupWebViews).forEach { applySite(it, it.url) }
        web?.onResume()
        pendingLink?.let {
            pendingLink = null
            if (!isFinishing) {
                // The hub came forward over whatever it had open. Clear that before showing the link.
                if (filePickerActive) finishActivity(REQUEST_FILE_PICKER)
                dismissSheets()
                exitFullscreen()
                newTab(clean(it))
            }
        }
    }

    override fun onPause() {
        saveCurrentPage()
        CookieManager.getInstance().flush()
        web?.onPause()
        super.onPause()
    }

    override fun onStop() {
        saveCurrentPage()
        // Android may end the process at any time from here on, so the tabs are stored now.
        if (tabs.isNotEmpty()) saveTabs()
        stoppedAt = SystemClock.elapsedRealtime()
        if (isFinishing) {
            if (canRelease()) releaseBrowser()
        } else {
            // The page stays loaded, but recorded media should not keep playing. Live calls are left running.
            (tabs.mapNotNull { it.web } + popupWebViews).forEach { it.evaluateJavascript(PAUSE_MEDIA, null) }
            if (canRelease()) exitFullscreen()
            handler.postDelayed(releaseLater, KEEP_PAGES_MS)
        }
        super.onStop()
    }

    /** When the hub left the screen; 0 while it is showing. */
    private var stoppedAt = 0L

    /** Frees the pages' memory once the hub has been away for [KEEP_PAGES_MS]. */
    private val releaseLater = object : Runnable {
        override fun run() {
            if (canRelease()) releaseBrowser() else handler.postDelayed(this, KEEP_PAGES_MS)
        }
    }

    /** A sign-in (for example while you fetch an OTP), a file picker, a save or a print still needs the page. */
    private fun canRelease() = !filePickerActive && !isSigningIn() && saving == 0 && !printing

    /** The print screen still reads the page, so it must stay alive until Android calls onFinish. */
    private var printing = false

    private inner class TrackedPrint(private val page: PrintDocumentAdapter) : PrintDocumentAdapter() {
        override fun onStart() = page.onStart()

        override fun onLayout(
            old: PrintAttributes?, new: PrintAttributes?, cancel: CancellationSignal?,
            callback: PrintDocumentAdapter.LayoutResultCallback?, extras: Bundle?
        ) = page.onLayout(old, new, cancel, callback, extras)

        override fun onWrite(
            pages: Array<out PageRange>?, file: ParcelFileDescriptor?, cancel: CancellationSignal?,
            callback: PrintDocumentAdapter.WriteResultCallback?
        ) = page.onWrite(pages, file, cancel, callback)

        override fun onFinish() {
            page.onFinish()
            printing = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        saveCurrentPage()
        outState.putBoolean(KEY_SHOWING_START, showingStart)
        super.onSaveInstanceState(outState)
    }

    private val closed = mutableListOf<String>()
    private var findBar: View? = null
    private var suggestions: android.widget.ListPopupWindow? = null
    private var pendingWords: Runnable? = null

    private fun reopenTab() { closed.removeLastOrNull()?.let { newTab(it) } }

    private fun remember(view: WebView, url: String) {
        if (incognito || !url.startsWith("http") || view.tag == url) return
        Library.add(this, Library.history(workspaceId), Page(view.title.orEmpty().ifEmpty { url }, url))
    }

    private fun askLogin(view: WebView, handler: android.webkit.HttpAuthHandler, host: String) {
        val user = field("Username")
        val pass = field("Password").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        var sent = false
        modal("Sign in", "Sign in", "$host asks for a username and password", listOf(user, pass)) {
            sent = true
            handler.proceed(user.text.toString(), pass.text.toString())
        }.setOnDismissListener { view.post { if (!sent) handler.cancel() } }
    }

    private fun closeFind() {
        findBar?.let { browserScreen.removeView(it) }
        findBar = null
        web?.clearMatches()
    }

    private fun findInPage() {
        closeFind()
        val page = popupWebViews.lastOrNull() ?: web ?: return
        val count = label("", 12f, MUTED)
        val input = field("Find in page").apply { background = null; setPadding(px(10), 0, px(6), 0) }
        page.setFindListener { active, total, _ -> count.text = if (input.text.isEmpty()) "" else "${if (total == 0) 0 else active + 1} / $total" }
        input.addTextChangedListener(watch { page.findAllAsync(it) })
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = panel(SURFACE, 24)
            setPadding(px(14), px(2), px(4), px(2))
        }
        bar.addView(glyph(R.drawable.ic_search, MUTED, 18))
        bar.addView(input, LinearLayout.LayoutParams(0, px(44), 1f))
        bar.addView(count)
        fun tool(icon: Int, name: String, run: () -> Unit) =
            bar.addView(glyph(icon, TEXT, 40, 10).apply { contentDescription = name; setOnClickListener { run() } })
        tool(R.drawable.ic_up, "Previous") { page.findNext(false) }
        tool(R.drawable.ic_down, "Next") { page.findNext(true) }
        tool(R.drawable.ic_close, "Close") { closeFind() }
        findBar = bar
        browserScreen.addView(bar, 0)
        input.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(input, 0)
    }

    private fun watch(changed: (String) -> Unit) = object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = changed(s?.toString().orEmpty())
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }

    /** Asks the search engine for [words], after a short pause in typing. */
    private fun fetchWords(query: String, show: (List<String>) -> Unit) {
        if (incognito || !settings.flag(Settings.SUGGEST, true)) return
        val url = SearchSuggest.url(settings.string(Settings.SEARCH, "Google"), query, policy.forceSafeSearch) ?: return
        if (policy.blocks(url)) return
        val task = Runnable {
            Thread {
                val words = runCatching {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.connectTimeout = 4000
                    c.readTimeout = 4000
                    c.instanceFollowRedirects = false
                    try {
                        check(c.responseCode == 200)
                        val encoding = c.contentType?.substringAfter("charset=", "")?.substringBefore(';')
                            ?.trim().orEmpty().ifEmpty { "UTF-8" }
                        val list = JSONArray(c.inputStream.reader(charset(encoding)).readText()).getJSONArray(1)
                        List(minOf(list.length(), 5)) { list.getString(it) }
                    } finally {
                        c.disconnect()
                    }
                }.getOrDefault(emptyList())
                if (words.isNotEmpty()) handler.post { show(words) }
            }.start()
        }
        pendingWords = task
        handler.postDelayed(task, 200)
    }

    private fun suggest(view: EditText, typed: String) {
        pendingWords?.let(handler::removeCallbacks)
        suggestions?.dismiss()
        val query = typed.trim()
        if (!view.hasFocus() || query.isEmpty()) return
        val pages = (Library.read(this, Library.BOOKMARKS) +
            (if (incognito) emptyList() else Library.read(this, Library.history(workspaceId))) +
            shortcuts().map { Page(it.first, it.second) })
            .filter { it.url != query && (it.url.contains(query, true) || it.title.contains(query, true)) }
            .distinctBy { it.url }.take(5)
        val words = mutableListOf<String>()
        val adapter = suggestionAdapter(pages, words, query)
        val popup = android.widget.ListPopupWindow(this).apply {
            anchorView = view
            inputMethodMode = android.widget.ListPopupWindow.INPUT_METHOD_NEEDED
            setAdapter(adapter)
            setBackgroundDrawable(panel(SURFACE, 18))
            verticalOffset = px(6)
            setOnItemClickListener { _, _, i, _ ->
                dismiss()
                view.clearFocus()
                val page = pages.getOrNull(i)
                val word = words.getOrNull(i - pages.size)
                when {
                    page != null -> navigate(page.url)
                    // A suggestion such as "node.js" is a search, not an address.
                    word != null -> { hideKeyboard(); openPage(settings.searchPrefix() + Uri.encode(word)) }
                    else -> navigate(query)
                }
            }
            show()
        }
        suggestions = popup
        fetchWords(query) { found ->
            if (suggestions !== popup || !popup.isShowing || view.text.toString().trim() != query) return@fetchWords
            words.addAll(found)
            adapter.notifyDataSetChanged()
            popup.show() // resizes to the new rows
        }
    }

    private fun showList(title: String, name: String) {
        val saved = name == Library.BOOKMARKS
        pageList(title, Library.read(this, name), if (saved) R.drawable.ic_bookmark else R.drawable.ic_history,
            { newTab(it) }, { Library.remove(this, name, it) }, if (saved) null else ({ Library.clear(this, name) }))
    }

    private fun buildChrome() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(screenColor())
            isFocusableInTouchMode = true
        }
        applyInsets(root) { showingStart || settings.string(Settings.TOOLBAR, "Top") == "Top" }

        browserScreen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        // One slim bar holds everything, so the page gets the rest of the screen.
        val toolbar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(2), px(4), px(2), px(4))
        }
        address = urlField("Search or type URL").apply {
            textSize = 14f
            setPadding(px(4), 0, px(12), 0)
        }
        lock = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(px(9), px(10), px(3), px(10))
            contentDescription = "Site information"
            setOnClickListener { siteInfo() }
        }
        val addressBox = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = panel(SURFACE, 19)
            addView(lock, LinearLayout.LayoutParams(px(30), -1))
            addView(address, LinearLayout.LayoutParams(0, -1, 1f))
        }
        updateLock(null)
        fun add(button: View) = toolbar.addView(button, LinearLayout.LayoutParams(px(40), px(40)))
        add(iconButton(R.drawable.ic_back, "Back") { onBackPressed() }.apply {
            setOnLongClickListener { showHistory(); true }
        })
        add(iconButton(R.drawable.ic_home, "Hub Home") { showStart() })
        toolbar.addView(addressBox, LinearLayout.LayoutParams(0, px(38), 1f))
        add(iconButton(R.drawable.ic_reload, "Reload") { reloadPage() })
        add(tabsButton())
        add(iconButton(R.drawable.ic_more, "Menu") { menu() })

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.INVISIBLE
            progressTintList = ColorStateList.valueOf(ACCENT)
        }
        pageContainer = FrameLayout(this)
        browserScreen.addView(pageContainer, LinearLayout.LayoutParams(-1, 0, 1f))
        val atTop = settings.string(Settings.TOOLBAR, "Top") == "Top"
        browserScreen.addView(progress, if (atTop) 0 else 1, LinearLayout.LayoutParams(-1, px(2)))
        browserScreen.addView(toolbar, if (atTop) 0 else 2)
        toolbarView = toolbar

        startScreen = ScrollView(this).apply { setBackgroundColor(screenColor()) }
        val screens = FrameLayout(this)
        screens.addView(startScreen, FrameLayout.LayoutParams(-1, -1))
        screens.addView(browserScreen, FrameLayout.LayoutParams(-1, -1))
        browserScreen.visibility = View.GONE
        root.addView(screens, LinearLayout.LayoutParams(-1, -1))
        setContentView(root)
        updateTabCount()
    }

    private fun reloadPage() {
        val popup = popupWebViews.lastOrNull()
        if (popup != null) return popup.reload()
        val tab = tabs.getOrNull(current) ?: return
        val view = tab.web ?: return
        val failed = tab.errorUrl.takeIf { tab.error != null } ?: return view.reload()
        // A rejected certificate never replaced the old page, so reload() would reload that one.
        tab.error = null
        refreshError()
        load(view, failed)
    }

    /** After a rejected certificate the old page is still underneath: Back only has to uncover it. */
    private fun uncoverPage(): Boolean {
        val tab = tabs.getOrNull(current) ?: return false
        val old = tab.web?.url
        if (showingStart || tab.error == null || old.isNullOrEmpty() || old == tab.errorUrl) return false
        tab.error = null
        tab.url = old
        refreshError()
        showAddress(old)
        updateLock(old)
        return true
    }

    private fun tabsButton(): View {
        val count = label("0", 10f, bold = true).apply {
            // Sized in dp so a large system font cannot push it out of the icon.
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10f)
            includeFontPadding = false
            gravity = Gravity.CENTER
            // Centre of the front card in ic_tabs.
            translationX = -px(2).toFloat()
            translationY = px(2).toFloat()
        }
        tabCounters.add(count)
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_tabs)
            imageTintList = ColorStateList.valueOf(TEXT)
        }
        return FrameLayout(this).apply {
            contentDescription = "Tabs"
            background = RippleDrawable(
                ColorStateList.valueOf(RIPPLE), null,
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            )
            addView(icon, FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER))
            addView(count, FrameLayout.LayoutParams(px(16), px(16), Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(px(44), px(44))
            pressable()
            setOnClickListener { showTabs() }
        }
    }

    private fun updateTabCount() = tabCounters.forEach { it.text = tabs.size.toString() }

    private fun urlField(hintText: String) = EditText(this).apply {
        setSingleLine(true)
        textSize = 15f
        setTextColor(TEXT)
        setHintTextColor(MUTED)
        hint = hintText
        background = null
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_GO
        setSelectAllOnFocus(true)
        val box = this
        addTextChangedListener(watch { suggest(box, it) })
        setOnFocusChangeListener { _, focused -> if (!focused) suggestions?.dismiss() }
        setOnEditorActionListener { view, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                suggestions?.dismiss()
                navigate(view.text.toString())
                true
            } else false
        }
    }

    private fun showStart() {
        closeFind()
        setFullPage(false)
        closeAllPopups()
        saveCurrentPage()
        pausePage()
        showingStart = true
        root.setBackgroundColor(screenColor())
        barColor(screenColor())
        showWallpaper()
        root.requestApplyInsets()
        hideKeyboard()
        if (tabCounters.size > 1) tabCounters.subList(1, tabCounters.size).clear()
        startScreen.removeAllViews()
        startScreen.addView(buildStart())
        updateTabCount()
        fadeTo(startScreen, browserScreen)
    }

    private fun showBrowser() {
        showingStart = false
        web?.onResume()
        root.setBackgroundColor(BG) // plain bars around web pages, not wallpaper
        barColor(BG)
        // No wallpaper behind a web page at all, so no strip of it can show at any edge.
        window.setBackgroundDrawable(ColorDrawable(BG))
        root.requestApplyInsets()
        hideKeyboard()
        fadeTo(browserScreen, startScreen)
    }

    /**
     * The status bar's own colour below Android 15. The navigation bar stays clear: any colour
     * there is painted over the bottom of the page as a strip under the gesture handle.
     */
    private fun barColor(color: Int) {
        window.statusBarColor = color
    }

    private fun fadeTo(show: View, hide: View) {
        show.animate().cancel()
        hide.animate().cancel()
        if (show.visibility == View.VISIBLE && hide.visibility != View.VISIBLE) {
            show.alpha = 1f
            return
        }
        show.alpha = 0f
        show.visibility = View.VISIBLE
        show.bringToFront()
        show.animate().alpha(1f).setDuration(160).withEndAction { hide.visibility = View.GONE }.start()
    }

    private fun hideKeyboard() {
        root.requestFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun buildStart(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(8), px(16), px(32))
        }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(iconButton(R.drawable.ic_back, "All Hubs") { finish() })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(tabsButton())
        top.addView(iconButton(R.drawable.ic_more, "Menu") { menu() })
        page.addView(top)

        page.addView(hubHeader(), LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = px(32)
            bottomMargin = px(24)
        })

        val search = urlField("Search or type URL").apply {
            background = panel(SURFACE, 28)
            elevation = px(3).toFloat()
            setPadding(px(22), 0, px(22), 0)
        }
        page.addView(search, LinearLayout.LayoutParams(-1, px(56)).apply { bottomMargin = px(28) })

        val tiles = mutableListOf<View>()
        shortcuts().forEachIndexed { index, (name, url) ->
            tiles.add(tile(siteTile(name, url), name).apply {
                setOnClickListener { openPage(url) }
                setOnLongClickListener { shortcutMenu(index, name, url); true }
            })
        }
        tiles.add(tile(plainTile(R.drawable.ic_download), "Downloads").apply {
            setOnClickListener { openDownloads() }
        })
        tiles.add(tile(plainTile(R.drawable.ic_add), "Add").apply { setOnClickListener { addShortcut() } })
        tiles.chunked(4).forEach { group ->
            val row = LinearLayout(this)
            group.forEach { row.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
            repeat(4 - group.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            page.addView(row)
        }
        return page
    }

    /** Logo and name straight on the wallpaper, without a box around them. */
    private fun hubHeader() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val logo = hubLogo(workspaceId)
        val mark = if (logo != null) logoView(logo)
        else label(workspaceName.take(1).uppercase(), 44f, hubColor(settings, workspaceId), bold = true)
            .apply { gravity = Gravity.CENTER }
        addView(mark, LinearLayout.LayoutParams(px(88), px(88)))
        addView(label(workspaceName, 22f).apply {
            typeface = resources.getFont(R.font.app_bold)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, px(10), 0, 0)
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun tile(icon: View, name: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, px(10), 0, px(10))
        pressable()
        addView(icon, LinearLayout.LayoutParams(px(56), px(56)))
        addView(label(name, 12f, MUTED).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(px(2), px(8), px(2), 0)
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun plainTile(icon: Int) = ImageView(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        imageTintList = ColorStateList.valueOf(TEXT)
        background = panel(SURFACE, 18)
    }

    private fun shortcuts(): List<Pair<String, String>> {
        val raw = prefs.getString(KEY_SHORTCUTS, null) ?: return listOf(
            "Google" to HOME_URL, "Gmail" to "https://mail.google.com/",
            "YouTube" to "https://m.youtube.com/", "Drive" to "https://drive.google.com/",
            "Photos" to "https://photos.google.com/", "Maps" to "https://maps.google.com/",
            "GitHub" to "https://github.com/"
        )
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { array.getJSONObject(it).let { o -> o.getString("n") to o.getString("u") } }
        }.getOrDefault(emptyList())
    }

    private fun saveShortcuts(list: List<Pair<String, String>>) {
        val array = JSONArray()
        list.forEach { (name, url) -> array.put(JSONObject().put("n", name).put("u", url)) }
        prefs.edit().putString(KEY_SHORTCUTS, array.toString()).apply()
        // Refresh the start page only if it is showing; adding from a web page must not leave it.
        if (showingStart) showStart()
    }

    private fun addShortcut() {
        val name = field("Name")
        val link = field("Address, e.g. example.com").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        modal("Add shortcut", "Add", fields = listOf(name, link)) {
            val url = BrowserUrl.fromAddressBar(link.text.toString())
            if (url == null) Toast.makeText(this, "Enter a valid address", Toast.LENGTH_SHORT).show()
            else {
                val title = name.text.toString().trim().ifEmpty { Uri.parse(url).host.orEmpty() }
                saveShortcuts(shortcuts() + (title to url))
            }
        }
    }

    private fun shortcutMenu(index: Int, name: String, url: String) = sheet(name, listOf(
        Action(R.drawable.ic_add, "Open in new tab") { newTab(url) },
        Action(R.drawable.ic_share, "Share link") { share(url) },
        Action(R.drawable.ic_copy, "Copy link") { copy(url) },
        Action(R.drawable.ic_delete, "Remove shortcut", DANGER) {
            saveShortcuts(shortcuts().filterIndexed { i, _ -> i != index })
        }
    ))

    private fun share(url: String?) {
        if (url == null) return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, clean(url))
        startActivity(Intent.createChooser(send, "Share link"))
    }

    private fun copy(url: String?) {
        if (url == null) return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("link", clean(url)))
        Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
    }

    private fun loadTabs() {
        runCatching {
            val array = JSONArray(prefs.getString(KEY_TABS, "[]"))
            repeat(array.length()) {
                val o = array.getJSONObject(it)
                tabs.add(Tab(o.getString("u"), o.optString("t")))
            }
        }
        current = prefs.getInt(KEY_CURRENT, 0).coerceIn(0, maxOf(0, tabs.size - 1))
    }

    private fun saveTabs() {
        if (incognito) return
        val array = JSONArray()
        tabs.forEach { array.put(JSONObject().put("u", safeUrl(it.url) ?: HOME_URL).put("t", it.title)) }
        prefs.edit().putString(KEY_TABS, array.toString()).putInt(KEY_CURRENT, current).apply()
    }

    private fun showTabs() {
        val actions = tabs.mapIndexed { index, tab ->
            Action(
                R.drawable.ic_open,
                tab.title.ifEmpty { tab.url.removePrefix("https://") },
                if (index == current) ACCENT else TEXT,
                close = { closeTab(index) }
            ) { selectTab(index) }
        } + Action(R.drawable.ic_add, "New tab") { newTab(HOME_URL) }
        val undo = if (closed.isEmpty()) emptyList() else listOf(Action(R.drawable.ic_restore, "Reopen closed tab") { reopenTab() })
        sheet("Tabs in $workspaceName", actions + undo)
    }

    private fun newTab(url: String) {
        closeFind()
        closeAllPopups()
        pausePage()
        web?.visibility = View.GONE
        tabs.add(Tab(url))
        current = tabs.lastIndex
        showBrowser()
        createBrowserIfNeeded()
        address.setText(url)
        updateLock(url)
        refreshError()
        updateTabCount()
        saveTabs()
    }

    private fun openInBackground(url: String) {
        tabs.add(Tab(url))
        updateTabCount()
        saveTabs()
        toast("Opened in background")
    }

    /** A link that asked for a new window becomes a real tab, still linked to the page that opened it. */
    private fun openChildTab(url: String, message: android.os.Message): Boolean {
        val transport = message.obj as? WebView.WebViewTransport ?: return false
        val parent = tabs.getOrNull(current)
        closeFind()
        closeAllPopups()
        pausePage()
        web?.visibility = View.GONE
        val tab = Tab(url).apply { opener = parent }
        tabs.add(tab)
        current = tabs.lastIndex
        showBrowser()
        transport.webView = buildBrowser(tab)
        message.sendToTarget()
        address.setText(url)
        updateLock(url)
        refreshError()
        trimTabs()
        updateTabCount()
        saveTabs()
        return true
    }

    /** Closes a tab opened by a link and goes back to the page it came from. */
    private fun returnToOpener(tab: Tab): Boolean {
        val parent = tab.opener ?: return false
        val index = tabs.indexOf(tab)
        if (index < 0 || parent !in tabs) return false
        closeTab(index, parent)
        return true
    }

    /** For a tab that closes itself. One in the background must not move the person. */
    private fun dismissTab(tab: Tab) {
        val index = tabs.indexOf(tab)
        if (index < 0) return
        if (!showingStart && index == current && returnToOpener(tab)) return
        closeTab(index, tabs.getOrNull(current)?.takeIf { it !== tab })
    }

    /** A link's new tab that only started a download or another app has nothing to show. */
    private fun dropEmptyTab(view: WebView) {
        handler.post {
            val tab = tabs.firstOrNull { it.web === view } ?: return@post
            if (tab.opener != null && view.copyBackForwardList().size == 0) {
                val kept = closed.size
                dismissTab(tab)
                while (closed.size > kept) closed.removeAt(closed.lastIndex)
            }
        }
    }

    private fun selectTab(index: Int) {
        closeFind()
        closeAllPopups()
        if (index != current) pausePage()
        web?.visibility = View.GONE
        current = index
        showBrowser()
        createBrowserIfNeeded()
        web?.visibility = View.VISIBLE
        web?.onResume()
        tabs[current].used = ++clock
        address.setText(tabs[current].url)
        updateLock(tabs[current].url)
        refreshError()
        progress.visibility = View.INVISIBLE
        saveTabs()
    }

    private fun closeTab(index: Int, next: Tab? = null) {
        closeAllPopups()
        closeFind()
        if (tabs[index].url.isNotEmpty()) closed.add(tabs[index].url)
        destroyWeb(tabs[index])
        tabs.removeAt(index)
        if (index < current) current--
        current = current.coerceIn(0, maxOf(0, tabs.size - 1))
        if (next != null) current = tabs.indexOf(next).coerceAtLeast(0)
        updateTabCount()
        saveTabs()
        refreshError()
        if (tabs.isEmpty()) showStart() else if (!showingStart) selectTab(current)
    }

    /** At most three live pages per hub, to keep memory low. */
    private fun trimTabs() {
        tabs.filter { it.web != null && it !== tabs.getOrNull(current) }
            .sortedByDescending { it.used }
            .drop(2)
            .forEach(::destroyWeb)
    }

    private fun openDownloads() = startActivity(Intent(this, DownloadsActivity::class.java))

    private fun openPage(raw: String) {
        val url = clean(raw)
        closeAllPopups()
        if (tabs.isEmpty()) {
            newTab(url)
            return
        }
        tabs[current].url = url
        tabs[current].state = null
        web?.let { applySite(it, url) }
        showBrowser()
        address.setText(url)
        updateLock(url)
        tabs[current].error = null
        refreshError()
        val existing = web
        if (existing == null) createBrowserIfNeeded() else {
            existing.visibility = View.VISIBLE
            load(existing, url)
        }
    }

    private fun menu() {
        val quick = mutableListOf<Action>()
        val actions = mutableListOf<Action>()
        val page = if (showingStart) null else popupWebViews.lastOrNull() ?: web
        if (page != null) {
            if (page.canGoForward()) quick.add(Action(R.drawable.ic_forward, "Forward") { page.goForward() })
            quick.add(Action(R.drawable.ic_add, "New tab") { newTab(HOME_URL) })
            quick.add(Action(R.drawable.ic_share, "Share") { share(page.url) })
            quick.add(Action(R.drawable.ic_copy, "Copy link") { copy(page.url) })
            actions.add(Action(R.drawable.ic_tune, "Site settings") { siteMenu() })
            actions.add(Action(R.drawable.ic_fullscreen, "Full screen") {
                setFullPage(true)
                toast("Press Back to exit full screen")
            })
            if (page.settings.javaScriptEnabled) actions.add(Action(R.drawable.ic_reader, "Reader mode") {
                page.evaluateJavascript(READER, null)
                toast("Reload to leave reader mode")
            })
            actions.add(Action(R.drawable.ic_print, "Print or save as PDF") {
                val name = page.title ?: "page"
                val adapter = TrackedPrint(page.createPrintDocumentAdapter(name))
                printing = true
                runCatching { getSystemService(PrintManager::class.java).print(name, adapter, null) }
                    .onFailure { printing = false; toast("Could not open the print screen") }
            })
            actions.add(Action(R.drawable.ic_home, "Add to Hub Home") {
                // The full address is kept: without the query, a saved video or search would not reopen.
                page.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let(::clean)?.let { url ->
                    val title = page.title?.take(20).orEmpty().ifEmpty { Uri.parse(url).host.orEmpty() }
                    saveShortcuts(shortcuts() + (title to url))
                    toast("Added to $workspaceName")
                }
            })
        }
        if (page != null) {
            actions.add(Action(R.drawable.ic_find, "Find in page") { findInPage() })
            actions.add(Action(R.drawable.ic_bookmark_add, "Bookmark this page") {
                page.url?.let { Library.add(this, Library.BOOKMARKS, Page(page.title.orEmpty().ifEmpty { it }, it)); toast("Bookmarked") }
            })
        }
        actions.add(Action(R.drawable.ic_bookmark, "Bookmarks") { showList("Bookmarks", Library.BOOKMARKS) })
        if (!incognito) actions.add(Action(R.drawable.ic_history, "History") { showList("History", Library.history(workspaceId)) })
        if (closed.isNotEmpty()) actions.add(Action(R.drawable.ic_restore, "Reopen closed tab") { reopenTab() })
        actions.add(Action(R.drawable.ic_download, "Downloads") { openDownloads() })
        actions.add(Action(R.drawable.ic_open, "All Hubs") { finish() })
        actions.add(Action(R.drawable.ic_delete, "Sign out and clear data", DANGER) {
            modal("Clear $workspaceName?", "Clear", "This removes its logins, cookies and site data.", danger = true) {
                closeAllPopups()
                releaseBrowser()
                clearData()
                showStart()
            }
        })
        menuSheet(workspaceName, quick, actions)
    }

    /** Runs inside this hub's process, so only this hub's data is touched. Used for Incognito and the hub's own menu. */
    private fun clearData(quiet: Boolean = false) {
        CookieManager.getInstance().removeAllCookies(null)
        HubUser.forget(this, workspaceId)
        CookieManager.getInstance().flush()
        val temp = WebView(this)
        temp.clearCache(true)
        temp.destroy()
        WebStorage.getInstance().deleteAllData()
        prefs.edit().remove(KEY_LAST_URL).remove(KEY_TABS).remove(KEY_CURRENT).apply()
        Library.clear(this, Library.history(workspaceId))
        closed.clear()
        tabs.clear()
        current = 0
        insecureHosts.clear()
        upgrading.clear()
        privatePermissions.clear()
        if (!incognito) settings.removePrefix(SiteRules.permissionPrefix(workspaceId))
        File(filesDir, "last_$workspaceId").delete()
        if (!quiet) Toast.makeText(this, "$workspaceName cleared", Toast.LENGTH_SHORT).show()
    }

    private fun createBrowserIfNeeded() {
        if (web != null || isFinishing || isDestroyed) return
        val tab = tabs.getOrNull(current) ?: return

        val browser = buildBrowser(tab)
        // Restores back/forward history; falls back to the address alone.
        if (tab.state?.let { browser.restoreState(it) } == null) load(browser, tab.url)
        tab.state = null
        trimTabs()
    }

    /** A configured, attached WebView for [tab]. Nothing is loaded yet. */
    private fun buildBrowser(tab: Tab): WebView {
        val browser = PullWebView(this)
        browser.onPull = ::showPull
        tab.web = browser
        tab.used = ++clock
        browser.setBackgroundColor(BG) // turns white once the page paints, so no flash
        browser.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadsImagesAutomatically = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = true
            setGeolocationEnabled(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
        }

        applySite(browser, tab.url)
        CookieManager.getInstance().setAcceptCookie(true)

        browser.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme?.equals("https", true) == true || httpAllowed(uri.toString()) ||
                    (!request.isForMainFrame && uri.scheme?.equals("http", true) == true)) {
                    val cleaned = clean(uri.toString())
                    if (request.isForMainFrame && !request.isRedirect) upgrading.remove(view)
                    if (request.isForMainFrame) { if (guard(view, cleaned)) return true; applySite(view, cleaned) }
                    else if (policy.blocks(cleaned)) return true
                    if (cleaned == uri.toString() || !request.isForMainFrame || request.method != "GET") return false
                    view.loadUrl(cleaned)
                    return true
                }
                if (uri.scheme?.equals("http", true) == true) {
                    val target = clean(uri.toString())
                    // A secure site that redirects straight back to http would loop forever.
                    if (request.isRedirect && upgrading[view]?.let(::hostOf) == hostOf(target)) {
                        upgrading.remove(view)
                        askInsecure(view, target)
                    } else upgrade(view, target)
                    return true
                }
                if (uri.scheme == "intent") {
                    val fallback = intentFallback(uri)
                    if (fallback != null) view.loadUrl(fallback) else dropEmptyTab(view)
                    return true
                }
                if (BrowserUrl.isExternalSafeScheme(uri.scheme)) {
                    openExternal(uri)
                    dropEmptyTab(view)
                    return true
                }
                Toast.makeText(this@WorkspaceActivity, "Blocked unsupported URL scheme", Toast.LENGTH_SHORT).show()
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                blockedResponse(request)

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (url.startsWith("data:")) return
                if (BrowserUrl.isPublicHttp(url) && !httpAllowed(url)) {
                    view.stopLoading()
                    view.post { upgrade(view, url) }
                    return
                }
                tab.url = url
                tab.error = null
                applySite(view, url)
                if (view === web) {
                    refreshError()
                    updateLock(url)
                }
                if (guard(view, url)) {
                    if (view === web) {
                        showAddress(url)
                        progress.visibility = View.INVISIBLE
                    }
                    return
                }
                // Search forms do not pass through shouldOverrideUrlLoading.
                val safe = policy.safeSearch(url)
                if (safe != url) {
                    view.loadUrl(safe)
                    return
                }
                if (view !== web) return
                showAddress(url)
                progress.visibility = View.VISIBLE
                persistUrl(url)
            }

            // Sites like YouTube change the address without loading a new page.
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (url.startsWith("data:")) return
                tab.url = url
                // A failed page also lands in history; only moving elsewhere clears the error.
                if (tab.error != null && url != tab.errorUrl) {
                    tab.error = null
                    if (view === web) refreshError()
                }
                if (guard(view, url)) return
                HubUser.detect(view, workspaceId)
                if (tab.error == null) remember(view, url)
                if (view !== web) return
                showAddress(url)
                persistUrl(url)
            }

            override fun onReceivedHttpAuthRequest(view: WebView, handler: android.webkit.HttpAuthHandler, host: String, realm: String) =
                askLogin(view, handler, host)

            override fun onPageCommitVisible(view: WebView, url: String) {
                view.setBackgroundColor(Color.WHITE)
                if (url.startsWith("https://")) upgrading.remove(view)
                if (view === web) updateLock(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (tab.error != null) {
                    if (view === web) progress.visibility = View.INVISIBLE
                    return
                }
                remember(view, url)
                if (url.startsWith("data:") || view.tag != null) {
                    if (view === web) progress.visibility = View.INVISIBLE
                    return
                }
                tab.url = url
                tab.title = view.title.orEmpty()
                saveTabs()
                runScripts(view, url)
                trackLinkNames(view, url)
                HubUser.detect(view, workspaceId)
                if (view !== web) return
                showAddress(url)
                progress.visibility = View.INVISIBLE
                persistUrl(url)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) {
                    progress.visibility = View.INVISIBLE
                    if (upgradeFailed(view, request.url.toString())) return
                    showError(tab, request.url.toString(), error.description.toString())
                }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                // Never allow users to bypass certificate validation.
                handler.cancel()
                val page = error.url == view.url || error.url == tab.url ||
                    upgrading[view]?.let(::hostOf) == hostOf(error.url)
                if (page && upgradeFailed(view, error.url)) return
                if (page) showError(tab, error.url, "The site's security certificate is not valid. The page was blocked.")
                else toast("Secure connection failed. Certificate error blocked.")
            }

            override fun onSafeBrowsingHit(
                view: WebView,
                request: WebResourceRequest,
                threatType: Int,
                callback: SafeBrowsingResponse
            ) {
                callback.backToSafety(true)
                Toast.makeText(this@WorkspaceActivity, "Unsafe page blocked by Safe Browsing", Toast.LENGTH_LONG).show()
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                releaseBrowser()
                // In the background the page is rebuilt when you return.
                if (stoppedAt == 0L) {
                    Toast.makeText(this@WorkspaceActivity, "Browser renderer restarted. Reloading page.", Toast.LENGTH_LONG).show()
                    pageContainer.post { createBrowserIfNeeded() }
                }
                return true
            }
        }

        browser.webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView, title: String) {
                if (tab.error == null) view.url?.let { remember(view, it) }
            }

            override fun onCloseWindow(window: WebView) {
                // Posted: the WebView must not be destroyed inside its own callback.
                handler.post { if (tab.web === window) dismissTab(tab) }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) = enterFullscreen(view, callback)
            override fun onHideCustomView() = exitFullscreen()

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (view !== web) return
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.INVISIBLE
            }

            override fun onShowFileChooser(
                webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
            ) = chooseFile(callback, params)

            override fun onPermissionRequest(request: PermissionRequest) = askMedia(request)

            override fun onGeolocationPermissionsShowPrompt(
                origin: String, callback: android.webkit.GeolocationPermissions.Callback
            ) = askLocation(origin, callback)

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message
            ): Boolean {
                if (!isUserGesture) return false
                // A tapped link opens a tab. Script windows (mostly sign-in) stay as popups.
                val hit = view.hitTestResult
                val link = when (hit.type) {
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> hit.extra
                    else -> null
                }
                if (link != null && SiteRules.opensAsTab(link, view.url)) return openChildTab(link, resultMsg)
                // For a linked picture the address is not known yet; the new tab fills it in.
                if (hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return openChildTab("", resultMsg)
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val popup = createPopup()
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }
        }

        browser.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(PendingDownload(url, userAgent, contentDisposition, mimeType, browser))
            // blob: and data: files are still being read from this page.
            if (url.startsWith("http")) dropEmptyTab(browser)
        })

        offerImageActions(browser)

        pageContainer.addView(browser, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        browser.requestApplyInsets() // a page added later must hear about the gesture handle too
        return browser
    }

    /** Long press on a picture. Anything else keeps the normal behaviour, such as selecting text. */
    private fun offerImageActions(view: WebView) {
        view.setOnLongClickListener {
            val hit = view.hitTestResult
            val image = hit.extra
            if (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE && image != null &&
                (image.startsWith("https://", true) || image.startsWith("http://", true))) {
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                linkMenu(image)
                return@setOnLongClickListener true
            }
            if (image == null || (hit.type != WebView.HitTestResult.IMAGE_TYPE &&
                    hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)) return@setOnLongClickListener false
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            if (hit.type == WebView.HitTestResult.IMAGE_TYPE) imageMenu(view, image, null)
            else {
                // The hit test only gives the picture; the link around it arrives in a message.
                val message = Handler(Looper.getMainLooper()) { reply ->
                    if (view.parent != null) imageMenu(view, image, reply.data.getString("url"))
                    true
                }.obtainMessage()
                view.requestFocusNodeHref(message)
            }
            true
        }
    }

    private fun linkMenu(link: String) = sheet(hostOf(link).ifEmpty { "Link" }, listOf(
        Action(R.drawable.ic_add, "Open in new tab") { newTab(clean(link)) },
        Action(R.drawable.ic_tabs, "Open in background") { openInBackground(clean(link)) },
        Action(R.drawable.ic_copy, "Copy link address") { copy(link) },
        Action(R.drawable.ic_share, "Share link") { share(link) }
    ))

    private fun imageMenu(view: WebView, image: String, link: String?) {
        val web = image.startsWith("https://", true) || image.startsWith("http://", true)
        fun download(gallery: Boolean) {
            val mime = MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(image).lowercase())
            startDownload(PendingDownload(image, view.settings.userAgentString, null,
                if (image.startsWith("data:")) mimeOf(image) else mime ?: "image/jpeg".takeIf { web },
                view, gallery))
        }
        val actions = mutableListOf(
            Action(R.drawable.ic_image, "Save to gallery") { download(gallery = true) },
            Action(R.drawable.ic_download, "Download image") { download(gallery = false) }
        )
        if (web) {
            actions.add(Action(R.drawable.ic_add, "Open image in new tab") { newTab(image) })
            actions.add(Action(R.drawable.ic_copy, "Copy image address") { copy(image) })
            actions.add(Action(R.drawable.ic_share, "Share image link") { share(image) })
        }
        if (link != null && (link.startsWith("https://") || link.startsWith("http://"))) {
            actions.add(Action(R.drawable.ic_open, "Open link in new tab") { newTab(clean(link)) })
            actions.add(Action(R.drawable.ic_copy, "Copy link address") { copy(link) })
        }
        val title = if (web) Uri.parse(image).lastPathSegment ?: hostOf(image) else "Image"
        sheet(title, actions)
    }

    /** Fetches a picture with the page's cookies and writes it to Pictures. */
    private fun saveImage(download: PendingDownload) {
        toast("Saving image…")
        saving++
        Thread {
            var target: Target? = null
            val ok = runCatching {
                val last = resolve(download) ?: error("blocked")
                val c = URL(last).openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 30000
                download.userAgent?.let { c.setRequestProperty("User-Agent", it) }
                CookieManager.getInstance().getCookie(last)?.let { c.setRequestProperty("Cookie", it) }
                try {
                    check(c.responseCode == 200)
                    val sent = c.contentType?.substringBefore(';')?.trim()?.lowercase()
                    val mime = if (sent == null || sent == "application/octet-stream") download.mimeType ?: "image/jpeg"
                        else sent
                    check(mime.startsWith("image/")) // a sign-in or error page is not a picture
                    val name = fileName(last, c.getHeaderField("Content-Disposition"), mime)
                    val file = Target(download.copy(name = name), mime)
                    target = file
                    c.inputStream.use { it.copyTo(file.stream) }
                } finally {
                    c.disconnect()
                }
            }.isSuccess
            target?.finish(ok) ?: runOnUiThread { toast("Could not save this image") }
            runOnUiThread { saving-- }
        }.start()
    }

    /** A visible popup that stays linked to its opener, which sign-in flows rely on. */
    private fun createPopup(): WebView {
        setFullPage(false)
        val popup = WebView(this)
        popup.setBackgroundColor(Color.WHITE)
        popup.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportMultipleWindows(false)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        applySite(popup, null)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popup, thirdPartyCookies(web?.url))
        popup.webViewClient = object : WebViewClient() {
            override fun onReceivedHttpAuthRequest(view: WebView, handler: android.webkit.HttpAuthHandler, host: String, realm: String) =
                askLogin(view, handler, host)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val target = request.url
                if (target.scheme?.equals("https", true) == true || httpAllowed(target.toString())) {
                    if (guard(view, target.toString())) return true
                    val safe = policy.safeSearch(target.toString())
                    if (safe == target.toString() || request.method != "GET") return false
                    view.loadUrl(safe)
                    return true
                }
                if (target.scheme?.equals("http", true) == true) {
                    if (request.isForMainFrame) load(view, target.toString())
                } else if (target.scheme == "intent") {
                    intentFallback(target)?.let { view.loadUrl(it) }
                } else if (BrowserUrl.isExternalSafeScheme(target.scheme)) openExternal(target)
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                blockedResponse(request)

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if (url.startsWith("data:")) return
                address.setText(url) // show which site is asking for your password
                updateLock(url)
                if (BrowserUrl.isPublicHttp(url) && !httpAllowed(url)) {
                    view.stopLoading()
                    view.post { upgrade(view, url) }
                    return
                }
                if (guard(view, url)) return
                val safe = policy.safeSearch(url)
                if (safe != url) view.loadUrl(safe)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (url.startsWith("https://")) upgrading.remove(view)
            }

            override fun onPageFinished(view: WebView, url: String) {
                trackLinkNames(view, url)
                HubUser.detect(view, workspaceId)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) upgradeFailed(view, request.url.toString())
            }

            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                // The opener usually shares this renderer, so rebuild everything.
                releaseBrowser()
                if (stoppedAt == 0L) pageContainer.post { createBrowserIfNeeded() }
                return true
            }
        }
        popup.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView) = closePopup(window)
            override fun onShowFileChooser(
                webView: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
            ) = chooseFile(callback, params)
        }
        // Links that open a new window can be downloads; without this they do nothing.
        popup.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(PendingDownload(url, userAgent, contentDisposition, mimeType, popup))
            // a blob: or data: file is still being read from this page
            if (!url.startsWith("blob:") && !url.startsWith("data:"))
            if (popup.url.isNullOrEmpty() || popup.url == "about:blank") popup.post { closePopup(popup) }
        })
        offerImageActions(popup)
        popupWebViews.add(popup)
        pageContainer.addView(popup, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        popup.requestApplyInsets()
        popup.requestFocus()
        return popup
    }

    private fun closePopup(popup: WebView) {
        if (!popupWebViews.remove(popup)) return
        closeFind()
        pageContainer.removeView(popup)
        popup.destroy()
        val shown = popupWebViews.lastOrNull()?.url ?: web?.url
        address.setText(shown)
        updateLock(shown)
    }

    /**
     * One step back. From the blocked page it jumps past every blocked entry, because stepping
     * onto one only shows the blocked page again. Returns false when there is nowhere to go.
     */
    private fun goBack(view: WebView): Boolean {
        if (view.tag == null) {
            if (!view.canGoBack()) return false
            view.goBack()
            return true
        }
        val history = view.copyBackForwardList()
        val target = (history.currentIndex - 1 downTo 0).firstOrNull {
            val url = history.getItemAtIndex(it).url
            url.startsWith("http") && !policy.blocks(url)
        } ?: return false
        view.tag = null
        view.goBackOrForward(target - history.currentIndex)
        return true
    }

    /** Back inside a popup first, then close it. Returns false when no popup is open. */
    private fun backInPopup(): Boolean {
        val popup = popupWebViews.lastOrNull() ?: return false
        if (!goBack(popup)) closePopup(popup)
        return true
    }

    private fun closeAllPopups() = popupWebViews.toList().forEach(::closePopup)

    private fun isSigningIn(): Boolean =
        popupWebViews.isNotEmpty() || tabs.getOrNull(current)?.opener?.web != null ||
            web?.url?.startsWith("https://accounts.google.com/") == true

    /** Drops the WebView markers so the user agent reads like Chrome, keeping the real version. */
    private fun browserUserAgent(original: String): String =
        original.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")

    private fun navigate(raw: String) {
        val url = BrowserUrl.fromAddressBar(raw, settings.searchPrefix())
        if (url == null) {
            Toast.makeText(this, "Enter a valid address or search", Toast.LENGTH_SHORT).show()
            return
        }
        hideKeyboard()
        openPage(url)
    }

    /** "Open in app" links carry a web address to use instead. Only that HTTPS address is used. */
    private fun intentFallback(uri: Uri): String? = runCatching {
        Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
    }.getOrNull()?.takeIf { it.startsWith("https://") }

    /** Never runs on Google's sign-in pages, so scripts cannot read passwords there. */
    private fun runScripts(view: WebView, url: String) {
        val host = Uri.parse(url).host ?: return
        if (!url.startsWith("https://") || host == "accounts.google.com") return
        settings.scripts()
            .filter {
                val site = SiteRules.scriptSite(it.site)
                it.on && (site == "*" || host == site || host.endsWith(".$site"))
            }
            .forEach { view.evaluateJavascript("(function(){\n${it.code}\n})();", null) }
    }

    private fun openWhenDone(manager: DownloadManager, id: Long) {
        handler.postDelayed({
            val status = manager.query(DownloadManager.Query().setFilterById(id))?.use {
                if (it.moveToFirst()) it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) else null
            }
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                val uri = manager.getUriForDownloadedFile(id) ?: return@postDelayed
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, manager.getMimeTypeForDownloadedFile(id) ?: "*/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            } else if (status != null && status != DownloadManager.STATUS_FAILED) openWhenDone(manager, id)
        }, 1000)
    }

    private fun openExternal(uri: Uri) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can open this link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startDownload(download: PendingDownload) {
        val uri = Uri.parse(download.url)
        if (policy.blocks(download.url)) {
            Toast.makeText(this, "Download blocked by your device policy", Toast.LENGTH_SHORT).show()
            return
        }
        if (uri.scheme?.lowercase() !in setOf("https", "blob", "data") && !httpAllowed(download.url)) {
            Toast.makeText(this, "Download blocked: the connection is not secure", Toast.LENGTH_LONG).show()
            return
        }
        if (Build.VERSION.SDK_INT <= 28 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = download
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_STORAGE)
            return
        }
        dispatch(download)
    }

    private fun dispatch(download: PendingDownload) {
        when {
            download.url.startsWith("data:") -> saveData(download, download.url)
            download.url.startsWith("blob:") -> readBlob(download)
            download.gallery -> saveImage(download)
            !policy.hasRules && CookieManager.getInstance().getCookie(download.url) == null -> enqueueDownload(download)
            else -> Thread {
                // Follow redirects here first: a permitted link must not fetch from a blocked site, and
                // DownloadManager would send this site's cookies on to wherever it is redirected.
                val last = resolve(download)
                runOnUiThread { // not handler: closing the hub clears it, which would drop the download
                    if (last != null) enqueueDownload(download.copy(url = last))
                    else if (policy.hasRules) toast("Download blocked or could not be verified")
                    else enqueueDownload(download, cookies = false)
                }
            }.start()
        }
    }

    /**
     * The address [download] ends up at, or null if it may not be fetched. The check asks with HEAD where it
     * can, so that a link with limited uses is not spent on it. A managed device always asks with GET.
     */
    private fun resolve(download: PendingDownload): String? = runCatching {
        var url = download.url
        repeat(10) {
            if (!(url.startsWith("https://", true) || httpAllowed(url)) || policy.blocks(url)) return@runCatching null
            fun ask(method: String): Pair<Int, String?> {
                val c = URL(url).openConnection() as HttpURLConnection
                c.requestMethod = method
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000
                c.readTimeout = 8000
                download.userAgent?.let { c.setRequestProperty("User-Agent", it) }
                CookieManager.getInstance().getCookie(url)?.let { c.setRequestProperty("Cookie", it) }
                return try { c.responseCode to c.getHeaderField("Location") } finally { c.disconnect() }
            }
            val head = if (policy.hasRules) null
                else runCatching { ask("HEAD") }.getOrNull()?.takeIf { it.first in 200..399 }
            val (code, next) = head ?: ask("GET") // some servers refuse HEAD
            if (code !in 300..399 || next == null) return@runCatching url
            url = URL(URL(url), next).toString()
        }
        null
    }.getOrNull()

    private fun extensionOf(mime: String) = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)

    private fun fileName(url: String, disposition: String?, mime: String?, suggested: String? = null) =
        FileNames.pick(url, disposition, mime, "download-${System.currentTimeMillis()}", suggested, ::extensionOf)

    /** A generic type is replaced by the one the file name shows, so the file opens in the right app. */
    private fun typeFor(name: String, mime: String?): String? =
        if (mime != null && mime != "application/octet-stream") mime
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: mime

    /** Pages name blob: and data: files only on the link itself, which WebView does not pass on. */
    private fun trackLinkNames(view: WebView, url: String) {
        if (url.startsWith("https://") && Uri.parse(url).host != "accounts.google.com")
            view.evaluateJavascript(LINK_NAMES, null)
    }

    private fun linkKey(url: String) = JSONObject.quote("${url.length}:${url.take(200)}")

    /** A file being written to Downloads. [finish] with false removes the partial file. */
    private inner class Target(download: PendingDownload, type: String) {
        private val asked = fileName("", download.contentDisposition, type, download.name)
        private val mime = typeFor(asked, type) ?: type
        private val gallery = download.gallery && mime.startsWith("image/")
        val name: String
        val stream: OutputStream
        private val finisher: (Boolean) -> Unit

        init {
            if (Build.VERSION.SDK_INT >= 29) {
                name = asked
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                    if (gallery) put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/rynx")
                }
                val uri = contentResolver.insert(
                    if (gallery) MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    else SaveLocation.sdVolume(applicationContext, settings)?.let { MediaStore.Downloads.getContentUri(it) }
                        ?: MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                stream = contentResolver.openOutputStream(uri)!!
                finisher = { ok ->
                    if (ok) {
                        contentResolver.update(uri,
                            ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                        SavedFiles.add(applicationContext, uri, mime, name)
                    } else contentResolver.delete(uri, null, null)
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(
                    if (gallery) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                // Never overwrite a file that is already there.
                val file = File(dir, asked).let { if (it.exists()) File(dir, "${System.currentTimeMillis()}-$asked") else it }
                name = file.name
                stream = file.outputStream()
                val app = applicationContext
                finisher = { ok ->
                    if (!ok) file.delete()
                    else MediaScannerConnection.scanFile(app, arrayOf(file.path), arrayOf(mime)) { path, uri ->
                        // The scan gives the address other apps can open the file with.
                        if (uri != null) SavedFiles.add(app, uri, mime, file.name, path)
                    }
                }
            }
        }

        fun finish(ok: Boolean) {
            val closed = runCatching { stream.close() }.isSuccess
            runCatching { finisher(ok && closed) }
            val folder = if (gallery) "gallery" else "Downloads folder"
            val message = if (ok && closed) "Saved to $folder: $name" else "Could not save this file"
            runOnUiThread { toast(message) } // pictures are written on a background thread
        }
    }

    private fun mimeOf(data: String) =
        data.removePrefix("data:").substringBefore(',').substringBefore(';').ifEmpty { "application/octet-stream" }

    private fun saveData(download: PendingDownload, data: String) {
        val view = download.view
        fun write(name: String?) {
            runCatching {
                val target = Target(download.copy(name = name), mimeOf(data))
                Thread {
                    val ok = runCatching {
                        val body = data.substringAfter(',')
                        target.stream.write(
                            if (data.substringBefore(',').endsWith(";base64")) Base64.decode(body, Base64.DEFAULT)
                            else Uri.decode(body).toByteArray()
                        )
                    }.isSuccess
                    target.finish(ok) // not posted: closing the hub clears the handler and would drop it
                }.start()
            }.onFailure { toast("Could not save this file") }
        }
        if (view.parent == null || !view.settings.javaScriptEnabled) return write(null)
        view.evaluateJavascript(
            "encodeURIComponent((window.__rynxNames||{})[${linkKey(data)}]||'')") { raw ->
            write(Uri.decode(raw?.trim('"').orEmpty()).takeIf { it != "null" && it.isNotEmpty() })
            if (view in popupWebViews && (view.url.isNullOrEmpty() || view.url == "about:blank")) closePopup(view)
        }
    }

    /**
     * No JavaScript bridge: the page holds the blob and hands it over 1 MB at a time,
     * so the size is not limited by one huge string.
     */
    private fun readBlob(download: PendingDownload) {
        val view = download.view
        val key = "__rynx" + System.nanoTime()
        var target: Target? = null
        var over = false
        saving++
        toast("Saving file…")

        fun end(ok: Boolean) {
            if (over) return
            over = true
            saving--
            if (view.parent != null) view.evaluateJavascript("delete window.$key;delete window.${key}p", null)
            target?.finish(ok) ?: toast("Could not save this file")
            if (view in popupWebViews && (view.url.isNullOrEmpty() || view.url == "about:blank")) closePopup(view)
            else dropEmptyTab(view)
        }

        /** Waits until [script] returns something other than an empty string. */
        fun await(script: String, tries: Int = 0, done: (String) -> Unit) {
            if (over) return
            view.evaluateJavascript(script) { raw ->
                val value = raw?.trim('"').orEmpty().replace("\\/", "/")
                when {
                    value == "x" || value == "null" || tries > 1000 -> end(false)
                    value.isEmpty() -> handler.postDelayed({ await(script, tries + 1, done) }, 30)
                    else -> done(value)
                }
            }
        }

        fun chunk(offset: Long, size: Long) {
            if (offset >= size) return end(true)
            view.evaluateJavascript(
                "window.${key}p='';(function(){var f=new FileReader();f.onload=()=>window.${key}p=f.result;" +
                    "f.onerror=()=>window.${key}p='x';f.readAsDataURL(window.$key.slice($offset,${offset + CHUNK}))})()", null)
            await("window.${key}p") { data ->
                val written = runCatching {
                    target!!.stream.write(Base64.decode(data.substringAfter(','), Base64.DEFAULT))
                }.isSuccess
                if (written) chunk(offset + CHUNK, size) else end(false)
            }
        }

        // A closed page never answers, so watch for that separately.
        fun watch() {
            if (over) return
            if (view.parent == null) end(false) else handler.postDelayed({ watch() }, 1000)
        }
        watch()

        view.evaluateJavascript(
            "window.${key}p='';fetch(${JSONObject.quote(download.url)}).then(r=>r.blob()).then(b=>{" +
                "window.$key=b;window.${key}p=b.size+'|'+b.type+'|'+" +
                "encodeURIComponent((window.__rynxNames||{})[${linkKey(download.url)}]||'')})" +
                ".catch(()=>window.${key}p='x')", null)
        await("window.${key}p") { info ->
            val size = info.substringBefore('|').toLongOrNull()
            val rest = info.substringAfter('|')
            val type = rest.substringBeforeLast('|').substringBefore(';').ifEmpty { "application/octet-stream" }
            val name = Uri.decode(rest.substringAfterLast('|', "")).ifEmpty { null }
            target = runCatching { Target(download.copy(name = name), type) }.getOrNull()
            if (size == null || target == null) end(false) else chunk(0, size)
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun enqueueDownload(download: PendingDownload, cookies: Boolean = true) {
        try {
            val fileName = fileName(download.url, download.contentDisposition, download.mimeType)
            val request = DownloadManager.Request(Uri.parse(download.url)).apply {
                setTitle(fileName)
                setDescription("Downloading with rynx VYRA")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                val onCard = SaveLocation.sdFile(applicationContext, settings, fileName)
                if (onCard != null) setDestinationUri(Uri.fromFile(onCard))
                else setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                download.userAgent?.let { addRequestHeader("User-Agent", it) }
                if (cookies) CookieManager.getInstance().getCookie(download.url)?.let { addRequestHeader("Cookie", it) }
                typeFor(fileName, download.mimeType)?.let { setMimeType(it) }
            }
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val id = manager.enqueue(request)
            val installer = fileName.endsWith(".apk", true) || typeFor(fileName, download.mimeType) == APK_TYPE
            if (settings.flag(Settings.OPEN_DOWNLOADS, false) && !installer && !isDestroyed) openWhenDone(manager, id)
            Toast.makeText(this, "Download started", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Download failed: ${e.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_SITE) {
            permissionDone?.invoke()
            permissionDone = null
        }
        if (requestCode == REQUEST_STORAGE) {
            val pending = pendingDownload
            pendingDownload = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && pending != null) {
                dispatch(pending)
            } else {
                Toast.makeText(this, "Storage permission denied; download cancelled", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Uses the platform activity-result API for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_FILE_PICKER) {
            filePickerActive = false
            val result = when {
                resultCode != RESULT_OK -> null
                data?.clipData != null -> Array(data.clipData!!.itemCount) { i -> data.clipData!!.getItemAt(i).uri }
                data?.data != null -> arrayOf(data.data!!)
                else -> null
            }
            fileChooserCallback?.onReceiveValue(result)
            fileChooserCallback = null
        }
    }

    private val pullBubble by lazy {
        ImageView(this).apply {
            setImageResource(R.drawable.ic_reload)
            scaleType = ImageView.ScaleType.CENTER
            background = panel(SURFACE, 20)
            elevation = px(6).toFloat()
        }
    }

    /** A round indicator that follows the finger and turns blue when letting go will reload. */
    private fun showPull(progress: Float) {
        val bubble = pullBubble
        if (progress <= 0f) {
            pageContainer.removeView(bubble)
            return
        }
        if (bubble.parent == null) pageContainer.addView(
            bubble, FrameLayout.LayoutParams(px(40), px(40), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        val amount = progress.coerceAtMost(1f)
        bubble.translationY = amount * px(72) - px(40)
        bubble.rotation = amount * 270
        bubble.alpha = amount
        bubble.imageTintList = ColorStateList.valueOf(if (progress >= 1f) ACCENT else MUTED)
        bubble.bringToFront()
    }

    private fun setFullPage(on: Boolean) {
        if (immersive == on) return
        immersive = on
        toolbarView.visibility = if (on) View.GONE else View.VISIBLE
        systemBars(visible = !on)
    }

    /** Settings that depend on the site. Safe to call repeatedly. */
    private fun applySite(view: WebView, url: String?) {
        val host = url?.let { Uri.parse(it).host }.orEmpty()
        val desktop = site("desk_$host")
        (view as? PullWebView)?.pullEnabled = settings.flag("pull", true)
        // Popups keep the choice of the page that opened them.
        if (view !in popupWebViews && url != null)
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, thirdPartyCookies(url))
        view.settings.apply {
            val agent = settings.string("agent", "").ifEmpty { mobileAgent }
            val wanted = if (desktop) agent.replace(Regex("\\(Linux;[^)]*\\)"), "(X11; Linux x86_64)")
                .replace("Mobile ", "") else agent
            if (userAgentString != wanted) userAgentString = wanted
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = settings.string("text", "100%").removeSuffix("%").toIntOrNull() ?: 100
            javaScriptEnabled = view in popupWebViews || !site("nojs_$host")
            blockNetworkImage = settings.flag("saver", false) || site("noimg_$host")
            val dark = settings.flag("dark", false)
            if (Build.VERSION.SDK_INT >= 33) isAlgorithmicDarkeningAllowed = dark
            else if (Build.VERSION.SDK_INT >= 29) {
                @Suppress("DEPRECATION")
                forceDark = if (dark) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
            }
        }
    }

    private fun site(key: String) = privateSites[key] ?: settings.flag(key, false)

    /** Off unless switched on for this site. Incognito never inherits a saved choice. */
    private fun thirdPartyCookies(url: String?): Boolean {
        val key = "3p_" + url?.let { Uri.parse(it).host }.orEmpty()
        return if (incognito) privateSites[key] ?: false else settings.flag(key, false)
    }

    private fun siteMenu() {
        val view = web ?: return
        val host = view.url?.let { Uri.parse(it).host } ?: return
        var changed = false
        fun option(icon: Int, key: String, title: String) = Option(icon, title,
            if (key == "3p") thirdPartyCookies(view.url) else site("${key}_$host")) { on ->
            if (incognito) privateSites["${key}_$host"] = on else settings.put("${key}_$host", on)
            changed = true
        }
        switchSheet(host, listOf(
            option(R.drawable.ic_desktop, "desk", "Desktop site"),
            option(R.drawable.ic_code, "nojs", "Block JavaScript"),
            option(R.drawable.ic_image, "noimg", "Block images"),
            option(R.drawable.ic_set_shield, "3p", "Third-party cookies")
        )) {
            // One reload after all the choices are made.
            if (changed && view === web) {
                applySite(view, view.url)
                view.reload()
            }
        }
    }

    /** Long press on Back: jump past redirect loops. */
    private fun showHistory() {
        val view = popupWebViews.lastOrNull() ?: web ?: return
        val history = view.copyBackForwardList()
        val actions = (history.currentIndex - 1 downTo 0).take(10).map { i ->
            val item = history.getItemAtIndex(i)
            Action(R.drawable.ic_back, item.title.orEmpty().ifEmpty { item.url }) {
                if (!policy.blocks(item.url)) view.goBackOrForward(i - view.copyBackForwardList().currentIndex)
            }
        }
        if (actions.isNotEmpty()) sheet("Go back to", actions)
    }

    private fun chooseFile(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = callback
        filePickerActive = true
        val asked = params.acceptTypes.flatMap { it.split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val mimes = asked.map {
            if (it.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.drop(1))
            else it.takeIf { type -> '/' in type }
        }
        // One unknown type means the filter could hide a wanted file, so show everything.
        val types = if (mimes.any { it == null }) emptyList() else mimes.filterNotNull().distinct()
        try {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = types.singleOrNull() ?: "*/*"
                if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE)
            }
            startActivityForResult(pick, REQUEST_FILE_PICKER)
        } catch (_: ActivityNotFoundException) {
            filePickerActive = false
            fileChooserCallback = null
            callback.onReceiveValue(null)
            toast("No file picker available")
        }
        return true
    }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun remembered(key: String): Boolean? =
        if (incognito) privatePermissions[key] else settings.choice(key)

    private fun rememberChoice(keys: List<String>, allow: Boolean) {
        for (key in keys) {
            if (incognito) privatePermissions[key] = allow else settings.put(key, allow)
        }
    }

    /** Uses a saved choice, otherwise asks the person, then Android. [done] always runs once. */
    private fun askSite(origin: String, kinds: List<String>, permissions: List<String>, done: (Boolean) -> Unit) {
        fun withAndroid() {
            if (permissions.all(::granted)) done(true)
            else {
                permissionDone?.invoke()
                permissionDone = { done(true) }
                requestPermissions(permissions.toTypedArray(), REQUEST_SITE)
            }
        }
        val keys = kinds.map { SiteRules.permissionKey(workspaceId, origin, it) }
        val saved = keys.map(::remembered)
        if (saved.any { it == false }) return done(false)
        if (saved.all { it == true }) return withAndroid()
        var answered = false
        val what = kinds.joinToString(" and ")
        sheet("${hostOf(origin)} wants your $what", listOf(
            Action(R.drawable.ic_check, "Allow on this site") { answered = true; rememberChoice(keys, true); withAndroid() },
            Action(R.drawable.ic_history, "Allow this time") { answered = true; withAndroid() },
            Action(R.drawable.ic_close, "Block on this site", DANGER) { answered = true; rememberChoice(keys, false); done(false) }
        ), closed = { if (!answered) done(false) })
    }

    private fun askMedia(request: PermissionRequest) {
        val needs = mapOf(
            PermissionRequest.RESOURCE_VIDEO_CAPTURE to Manifest.permission.CAMERA,
            PermissionRequest.RESOURCE_AUDIO_CAPTURE to Manifest.permission.RECORD_AUDIO
        ).filterKeys { it in request.resources }
        if (needs.isEmpty()) return request.deny()
        val kinds = needs.keys.map { if (it == PermissionRequest.RESOURCE_VIDEO_CAPTURE) "camera" else "microphone" }
        askSite(request.origin.toString(), kinds, needs.values.toList()) { ok ->
            val allowed = if (ok) needs.filterValues(::granted).keys.toTypedArray() else emptyArray()
            if (allowed.isEmpty()) request.deny() else request.grant(allowed)
        }
    }

    private fun askLocation(origin: String, callback: android.webkit.GeolocationPermissions.Callback) {
        val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
        // Approximate location alone is enough, so Android's answer is checked afterwards.
        askSite(origin, listOf("location"),
            if (granted(coarse)) listOf(coarse) else listOf(coarse, Manifest.permission.ACCESS_FINE_LOCATION)
        ) { ok -> callback.invoke(origin, ok && granted(coarse), false) }
    }

    /** Lock for HTTPS, warning for plain HTTP or a failed certificate. */
    private fun updateLock(url: String?) {
        val secure = url?.startsWith("https://", true) == true && tabs.getOrNull(current)?.error == null
        val insecure = url?.startsWith("http://", true) == true ||
            (url?.startsWith("https://", true) == true && !secure)
        lock.setImageResource(if (secure) R.drawable.ic_lock else if (insecure) R.drawable.ic_warning else R.drawable.ic_search)
        lock.imageTintList = ColorStateList.valueOf(if (insecure) DANGER else MUTED)
    }

    private fun siteInfo() {
        val view = popupWebViews.lastOrNull() ?: web ?: return
        val url = view.url ?: return
        val host = Uri.parse(url).host ?: return
        val failed = view === web && tabs.getOrNull(current)?.error != null
        val secure = url.startsWith("https://", true) && !failed
        val actions = mutableListOf(Action(
            if (secure) R.drawable.ic_lock else R.drawable.ic_warning,
            if (secure) "Connection is secure" else "Connection is not secure",
            if (secure) TEXT else DANGER
        ) {})
        view.certificate?.takeIf { secure }?.let { certificate ->
            val issuer = certificate.issuedBy?.oName.orEmpty().ifEmpty { certificate.issuedBy?.cName.orEmpty() }
            val expires = certificate.validNotAfterDate?.let { android.text.format.DateFormat.getMediumDateFormat(this).format(it) }
            if (issuer.isNotEmpty()) actions.add(Action(R.drawable.ic_check, "Verified by $issuer") {})
            if (expires != null) actions.add(Action(R.drawable.ic_history, "Certificate valid until $expires") {})
        }
        listOf("camera", "microphone", "location").forEach { kind ->
            val key = SiteRules.permissionKey(workspaceId, url, kind)
            val allow = remembered(key) ?: return@forEach
            val name = kind.replaceFirstChar { it.uppercase() }
            actions.add(Action(R.drawable.ic_delete, "$name ${if (allow) "allowed" else "blocked"} \u00b7 tap to reset") {
                if (incognito) privatePermissions.remove(key) else settings.remove(key)
                toast("$name will be asked again")
            })
        }
        if (view === web) actions.add(Action(R.drawable.ic_tune, "Site settings") { siteMenu() })
        sheet(host, actions)
    }

    private fun showError(tab: Tab, url: String, reason: String) {
        tab.error = reason
        tab.errorUrl = url
        tab.title = ""
        if (tab !== tabs.getOrNull(current)) return
        refreshError()
        updateLock(url)
        showAddress(url)
    }

    /** Covers WebView's own error page while the current tab has a failed load. */
    private fun refreshError() {
        errorView?.let { pageContainer.removeView(it) }
        errorView = null
        val tab = tabs.getOrNull(current) ?: return
        val reason = tab.error ?: return
        val url = tab.errorUrl ?: tab.url
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(BG)
            isClickable = true // touches must not reach the page behind
            setPadding(px(32), px(32), px(32), px(32))
        }
        page.addView(glyph(R.drawable.ic_warning, MUTED, 72, 18), LinearLayout.LayoutParams(px(72), px(72)))
        page.addView(label("This page didn't load", 20f, TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, px(18), 0, px(8))
        })
        page.addView(label("${hostOf(url)}\n$reason", 14f, MUTED).apply { gravity = Gravity.CENTER })
        page.addView(label("Retry", 15f, BG, bold = true).apply {
            gravity = Gravity.CENTER
            background = ripple(ACCENT, 24)
            setOnClickListener { reloadPage() }
        }, LinearLayout.LayoutParams(px(160), px(48)).apply { topMargin = px(24) })
        errorView = page
        // Directly above the failed page, so it never covers a sign-in popup.
        pageContainer.addView(page, pageContainer.indexOfChild(tab.web) + 1, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showAddress(url: String) {
        if (!address.hasFocus()) address.setText(url)
    }

    /** Stops video and sound on a page that is about to be hidden. */
    private fun pausePage() {
        web?.evaluateJavascript("document.querySelectorAll('video,audio').forEach(function(m){m.pause()})", null)
        web?.onPause()
    }

    private fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullView != null) {
            callback.onCustomViewHidden()
            return
        }
        hideKeyboard()
        fullView = view
        fullCallback = callback
        view.setBackgroundColor(Color.BLACK)
        (window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams(-1, -1))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        systemBars(visible = false)
    }

    private fun exitFullscreen() {
        val view = fullView ?: return
        fullView = null
        (window.decorView as ViewGroup).removeView(view)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        systemBars(visible = !immersive)
        fullCallback?.onCustomViewHidden()
        fullCallback = null
    }

    private fun systemBars(visible: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController ?: return
            controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (visible) controller.show(WindowInsets.Type.systemBars())
            else controller.hide(WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (visible) 0 else
                View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun currentUrl(): String? = web?.url

    private fun saveCurrentPage() {
        currentUrl()?.let(::persistUrl)
    }

    /**
     * Address without fragment, keeping only the query parts needed to reopen a video or search.
     * The rest can hold tokens or one-time login codes.
     */
    private fun safeUrl(url: String): String? {
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) return null
        return runCatching {
            val parsed = Uri.parse(url)
            val host = parsed.host ?: return null
            val authority = if (parsed.port >= 0) "$host:${parsed.port}" else host
            val kept = Uri.Builder().scheme(parsed.scheme?.lowercase() ?: "https").encodedAuthority(authority)
                .encodedPath(parsed.encodedPath ?: "/")
            KEPT_QUERY.forEach { key -> parsed.getQueryParameter(key)?.let { kept.appendQueryParameter(key, it) } }
            kept.build().toString()
        }.getOrNull()
    }

    private fun persistUrl(url: String) {
        if (incognito) return
        val safe = safeUrl(url) ?: return
        prefs.edit().putString(KEY_LAST_URL, safe).apply()
        runCatching { File(filesDir, "last_$workspaceId").writeText(Uri.parse(safe).host.orEmpty()) }
    }

    private fun destroyWeb(tab: Tab) {
        val old = tab.web ?: return
        tab.web = null
        tab.error = null
        runCatching {
            old.url?.let { tab.url = it }
            tab.state = Bundle().also { old.saveState(it) }
            old.stopLoading()
            old.webChromeClient = null
            old.webViewClient = WebViewClient()
            pageContainer.removeView(old)
            old.destroy()
        }
    }

    /** Frees every page. Tab addresses are kept and reload when shown again. */
    private fun releaseBrowser() {
        closeFind()
        suggestions?.dismiss()
        exitFullscreen()
        closeAllPopups()
        if (tabs.isNotEmpty()) saveTabs()
        tabs.forEach(::destroyWeb)
        refreshError()
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.hold, R.anim.fade_out)
    }

    override fun onBackPressed() {
        if (findBar != null) { closeFind(); return }
        if (fullView != null) {
            exitFullscreen()
            return
        }
        if (backInPopup()) return
        if (uncoverPage()) return
        if (immersive) {
            setFullPage(false)
            return
        }
        if (showingStart) {
            finish()
            return
        }
        val current = web
        if (current != null && goBack(current)) return
        val tab = tabs.getOrNull(this.current)
        if (tab == null || !returnToOpener(tab)) showStart()
    }

    override fun onDestroy() {
        if (listening) unregisterReceiver(policyChanged)
        handler.removeCallbacksAndMessages(null)
        val wipe = incognito && isFinishing
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        releaseBrowser()
        if (wipe) clearData(quiet = true)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_WORKSPACE_ID = "workspace_id"
        const val EXTRA_WORKSPACE_NAME = "workspace_name"
        const val EXTRA_URL = "open_url"
        const val EXTRA_REUSE_TAB = "reuse_tab"
        private const val KEY_TABS = "tabs"
        private const val KEY_CURRENT = "current_tab"
        private const val KEY_SHORTCUTS = "shortcuts"
        private const val KEY_SHOWING_START = "showing_start"
        private const val KEY_LAST_URL = "last_url"
        private const val HOME_URL = "https://www.google.com/"
        private const val REQUEST_FILE_PICKER = 4101
        private const val REQUEST_STORAGE = 4102
        private const val REQUEST_SITE = 4103
        private const val CHUNK = 1048576L
        private const val KEEP_PAGES_MS = 5 * 60 * 1000L
        private const val PAUSE_MEDIA =
            "document.querySelectorAll('video,audio').forEach(function(m){if(!m.srcObject)m.pause()})"
        private const val APK_TYPE = "application/vnd.android.package-archive"
        private const val LINK_NAMES = "(function(){if(window.__rynxNames)return;var m=window.__rynxNames={};" +
            "function k(a){if(a&&a.download&&/^(blob|data):/.test(a.href))m[a.href.length+':'+a.href.slice(0,200)]=a.download}" +
            "document.addEventListener('click',function(e){var t=e.target;k(t&&t.closest?t.closest('a[download]'):null)},true);" +
            "var p=HTMLAnchorElement.prototype,c=p.click,d=p.dispatchEvent;" +
            "p.click=function(){k(this);return c.apply(this,arguments)};" +
            "p.dispatchEvent=function(e){if(e&&e.type==='click')k(this);return d.apply(this,arguments)}})()"
        private const val READER = "(function(){var a=document.querySelector('article')||" +
            "document.querySelector('main')||document.body;var h=a.innerHTML;document.head.querySelectorAll(" +
            "'style,link[rel=stylesheet]').forEach(function(e){e.remove()});document.body.innerHTML=h;" +
            "var s=document.createElement('style');s.textContent='html,body{background:#0B0C14!important}" +
            "body{max-width:38em;margin:auto!important;padding:24px 20px!important;font:18px/1.7 sans-serif}" +
            "body *{color:#ECEDEF!important;background:transparent!important;max-width:100%}" +
            "a,a *{color:#8B9DFF!important}img,video{height:auto}';document.head.appendChild(s)})()"
        private val KEPT_QUERY = listOf("v", "list", "q", "search_query", "tbm", "udm")
    }
}
