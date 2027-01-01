package app.webrpi.shell

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.content.Intent
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

class MainActivity : Activity(), ToolbarActions, SheetHost, DownloadsActions, OpenWithSheet.Actions {
    // Some Android WebViews (older Chromium) cannot resolve CSS custom
    // properties (var(--x)) or color-mix(). The front end uses those for
    // border-color, so when they fail the border falls back to currentColor
    // (black) and a dark ring appears around the composer and status dots.
    // Override the affected declarations with literal colors, no var()/
    // color-mix(), and keep the native focus ring neutralized as well.
    private val WEBVIEW_UI_FIX_CSS = """
        (function () {
          if (document.getElementById('rpi-webview-ui-fix')) return;
          var s = document.createElement('style');
          s.id = 'rpi-webview-ui-fix';
          s.textContent = [
            '*:focus, *:focus-visible { outline: none !important; }',
            '.composer, .composer:focus, .composer:focus-within,',
            '.workspace .composer, .workspace .composer:focus-within {',
            '  border: 1px solid #e3e3e8 !important;',
            '  box-shadow: 0 3px 16px rgba(0,0,0,0.02) !important;',
            '  outline: none !important; }',
            '.composer textarea, .composer textarea:focus,',
            '.composer textarea:focus-visible {',
            '  border: 0 !important; outline: 0 !important; box-shadow: none !important; }',
            '.status-dot, .mobile-session-option-status,',
            '.status-dot:focus, .status-dot:focus-visible,',
            '.mobile-session-option-status:focus,',
            '.mobile-session-option-status:focus-visible {',
            '  border: 0 !important; outline: none !important; box-shadow: none !important; }',
            '.mobile-session-option:focus, .mobile-session-option:focus-visible {',
            '  outline: none !important; box-shadow: none !important; }',
            // color-mix() is unsupported in some WebViews: the green halo
            // falls back to currentColor (black). Use literal pale colors.
            '.session-running-dot {',
            '  box-shadow: 0 0 0 3px rgba(33,129,71,0.12) !important; }',
            '.sidebar-filter-dot {',
            '  box-shadow: 0 0 0 2px rgba(0,113,227,0.15) !important; }',
            // Touch WebViews stick :hover/:active and draw a tap-highlight
            // square after a tap, leaving a pressed mark even after React clears
            // the toggle state. Suppress transient highlight pseudos on buttons
            // that are NOT genuinely selected. Real selected state uses
            // aria-pressed=true or .selected and keeps its highlight.
            '* { -webkit-tap-highlight-color: transparent !important; }',
            'button:hover:not(:disabled):not([aria-pressed="true"]):not(.selected),',
            'button:active:not(:disabled):not([aria-pressed="true"]):not(.selected),',
            '.icon-button:hover:not(:disabled):not([aria-pressed="true"]):not(.selected),',
            '.icon-button:active:not(:disabled):not([aria-pressed="true"]):not(.selected) {',
            '  background: transparent !important;',
            '  color: var(--muted) !important; }'
          ].join('');
          (document.head || document.documentElement).appendChild(s);
        })();
    """.trimIndent()

    // The page's full-screen button only hides the site toolbar via its own
    // immersive CSS; it cannot touch the native address bar drawn by this
    // shell. Detect the button by its icon DOM, not by localized text (the
    // deployed page labels it "全屏", the local source says "沉浸式查看").
    // Capture-phase click handling is deterministic: no React/timer timing.
    private val WEBVIEW_IMMERSIVE_BRIDGE_JS = """
        (function () {
          if (window.__rpiImmersiveBridge) return;
          window.__rpiImmersiveBridge = true;
          var nativeSet = function (on) {
            if (window.RpiNativeImmersive && window.RpiNativeImmersive.setImmersive) {
              window.RpiNativeImmersive.setImmersive(on);
            }
          };
          var isImmersive = function () { return !!document.querySelector('.workspace--immersive'); };
          var full = isImmersive(); // local mirror; never re-derived from DOM on scroll
          var hasIcon = function (btn, name) {
            var h = btn.innerHTML || '';
            return h.toLowerCase().indexOf(name.toLowerCase()) >= 0;
          };
          var clearPressed = function (btn) {
            if (!btn) return;
            try { btn.blur(); } catch (_) {}
            // WebView may keep :active stuck after a JS-intercepted click.
            // Dropping pointer events for one frame releases the pressed state,
            // then restoring it leaves the button fully interactive.
            btn.style.pointerEvents = 'none';
            setTimeout(function () { btn.style.pointerEvents = ''; }, 60);
          };
          var exitImmersive = function () {
            // The front end's toolbar maximize button only enters (setImmersive(true));
            // leaving is done by the immersive-exit button (setImmersive(false)).
            // Re-driving that control keeps React state and the native toolbar
            // in sync, so the button's selected highlight is cleared by React.
            var exitBtn = document.querySelector('.icon-button.immersive-exit');
            if (exitBtn) { exitBtn.click(); }
          };
          var setFull = function (on) { full = on; nativeSet(on); };
          document.addEventListener('click', function (e) {
            var t = e.target;
            if (!t || !t.closest) return;
            var btn = t.closest('button');
            if (!btn) return;
            var cls = btn.className ? String(btn.className) : '';
            // Explicit exit controls leave full screen.
            if (cls.indexOf('immersive-exit') >= 0 || hasIcon(btn, 'minimize')) {
              setFull(false);
              clearPressed(btn);
              return;
            }
            // The toolbar maximize button: first tap enters full screen (let the
            // front end's onClick run). A second tap while full must NOT re-enter;
            // stop the front end's setImmersive(true) and drive the exit control,
            // so React clears immersive and the selected highlight disappears.
            if (hasIcon(btn, 'maximize') && btn.closest('header.toolbar')) {
              if (full) {
                e.stopPropagation();
                e.preventDefault();
                exitImmersive();
                setFull(false);
                clearPressed(btn);
              } else {
                setFull(true);
              }
            }
          }, true);
          // Do NOT mirror DOM class changes here. The deployed front end may
          // not use `.workspace--immersive`; scrolling/streaming mutates the
          // DOM and would call nativeSet(false), dropping full screen.
          // Full-screen state is driven only by explicit button clicks.
          nativeSet(full);
        })();
    """.trimIndent()

    // The site leaves a "Failed to fetch" banner on screen after an SSE
    // network error even once the connection recovers: its EventSource onopen
    // restores status but never clears `error`/`connectionFailed`. Detect a
    // lingering network-error banner, probe a lightweight endpoint, and on
    // success tap the page's own "retry connection" button so it rebuilds the
    // stream and clears the stale banner itself (no CSS hiding, no data loss).
    private val WEBVIEW_NETERR_RECOVERY_JS = """
        (function () {
          if (window.__rpiNetErrRecovery) return;
          window.__rpiNetErrRecovery = true;
          var NET_RE = /failed to fetch|networkerror|load failed|network|timeout|timed out|econn/i;
          var probing = false;
          function banner() { return document.querySelector('.error-banner'); }
          function check() {
            var b = banner();
            if (!b || probing) return;
            var span = b.querySelector('span');
            var text = ((span && span.textContent) || b.textContent || '').trim();
            if (!NET_RE.test(text)) return;
            probing = true;
            var done = false;
            var ctrl = (typeof AbortController !== 'undefined') ? new AbortController() : null;
            var to = setTimeout(function () {
              if (!done) { done = true; if (ctrl) ctrl.abort(); probing = false; }
            }, 5000);
            // A resolved fetch (any HTTP status) proves the network is back;
            // only network-level failures reject. Cache is disabled so this is
            // a real probe, not the stale error that produced the banner.
            // The probe must hit the same place the page does: a site served
            // under a path prefix (/local on the cloud forwarder) reaches its
            // node only with that prefix, and the bare root belongs to another
            // node that being up says nothing about.
            var base = location.pathname.indexOf('/local') === 0 ? '/local' : '';
            fetch(base + '/api/v1/health', {
              signal: ctrl ? ctrl.signal : undefined,
              cache: 'no-store',
              headers: { 'x-rpi-web': '1' }
            }).then(function () {
              if (done) return;
              done = true; clearTimeout(to); probing = false;
              var cur = banner();
              if (!cur) return;
              // Retry rebuilds the SSE stream and the page clears error itself.
              // Fall back to dismiss if there is no retry button.
              var btn = cur.querySelector('.banner-action') || cur.querySelector('.icon-button');
              if (btn) btn.click();
            }).catch(function () {
              if (!done) { done = true; clearTimeout(to); probing = false; }
            });
          }
          setInterval(check, 4000);
        })();
    """.trimIndent()

    // Password managers only recognise a form as a sign-in form when it has
    // both a username and a password field. The site's login form has only a
    // password input, so WebView's autofill framework has no username to bind
    // a saved credential to and never offers one. Add a hidden username field
    // to that same form (the standard Chrome/WebView pattern for password-only
    // logins) and keep its value out of the site's submit handler. No password
    // is read, stored or injected here: filling stays entirely with the OS
    // password manager.
    private val WEBVIEW_AUTOFILL_LOGIN_JS = """
        (function () {
          if (window.__rpiAutofillLoginFix) return;
          window.__rpiAutofillLoginFix = true;
          var patched = new WeakSet();
          function patchForm(form) {
            if (!form || patched.has(form)) return;
            var pw = form.querySelector('input[type="password"][autocomplete~="current-password"], input[type="password"][name="password"]');
            if (!pw) return;
            patched.add(form);
            var user = form.querySelector('input[autocomplete~="username"], input[autocomplete~="email"], input[name="username" i], input[name="email" i]');
            if (!user) {
              user = document.createElement('input');
              user.type = 'text';
              user.name = 'username';
              user.autocomplete = 'username';
              user.setAttribute('aria-hidden', 'true');
              user.tabIndex = -1;
              user.style.position = 'absolute';
              user.style.left = '-9999px';
              user.style.width = '1px';
              user.style.height = '1px';
              user.style.opacity = '0';
              user.style.pointerEvents = 'none';
              form.insertBefore(user, pw);
            }
            // Keep the hidden username out of the site's form state. React's
            // controlled password field is untouched, so both autofill and
            // typing still reach the real onChange handler.
            form.addEventListener('submit', function () { user.value = ''; }, true);
          }
          function scan() {
            document.querySelectorAll('form').forEach(patchForm);
          }
          scan();
          new MutationObserver(scan).observe(document.documentElement, { childList: true, subtree: true });
        })();
    """.trimIndent()

    private lateinit var root: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var progress: ProgressBar
    private lateinit var errorPanel: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var emptyPanel: LinearLayout
    private lateinit var toolbarView: Toolbar
    private lateinit var siteStore: SiteStore
    private lateinit var siteForms: SiteForms
    private var web: WebView? = null
    private var immersiveMode = false
    /** The site's origin, or null while the user has no site yet. */
    private var origin: String? = ConfiguredOrigins.default
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var chooserLaunched = false
    private val popups = mutableSetOf<WebView>()
    private var pendingAudioPermission: PendingAudioPermission? = null
    private class PendingAudioPermission(
        val request: PermissionRequest,
        val expectedUrl: String?,
    )
    /** Export to public Downloads requested while the legacy storage
     *  permission was being asked for. */
    private var pendingDownloadsExport: DownloadEntry? = null
    private val preferences by lazy { getSharedPreferences(SiteStore.PREFERENCES, MODE_PRIVATE) }
    private var backCallback: OnBackInvokedCallback? = null
    private val dialogs = mutableSetOf<Dialog>()
    /** Sheets are dialogs with their own windows; at most one is open at a time. */
    private var sheet: BottomSheet? = null
    private var onSheetClosed: (() -> Unit)? = null
    /** The open sheet's own cleanup, run however the sheet closes. */
    private var sheetCleanup: (() -> Unit)? = null
    /** The latest probe result of a site, by origin, with when it was taken. */
    private val siteUp = java.util.concurrent.ConcurrentHashMap<String, Pair<Boolean, Long>>()
    private val probePool = java.util.concurrent.Executors.newFixedThreadPool(3)
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    /** Session to open once the page has loaded, set by a notification tap. */
    private var pendingSession: String? = null
    /** The settled download the toolbar has already announced. */
    private var lastDownloadMark = ""
    /** Lets the toolbar badge go when the activity is destroyed. */
    private var downloadsUnsubscribe: (() -> Unit)? = null
    private val bg get() = getColor(R.color.shell_background)
    private val textColor get() = getColor(R.color.shell_text)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        installCrashReport()
        siteStore = SiteStore(this)
        siteForms = SiteForms(this)
        ShellLanguage.set(siteStore.storedLanguage() ?: ShellLanguage.current)
        // The build's suggestion is only a first-run default: once the user
        // has sites of their own, the list and the stored choice decide.
        origin = siteStore.selectedOrigin()
        pendingSession = sessionExtra(intent)
        if (intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true) {
            intent.removeExtra(EXTRA_OPEN_DOWNLOADS)
            mainHandler.post { openDownloadsSheet() }
        }
        intent?.getStringExtra(EXTRA_OPEN_DOWNLOAD)?.let { id ->
            intent.removeExtra(EXTRA_OPEN_DOWNLOAD)
            mainHandler.post { openDownload(id) }
        }
        buildLayout()
        applySystemTheme()
        createWebView(state?.takeIf { it.getString("origin") == origin }?.getBundle("web"))
        watchDownloads()
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = OnBackInvokedCallback { navigateBack() }.also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun button(label: String, description: String, action: () -> Unit) = Button(this).apply {
        text = label
        contentDescription = description
        isAllCaps = false
        textSize = 14f
        minWidth = dp(48)
        minimumWidth = dp(48)
        setPadding(dp(8), 0, dp(8), 0)
        val ripple = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        setBackgroundResource(ripple.resourceId)
        setTextColor(textColor)
        setOnClickListener { action() }
    }

    private fun buildLayout() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            fitsSystemWindows = true
        }
        // No back button here: back is the system gesture, and the page has
        // its own controls for everything it shows.
        toolbarView = Toolbar(this, siteStore, this)
        root.addView(toolbarView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)))
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        errorPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(bg)
            visibility = View.GONE
        }
        errorText = TextView(this).apply { textSize = 16f; gravity = Gravity.CENTER }
        errorPanel.addView(errorText)
        errorPanel.addView(button(Strings[ShellLanguage.current, "refresh"], Strings[ShellLanguage.current, "refresh"]) { reload() })
        errorPanel.addView(button(Strings[ShellLanguage.current, "sites"], Strings[ShellLanguage.current, "site_switch"]) { openSiteMenu() })
        emptyPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            setBackgroundColor(bg)
            visibility = View.GONE
        }
        emptyPanel.addView(Style.text(this, Strings[ShellLanguage.current, "site_none"], 16f, textColor, weight = Style.Weight.MEDIUM))
        emptyPanel.addView(Style.text(this, Strings[ShellLanguage.current, "site_none_text"], 13f, Style.color(this, R.color.shell_muted)).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6); bottomMargin = dp(18)
            }
        })
        emptyPanel.addView(button(Strings[ShellLanguage.current, "site_add"], Strings[ShellLanguage.current, "site_add"]) { siteForms.addSite() })
        setContentView(root)
        // Target 35 enforces edge-to-edge. Keep both native toolbar and composer
        // outside system bars/IME; do not inject viewport or keyboard JavaScript.
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }
        root.requestApplyInsets()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(saved: Bundle? = null) {
        cancelFileCallback()
        cancelPendingAudioPermission()
        clearPopups()
        applyImmersiveMode(false)
        web?.let { old ->
            content.removeView(old)
            old.stopLoading()
            old.webChromeClient = null
            old.destroy()
        }
        web = object : WebView(this) {
            override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
                val ic = super.onCreateInputConnection(outAttrs)
                if (ic != null) {
                    val variation = outAttrs.inputType and EditorInfo.TYPE_MASK_VARIATION
                    val isPassword = variation == EditorInfo.TYPE_TEXT_VARIATION_PASSWORD ||
                        variation == EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == EditorInfo.TYPE_TEXT_VARIATION_WEB_PASSWORD
                    if (isPassword) {
                        // Report a plain-text field to the IME so the vendor's
                        // "secure keyboard" (which blocks the clipboard) is not
                        // triggered. The page keeps type="password", its mask,
                        // its form semantics and autocomplete=current-password.
                        // The shell never reads or stores the typed password.
                        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT
                        outAttrs.imeOptions = outAttrs.imeOptions and
                            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING.inv()
                        outAttrs.privateImeOptions = null
                    }
                }
                return ic
            }
        }.apply {
            setBackgroundColor(getColor(R.color.page_background))
            // The sign-in page's password field (autocomplete="current-password")
            // must stay visible to the system password manager. Never mark the
            // WebView IMPORTANT_FOR_AUTOFILL_NO — that would hide the field from
            // Android's autofill framework and break password-manager fill.
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = true // System picker content URIs, not arbitrary filesystem URLs.
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(true)
                mediaPlaybackRequiresUserGesture = true
                safeBrowsingEnabled = true
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            webViewClient = client()
            webChromeClient = chrome()
            addJavascriptInterface(object {
                @android.webkit.JavascriptInterface
                fun setImmersive(enabled: Boolean) {
                    runOnUiThread { applyImmersiveMode(enabled) }
                }
            }, "RpiNativeImmersive")
            setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
                if (this === web) handleDownload(url, userAgent, contentDisposition, mimeType, contentLength)
            }
        }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        content.removeAllViews()
        content.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(errorPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(emptyPanel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        errorPanel.visibility = View.GONE
        toolbarView.render()
        // With no site there is nothing to load: the page stays blank under
        // the empty state instead of showing a connection error.
        if (origin == null) {
            emptyPanel.visibility = View.VISIBLE
            return
        }
        val restored = saved?.let { web?.restoreState(it) }
        if (restored == null || !OriginPolicy.isInternal(web?.url ?: "", site)) web?.loadUrl("$site/")
        refreshStatus()
    }

    /** Asks the active site whether it answers, then colours the status dot. */
    private fun refreshStatus() {
        val target = origin ?: run { toolbarView.setStatus(SiteStatus.CHECKING); return }
        // Only a site with no result yet shows "checking": a known-good site
        // keeps its colour while it is asked again, instead of blinking.
        if (siteUp[target] == null) toolbarView.setStatus(SiteStatus.CHECKING)
        siteUp.remove(target)
        probe(Site(target)) { up ->
            // The site may have been switched while the probe was in flight.
            if (target == origin) toolbarView.setStatus(if (up) SiteStatus.ONLINE else SiteStatus.OFFLINE)
        }
    }

    /** The active origin; the web view is only used while one is set. */
    private val site: String get() = origin ?: ""

    private fun client() = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (view !== web) return true
            val url = request.url.toString()
            if (OriginPolicy.isInternal(url, site)) return false
            if (request.isForMainFrame && request.hasGesture()) confirmExternal(url)
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (view !== web) return
            if (!OriginPolicy.isInternal(url, site)) {
                view.stopLoading()
                showError(t("error_blocked"))
                return
            }
            errorPanel.visibility = View.GONE
            progress.visibility = View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (view !== web) return
            progress.visibility = View.INVISIBLE
            view.evaluateJavascript(WEBVIEW_UI_FIX_CSS, null)
            view.evaluateJavascript(WEBVIEW_IMMERSIVE_BRIDGE_JS, null)
            view.evaluateJavascript(WEBVIEW_NETERR_RECOVERY_JS, null)
            view.evaluateJavascript(WEBVIEW_AUTOFILL_LOGIN_JS, null)
            openPendingSession(view)
            CookieManager.getInstance().flush()
            refreshStatus()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (view === web && request.isForMainFrame) showError(t("error_load", error.errorCode))
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
            if (view === web && request.isForMainFrame && response.statusCode >= 400)
                showError(t("error_http", response.statusCode))
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel() // Never bypass TLS, even for custom nodes.
            if (view === web) showError(t("error_tls"))
        }
    }

    private fun chrome() = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, value: Int) {
            if (view !== web) return
            progress.progress = value
            progress.visibility = if (value < 100 && errorPanel.visibility != View.VISIBLE) View.VISIBLE else View.INVISIBLE
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val originUri = request.origin?.toString()
            val decision = MicrophonePermission.evaluate(
                trustedSite = site,
                pageUrl = web?.url,
                requestOrigin = originUri,
                resources = request.resources?.toList() ?: emptyList(),
                hasRuntimeAudioPermission = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
            )
            when (decision) {
                MicrophonePermission.Action.DENY -> request.deny()
                MicrophonePermission.Action.GRANT_AUDIO -> request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                MicrophonePermission.Action.REQUEST_RUNTIME_PERMISSION -> {
                    cancelPendingAudioPermission()
                    pendingAudioPermission = PendingAudioPermission(request, web?.url)
                    Toast.makeText(this@MainActivity, t("mic_permission_explain"), Toast.LENGTH_SHORT).show()
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), AUDIO_REQUEST)
                }
            }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            if (pendingAudioPermission?.request === request) {
                pendingAudioPermission?.request?.deny()
                pendingAudioPermission = null
            }
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (view !== web || !isUserGesture) {
                // Only the attached main WebView on a trusted origin may use the mic.
                return false
            }
            // A hit-test URL is not necessarily window.open's destination.
            // This unattached, network-blocked view captures the actual URL;
            // it never executes page script or becomes an authenticated window.
            val popup = WebView(this@MainActivity)
            popups.add(popup)
            popup.settings.apply {
                javaScriptEnabled = false
                domStorageEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(popup, false)
            var consumed = false
            fun destination(url: String) {
                if (consumed || Uri.parse(url).scheme == "about") return
                consumed = true
                popup.stopLoading()
                root.post {
                    if (popups.remove(popup)) popup.destroy()
                    if (view === web && !isFinishing && !isDestroyed) {
                        if (OriginPolicy.isInternal(url, site)) view.loadUrl(url)
                        else confirmExternal(url)
                    }
                }
            }
            popup.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(target: WebView, request: WebResourceRequest): Boolean {
                    destination(request.url.toString())
                    return true
                }
                override fun onPageStarted(target: WebView, url: String, favicon: Bitmap?) { destination(url) }
                override fun onReceivedError(target: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) destination(request.url.toString())
                }
                override fun shouldInterceptRequest(target: WebView, request: WebResourceRequest): WebResourceResponse {
                    if (request.isForMainFrame) runOnUiThread { destination(request.url.toString()) }
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                }
            }
            popup.webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            }
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: run {
                popups.remove(popup); popup.destroy(); return false
            }
            transport.webView = popup
            resultMsg.sendToTarget()
            root.postDelayed({ if (popups.remove(popup)) { popup.stopLoading(); popup.destroy() } }, 5000)
            return true
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            if (view !== web || !OriginPolicy.isInternal(view.url ?: "", site) || chooserLaunched) {
                callback.onReceiveValue(null)
                return true
            }
            cancelFileCallback()
            fileCallback = callback
            val accepted = params.acceptTypes.flatMap { it.split(',') }.mapNotNull { raw ->
                val type = raw.trim().lowercase()
                if (type.startsWith('.')) MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.drop(1))
                else type.takeIf { it.matches(Regex("[a-z0-9.+-]+/([a-z0-9.+-]+|\\*)")) }
            }.distinct().toTypedArray()
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = if (accepted.size == 1) accepted[0] else "*/*"
                if (accepted.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, accepted)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            return try {
                chooserLaunched = true
                @Suppress("DEPRECATION")
                startActivityForResult(intent, FILE_REQUEST)
                true
            } catch (_: ActivityNotFoundException) {
                chooserLaunched = false
                cancelFileCallback()
                Toast.makeText(this@MainActivity, "未找到系统文件选择器。", Toast.LENGTH_LONG).show()
                true
            }
        }
    }

    @Deprecated("System document picker callback, no persistent storage permission requested")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != FILE_REQUEST) return
        chooserLaunched = false
        val callback = fileCallback ?: return
        fileCallback = null
        val uris = if (resultCode == RESULT_OK) {
            val clips = data?.clipData
            (if (clips != null) (0 until minOf(clips.itemCount, 64)).map { clips.getItemAt(it).uri }
            else listOfNotNull(data?.data)).filter { it.scheme == "content" }.distinct().toTypedArray()
        } else emptyArray()
        callback.onReceiveValue(uris.takeIf { it.isNotEmpty() })
    }

    private fun cancelFileCallback() { fileCallback?.onReceiveValue(null); fileCallback = null }

    private fun cancelPendingAudioPermission() {
        val pending = pendingAudioPermission
        pendingAudioPermission = null
        if (pending != null) {
            try { pending.request.deny() } catch (_: Exception) { }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == STORAGE_REQUEST) {
            val pending = pendingDownloadsExport
            pendingDownloadsExport = null
            if (pending != null) {
                if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                    exportAndShowInFileManager(pending)
                } else {
                    Toast.makeText(this, t("open_with_export_failed"), Toast.LENGTH_LONG).show()
                }
            }
            return
        }
        if (requestCode != AUDIO_REQUEST) return
        val pending = pendingAudioPermission
        pendingAudioPermission = null
        if (pending == null) return
        val granted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        val stillTrusted = web?.url == pending.expectedUrl &&
            MicrophonePermission.evaluate(
                trustedSite = site,
                pageUrl = web?.url,
                requestOrigin = pending.request.origin?.toString(),
                resources = listOf(MicrophonePermission.RESOURCE_AUDIO_CAPTURE),
                hasRuntimeAudioPermission = true,
            ) == MicrophonePermission.Action.GRANT_AUDIO
        if (granted && stillTrusted) {
            pending.request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
        } else {
            pending.request.deny()
            if (!granted) Toast.makeText(this, t("mic_permission_denied"), Toast.LENGTH_LONG).show()
        }
    }

    private fun applyImmersiveMode(enabled: Boolean) {
        if (immersiveMode == enabled) return
        immersiveMode = enabled
        toolbarView.visibility = if (enabled) View.GONE else View.VISIBLE
        progress.visibility = if (enabled) View.GONE else View.INVISIBLE
        applySystemTheme()
    }

    private fun showError(message: String) {
        progress.visibility = View.INVISIBLE
        emptyPanel.visibility = View.GONE
        errorText.text = t("error_with_hint", message, t("error_hint"))
        errorPanel.visibility = View.VISIBLE
    }

    private fun reload() {
        errorPanel.visibility = View.GONE
        val view = web ?: return
        if (OriginPolicy.isInternal(view.url ?: "", site)) view.reload() else origin?.let { view.loadUrl("$it/") }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Update the Activity theme before WebView receives the configuration:
        // its prefers-color-scheme derives from android:isLightTheme.
        theme.applyStyle(R.style.AppTheme, true)
        super.onConfigurationChanged(newConfig)
        applySystemTheme()
    }

    @Suppress("DEPRECATION")
    private fun applySystemTheme() {
        val light = resources.getBoolean(R.bool.light_system_bars)
        window.statusBarColor = bg
        window.navigationBarColor = if (Build.VERSION.SDK_INT >= 27 || !light) bg else Color.rgb(51, 51, 51)
        var flags = window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        if (light) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (Build.VERSION.SDK_INT >= 27) {
            flags = flags and View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR.inv()
            if (light) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        window.decorView.systemUiVisibility = flags
        window.setBackgroundDrawableResource(R.color.shell_background)
        root.setBackgroundColor(bg)
        errorPanel.setBackgroundColor(bg)
        tintLegacy(errorPanel)
        tintLegacy(emptyPanel)
        val accent = ColorStateList.valueOf(getColor(R.color.shell_accent))
        progress.progressTintList = accent
        web?.setBackgroundColor(getColor(R.color.page_background))
        dialogs.toList().forEach(::tintDialog)
    }

    /**
     * Colours the views that predate the toolbar's own styling: the error
     * panel and the browser hand-off dialog. The toolbar and the sheets carry
     * their colours themselves and are never touched by this.
     */
    private fun tintLegacy(view: View) {
        if (view is TextView) {
            view.setTextColor(textColor)
            if (view is Button) {
                val ripple = android.util.TypedValue()
                theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                view.setBackgroundResource(ripple.resourceId)
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) tintLegacy(view.getChildAt(i))
    }

    private fun tintDialog(dialog: Dialog) {
        dialog.window?.let(::tintDialogWindow)
    }

    private fun tintDialogWindow(window: android.view.Window) {
        window.statusBarColor = bg
        window.navigationBarColor = bg
        tintLegacy(window.decorView)
    }

    private fun showDialog(dialog: AlertDialog) {
        dialog.setOnDismissListener { dialogs.remove(dialog) }
        dialogs.add(dialog)
        dialog.show()
        tintDialog(dialog)
    }

    /**
     * A download the WebView cannot render itself. The page's attachment
     * links point at the trusted site; those are fetched by the shell with
     * the WebView's session cookie. Anything else — another origin, a
     * `blob:` URL the system cannot reach — keeps the old behaviour, so a
     * link can never pull the shell's cookie off the site.
     */
    private fun handleDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
    ) {
        if (url.startsWith("blob:", ignoreCase = true)) return
        val trusted = origin
        if (trusted == null || !OriginPolicy.isInternal(url, trusted)) {
            confirmExternal(url)
            return
        }
        val entry = Downloads.of(this).enqueue(url, userAgent, contentDisposition, mimeType, contentLength, trusted)
        if (entry == null) {
            confirmExternal(url)
            return
        }
        // No toast: the toolbar's download button carries the state itself
        // (a filling ring, then a tick or a cross), and the list is behind it.
    }

    /**
     * Shows the shell's own "open with" picker for a finished download.
     *
     * Not `startActivity(ACTION_VIEW)`: that hands the file to the system
     * chooser, whose list is whatever registered the MIME type — mail clients
     * and generic text viewers for markdown or Python, never the file
     * manager (see [OpenWith]). The picker keeps those apps and puts the
     * file manager on top.
     */
    override fun open(entry: DownloadEntry) {
        if (Downloads.of(this).fileFor(entry.id) == null) {
            Toast.makeText(this, t("download_error_interrupted"), Toast.LENGTH_LONG).show()
            return
        }
        OpenWithSheet(this, entry, this).show()
    }

    /** Copies the file to public Downloads and shows it in the file manager. */
    override fun openInFileManager(entry: DownloadEntry) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadsExport = entry
            Toast.makeText(this, t("open_with_storage_permission"), Toast.LENGTH_LONG).show()
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), STORAGE_REQUEST)
            return
        }
        exportAndShowInFileManager(entry)
    }

    private fun exportAndShowInFileManager(entry: DownloadEntry) {
        val downloads = Downloads.of(this)
        val file = downloads.fileFor(entry.id)
        if (file == null) {
            Toast.makeText(this, t("download_error_interrupted"), Toast.LENGTH_LONG).show()
            return
        }
        val mime = downloads.mimeType(entry.id)
        // The copy runs off the main thread: a large attachment copied to
        // public storage must not freeze the sheet that asked for it.
        Thread({
            val exported = try {
                OpenWith.exportToDownloads(this, file, entry.name, mime)
            } catch (_: java.io.IOException) {
                null
            } catch (_: java.lang.SecurityException) {
                null
            }
            mainHandler.post {
                if (exported == null) {
                    Toast.makeText(this, t("open_with_export_failed"), Toast.LENGTH_LONG).show()
                    return@post
                }
                for (intent in OpenWith.showInFileManager(this, exported, mime)) {
                    try {
                        startActivity(intent)
                        return@post
                    } catch (_: ActivityNotFoundException) {
                    } catch (_: java.lang.SecurityException) {
                    }
                }
                Toast.makeText(this, t("open_with_file_manager_failed"), Toast.LENGTH_LONG).show()
            }
        }, "rpi-export-download").apply { isDaemon = true; start() }
    }

    /** Hands the private copy to one app the picker listed. */
    override fun openWith(entry: DownloadEntry, target: OpenWith.Target.App) {
        val downloads = Downloads.of(this)
        if (downloads.fileFor(entry.id) == null) {
            Toast.makeText(this, t("download_error_interrupted"), Toast.LENGTH_LONG).show()
            return
        }
        val uri = downloads.uriFor(entry.id)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, downloads.mimeType(entry.id))
            clipData = ClipData.newUri(contentResolver, entry.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setClassName(target.info.activityInfo.packageName, target.info.activityInfo.name)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, t("download_no_viewer"), Toast.LENGTH_LONG).show()
        }
    }

    /** Hands a finished download to the system share sheet. */
    override fun share(entry: DownloadEntry) {
        val downloads = Downloads.of(this)
        if (downloads.fileFor(entry.id) == null) {
            Toast.makeText(this, t("download_error_interrupted"), Toast.LENGTH_LONG).show()
            return
        }
        val uri = downloads.uriFor(entry.id)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = downloads.mimeType(entry.id)
            putExtra(Intent.EXTRA_STREAM, uri)
            // Some share targets read the name from the clip label rather than
            // the URI or the provider, so carry it on every path.
            clipData = ClipData.newUri(contentResolver, entry.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(intent, entry.name))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, t("download_no_viewer"), Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmExternal(url: String) {
        if (!OriginPolicy.isBrowserLink(url)) {
            Toast.makeText(this, t("unsupported_link"), Toast.LENGTH_LONG).show()
            return
        }
        val target = Uri.parse(url).normalizeScheme()
        val warning = if (OriginPolicy.isHttps(url)) "" else "\n\n" + t("open_external_plain")
        AlertDialog.Builder(this)
            .setTitle(t("open_external_title"))
            .setMessage(t("open_external_text", "${target.scheme}://${target.authority}") + warning)
            .setNegativeButton(t("cancel"), null)
            .setPositiveButton(t("open_external")) { _, _ ->
                val view = Intent(Intent.ACTION_VIEW, target).addCategory(Intent.CATEGORY_BROWSABLE)
                // HarmonyOS routes an implicit http(s) VIEW intent to its
                // search app instead of the default browser; target the
                // resolved default package explicitly (see ExternalBrowser).
                // An unresolvable URL keeps the implicit path and its
                // ActivityNotFoundException toast.
                ExternalBrowser.packageName(view) {
                    packageManager.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
                }?.let(view::setPackage)
                try { startActivity(view) }
                catch (_: ActivityNotFoundException) { Toast.makeText(this, t("no_browser"), Toast.LENGTH_SHORT).show() }
            }.create().let(::showDialog)
    }

    // ---- SheetHost: what the bottom sheets ask of the activity --------------

    override val store: SiteStore get() = siteStore

    override fun sheetContext(): Context = this

    override fun showSheet(body: View, onDismissed: (() -> Unit)?) {
        if (isDestroyed || isFinishing) return
        closeSheets()
        // A re-shown sheet must never meet a stale parent; normally there is
        // none, this is the guard for every other path.
        (body.parent as? android.view.ViewGroup)?.removeView(body)
        val dialog = BottomSheet(this)
        dialog.content(body)
        // Two callbacks with different owners: the sheet's own cleanup must
        // run however it closes, while the continuation belongs to whatever
        // closed it (`closeSheets(onClosed = …)` replaces only that one).
        sheetCleanup = onDismissed
        dialog.setOnDismissListener {
            if (sheet === dialog) {
                sheet = null
                sheetCleanup?.also { sheetCleanup = null }?.invoke()
            }
            onSheetClosed?.also { onSheetClosed = null }?.invoke()
        }
        sheet = dialog
        onSheetClosed = null
        dialog.show()
    }

    override fun closeSheets(onClosed: (() -> Unit)?) {
        val open = sheet
        if (open == null) { onClosed?.let { mainHandler.post(it) }; return }
        if (!open.isShowing) {
            // Already out of the window: nothing will fire a callback, so the
            // caller's continuation is posted rather than lost.
            sheet = null
            sheetCleanup?.also { sheetCleanup = null }?.invoke()
            onClosed?.let { mainHandler.post(it) }
            return
        }
        onClosed?.let { onSheetClosed = it }
        open.dismiss()
    }

    /** Stores the choice and connects to it in one step. */
    override fun connectTo(site: Site) {
        if (site.origin == origin) return
        connectToOrigin(site.origin)
    }

    /** Stores the choice and connects to it in one step. */
    private fun connectToOrigin(target: String) {
        if (!siteStore.select(target)) { Toast.makeText(this, t("site_saved_fail"), Toast.LENGTH_LONG).show(); return }
        origin = target
        siteUp.clear()
        emptyPanel.visibility = View.GONE
        toolbarView.render()
        toolbarView.setStatus(SiteStatus.CHECKING)
        createWebView()
        // Session alerts belong to the site that is now active.
        SessionWatch.start(this, target)
    }

    /** The first site becomes the connection; later ones only join the list. */
    override fun siteAdded(raw: String) {
        if (origin != null) return
        OriginPolicy.normalize(raw)?.let { connectToOrigin(it) }
    }

    /** Removing the active site moves to [next], or back to no site. */
    override fun siteRemoved(site: Site, next: String?) {
        if (site.origin != origin) return
        if (next != null) { connectToOrigin(next); return }
        // The last site is gone: nothing left to watch, and nothing to load.
        origin = null
        SessionWatch.stop(this)
        errorPanel.visibility = View.GONE
        emptyPanel.visibility = View.VISIBLE
        toolbarView.render()
        // The old page is torn down: a site added later is a new connection.
        web?.let { content.removeView(it); it.stopLoading(); it.webChromeClient = null; it.destroy() }
        web = null
    }

    override fun storageFailed() {
        Toast.makeText(this, t("storage_error"), Toast.LENGTH_LONG).show()
    }

    /**
     * Asks a site whether it is up. A result is reused for a few seconds
     * only: opening a sheet probes every row, and the same rows are asked
     * again when the sheet reopens after a rename, but a dot must still go
     * grey when a site goes down.
     */
    override fun probe(site: Site, done: (Boolean) -> Unit) {
        siteUp[site.origin]?.let { (up, at) ->
            if (System.currentTimeMillis() - at < PROBE_FRESH_MS) { mainHandler.post { done(up) }; return }
        }
        probePool.execute {
            val up = SiteProbe.reachable(site.origin)
            siteUp[site.origin] = up to System.currentTimeMillis()
            mainHandler.post { done(up) }
        }
    }

    override fun toolbarChanged() {
        toolbarView.render()
    }

    /** Carries the language into the page, which reads it once at start-up. */
    override fun reloadPage() {
        val view = web ?: return
        val internal = origin?.let { OriginPolicy.isInternal(view.url ?: "", it) } == true
        if (internal) view.evaluateJavascript(ShellLanguage.pageScript(), null)
        reload()
    }

    // ---- ToolbarActions ----------------------------------------------------

    override fun openSiteMenu() = SiteMenuSheet(this, siteForms).show()
    override fun openSettings() = SettingsSheet(this, siteForms).show()
    override fun refresh() = reload()
    override fun openDownloads() = openDownloadsSheet()

    private fun openDownloadsSheet() {
        // Looking at the list is the acknowledgement the badge was waiting for.
        toolbarView.acknowledgeDownloads()
        DownloadsSheet(this, this).show()
    }

    /** The picker for one download, from a notification's "Open"; the list when it is gone. */
    private fun openDownload(id: String) {
        val entry = Downloads.of(this).list().firstOrNull { it.id == id && it.state == DownloadState.DONE }
        if (entry == null) openDownloadsSheet() else open(entry)
    }

    /**
     * Keeps the toolbar's download button in step with the download list, so
     * a finished file leaves a mark on the icon itself: the list lives behind
     * the button, and without this nothing on screen said whether a download
     * had arrived.
     */
    private fun watchDownloads() {
        val downloads = Downloads.of(this)
        // Whatever settled before this launch is old news: the icon starts at
        // rest instead of announcing the last file again on every start.
        lastDownloadMark = downloads.list()
            .filter { !it.isActive }
            .maxByOrNull { it.createdAt }
            ?.let { "${it.createdAt}:${it.state}" }
            ?: ""
        // Downloads outlive the activity, so the subscription has to let go.
        downloadsUnsubscribe?.invoke()
        downloadsUnsubscribe = downloads.subscribe { renderDownloadState(downloads) }
        renderDownloadState(downloads)
    }

    /**
     * Redraws the toolbar badge from the list. Runs on worker threads as well
     * as the main one, so the view work is posted.
     *
     * The badge only reacts to a change it has not announced yet: a tick or a
     * cross pops in and then settles back to the arrow, so a later callback
     * with nothing new must leave it alone rather than clear it.
     */
    private fun renderDownloadState(downloads: Downloads) {
        val entries = downloads.list()
        val active = entries.firstOrNull { it.isActive }
        val settled = entries.filter { !it.isActive }.maxByOrNull { it.createdAt }
        mainHandler.post {
            if (isFinishing || isDestroyed) return@post
            if (active != null) {
                if (active.totalBytes > 0) {
                    toolbarView.setDownloadProgress(active.bytes.toFloat() / active.totalBytes)
                } else {
                    toolbarView.setDownloadActive()
                }
                return@post
            }
            if (settled == null) return@post
            // A retry keeps the entry's creation time, so the state is part of
            // the mark: a retried download that now succeeds announces itself.
            val mark = "${settled.createdAt}:${settled.state}"
            if (mark == lastDownloadMark) return@post
            lastDownloadMark = mark
            when (settled.state) {
                // Cancelling was the user's own doing: nothing to announce.
                DownloadState.CANCELLED -> Unit
                DownloadState.DONE -> toolbarView.setDownloadFinished()
                else -> toolbarView.setDownloadFailed()
            }
        }
    }

    private fun t(key: String, vararg args: Any?): String = Strings.format(ShellLanguage.current, key, *args)

    /**
     * A diagnostic for the crash after a site rename or removal: the dialog
     * carries the exception class and message, with the full stack on copy,
     * so the next one can be fixed from evidence instead of guessed.
     *
     * The default handler still runs, so the app dies as usual once the user
     * has read the dialog.
     */
    private fun installCrashReport() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val text = buildString {
                append(error.javaClass.name).append(": ").append(error.message).append('\n')
                error.stackTrace.take(14).forEach { append("  at ").append(it.toString()).append('\n') }
            }
            runCatching { openFileOutput(CRASH_LOG, MODE_APPEND).use { it.write(text.toByteArray()) } }
            // A dialog can only come from the main thread; a background
            // crash still writes its stack, then dies as usual.
            if (thread !== android.os.Looper.getMainLooper().thread) {
                previous?.uncaughtException(thread, error)
                return@setDefaultUncaughtExceptionHandler
            }
            runCatching {
                AlertDialog.Builder(this)
                    .setTitle(t("crash_title"))
                    .setMessage(text.take(600))
                    .setPositiveButton(t("crash_copy")) { _, _ ->
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("crash", text))
                        Toast.makeText(this, t("crash_copied"), Toast.LENGTH_SHORT).show()
                    }
                    .setOnDismissListener { previous?.uncaughtException(thread, error) }
                    .create().also { dialogs.add(it) }
                    .show()
            }.onFailure { previous?.uncaughtException(thread, error) }
        }
    }

    private fun navigateBack() {
        cancelPendingAudioPermission()
        if (errorPanel.visibility == View.VISIBLE) errorPanel.visibility = View.GONE
        // No site yet: the empty state is the whole app, so back leaves it.
        if (origin == null) { finish(); return }
        if (immersiveMode) {
            // Full screen is toggled only by the page's full-screen button.
            // Ignore back gestures here: an edge swipe while scrolling content
            // would otherwise drop full screen. Tap the same button to exit.
            return
        }
        if (web?.canGoBack() == true) web?.goBack() else finish()
    }

    @Deprecated("API 33+ uses OnBackInvokedCallback")
    override fun onBackPressed() { navigateBack() }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("origin", origin)
        outState.putBundle("web", Bundle().also { web?.saveState(it) })
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        web?.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web?.onResume()
        refreshStatus()
        requestNotificationPermission()
        // Returning to the app is the moment the phone most likely lets a
        // background app run again. Ask the watch to read now and refresh the
        // standing notification; if the service is gone, do the one read here
        // so runs that settled while the system held the app back are caught up.
        origin?.let { target ->
            if (!SessionWatchService.poke()) {
                Thread({ SessionNotifier.checkOnce(applicationContext, target) }, "rpi-session-resume-check")
                    .apply { isDaemon = true }.start()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Keeps running while the app is in the background: the point is to
        // report sessions that finish while the app is not on screen.
        origin?.let { SessionWatch.start(this, it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) openDownloadsSheet()
        intent.getStringExtra(EXTRA_OPEN_DOWNLOAD)?.let { openDownload(it) }
        sessionExtra(intent)?.let { id ->
            val current = origin
            if (current != null && web?.url != null && OriginPolicy.isInternal(web?.url ?: "", current)) openSession(id)
            else pendingSession = id
        }
    }

    private fun sessionExtra(intent: Intent?): String? =
        intent?.getStringExtra(EXTRA_OPEN_SESSION)?.takeIf { SESSION_ID.matches(it) }

    private fun openPendingSession(view: WebView) {
        val id = pendingSession ?: return
        pendingSession = null
        openSession(id)
    }

    /** The page selects a session from the `session` query parameter. */
    private fun openSession(id: String) {
        val url = web?.url ?: return
        val target = Uri.parse(url).buildUpon().apply {
            path(if (site.endsWith("/local")) "/local/" else "/")
            query(null)
            fragment(null)
            appendQueryParameter("session", id)
        }.build()
        web?.loadUrl(target.toString())
    }

    /**
     * Asks once for notification access. Asking again after a refusal is
     * ignored by the system until the user changes it in settings, and would
     * only show a pointless prompt; a short note points there instead.
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            // The session watch posts its standing notification from a
            // foreground service; the permission can arrive after the watch
            // was started. Re-assert the foreground notification so the
            // service is not left with a suppressed/channel-less notice.
            origin?.let { origin ->
                if (!SessionWatchService.poke()) {
                    SessionWatch.start(this, origin)
                }
            }
            return
        }
        if (!preferences.getBoolean(NOTIFICATION_ASKED, false)) {
            Toast.makeText(this, R.string.session_notification_permission, Toast.LENGTH_LONG).show()
            preferences.edit().putBoolean(NOTIFICATION_ASKED, true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
        } else if (preferences.getBoolean(NOTIFICATION_REMINDER, true)) {
            // One reminder on the next launch, then leave the user alone.
            preferences.edit().putBoolean(NOTIFICATION_REMINDER, false).apply()
            Toast.makeText(this, R.string.session_notification_denied, Toast.LENGTH_LONG).show()
        }
    }

    private fun clearPopups() {
        popups.forEach { it.stopLoading(); it.destroy() }
        popups.clear()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        sheet?.dismiss()
        sheet = null
        sheetCleanup?.also { sheetCleanup = null }?.invoke()
        dialogs.toList().forEach { it.dismiss() }
        probePool.shutdownNow()
        downloadsUnsubscribe?.invoke()
        downloadsUnsubscribe = null
        cancelFileCallback()
        cancelPendingAudioPermission()
        clearPopups()
        web?.let { content.removeView(it); it.stopLoading(); it.webChromeClient = null; it.destroy() }
        web = null
        super.onDestroy()
    }

    companion object {
        private const val FILE_REQUEST = 701
        /** Full stacks of the crashes this diagnostic build caught. */
        private const val CRASH_LOG = "crashlog.txt"
        /** How long a site's probe result may be reused. */
        private const val PROBE_FRESH_MS = 5_000L
        /** Two sign-in attempts may not crowd each other (seconds). */
        private const val SIGN_IN_COOLDOWN_MS = 5_000L
        private const val NOTIFICATION_REQUEST = 702
        private const val AUDIO_REQUEST = 703
        private const val STORAGE_REQUEST = 704
        private const val NOTIFICATION_ASKED = "notification_asked"
        private const val NOTIFICATION_REMINDER = "notification_reminder"
        /** Set on the launch intent to open a specific session. */
        const val EXTRA_OPEN_SESSION = "app.webrpi.shell.EXTRA_OPEN_SESSION"
        /** Set on the launch intent from a download notification: opens the list. */
        const val EXTRA_OPEN_DOWNLOADS = "app.webrpi.shell.EXTRA_OPEN_DOWNLOADS"
        /** Set on the launch intent from a download notification's "Open": shows the picker for that download. */
        const val EXTRA_OPEN_DOWNLOAD = "app.webrpi.shell.EXTRA_OPEN_DOWNLOAD"
        private val SESSION_ID = Regex("[A-Za-z0-9_-]{1,128}")
    }
}
