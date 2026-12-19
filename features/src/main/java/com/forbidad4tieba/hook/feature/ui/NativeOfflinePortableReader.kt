package com.forbidad4tieba.hook.feature.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.SeekBar
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.forbidad4tieba.hook.config.NativeOfflineReaderPreferences
import com.forbidad4tieba.hook.feature.ui.NativeOfflineThreadExportArchive.ReaderScreenKind
import com.forbidad4tieba.hook.symbol.model.NativeOfflineTrialLink
import com.forbidad4tieba.hook.symbol.model.TiebaProfileNavigation
import com.forbidad4tieba.hook.symbol.model.TiebaReaderIcons
import com.forbidad4tieba.hook.ui.UiText
import com.forbidad4tieba.hook.ui.UiText.NativeOfflineTrial as Text
import com.forbidad4tieba.hook.ui.UiStyle
import com.forbidad4tieba.hook.ui.SETTINGS_VALUE_TEXT_SP
import com.forbidad4tieba.hook.ui.SETTINGS_INPUT_TEXT_SP
import com.forbidad4tieba.hook.ui.applySettingsRowDescriptionStyle
import com.forbidad4tieba.hook.ui.applySettingsRowTitleStyle
import com.forbidad4tieba.hook.ui.dialogThemeFor
import com.forbidad4tieba.hook.ui.setSettingsTitle
import com.forbidad4tieba.hook.ui.settingsDialogPadding
import com.forbidad4tieba.hook.ui.settingsDialogContentTopPadding
import com.forbidad4tieba.hook.ui.settings.SettingsSliderChangeListener
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.createSettingsInputBackground
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.doAfterTextChanged
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.prepareSettingsDialogWindowForInput
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.prepareSettingsInputForKeyboard
import com.forbidad4tieba.hook.ui.settings.SettingsInputViews.showSettingsKeyboard
import com.forbidad4tieba.hook.ui.showSettingsDialog
import java.io.InputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

internal object NativeOfflinePortableReader {
    private const val AUTHORITY = "appassets.androidplatform.net"
    private val imageTypes = mapOf("jpg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp")
    private val responseHeaders = mapOf("Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")

    fun show(
        activity: Activity,
        document: NativeOfflineThreadExportArchive.ReaderDocument,
        isCurrent: () -> Boolean,
        worker: ExecutorService,
        profileNavigation: TiebaProfileNavigation?,
        initialFont: Int = 100,
        saveFont: (Int) -> Unit = {},
        onFailure: () -> Unit,
    ) {
        val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val theme = if (night) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar
        val dialog = Dialog(activity, theme)
        val context = dialog.context
        val web = WebView(context)
        val webSlot = FrameLayout(context).apply { addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val surfaces = FrameLayout(context).apply { addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) }
        var subfloors: NativeOfflineReaderSubfloors? = null
        val toolbar = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun dp(value: Int) = (value * context.resources.displayMetrics.density + .5f).toInt()
        // Tieba can override its density while WebView keeps the display's CSS pixel ratio.
        val readerScript = "document.documentElement.style.setProperty('--reader-thumbnail', (${dp(80)} / window.devicePixelRatio) + 'px');\n" +
            "document.documentElement.style.setProperty('--reader-host-density', '${context.resources.displayMetrics.density}');\n" +
            NativeOfflineReaderScript.source
        val back = NativeOfflineReaderNavigationIcon(context).apply {
            contentDescription = Text.PORTABLE_BACK
            isFocusable = true
        }
        val morePen = Paint(Paint.ANTI_ALIAS_FLAG)
        val moreIcon = TiebaReaderIcons.more(context)
        val more = object : View(context) {
            override fun onDraw(canvas: Canvas) {
                val center = width / 2f
                val size = dp(39)
                if (moreIcon != null) {
                    val left = (width - size) / 2
                    val top = (height - size) / 2
                    moreIcon.setBounds(left, top, left + size, top + size)
                    moreIcon.draw(canvas)
                } else {
                    val unit = size / 44f
                    for (offset in -1..1) canvas.drawCircle(center + unit * 8.5f * offset, height / 2f, unit * 1.5f, morePen)
                }
            }
        }.apply {
            contentDescription = Text.MORE
            isFocusable = true
        }
        var fontPercent = initialFont
        val title = TextView(context).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER_VERTICAL
            includeFontPadding = false
            typeface = Typeface.DEFAULT_BOLD
            if (Build.VERSION.SDK_INT >= 28) setAccessibilityHeading(true)
        }
        val forumPill = GradientDrawable().apply { cornerRadius = dp(13).toFloat() }
        val titleSlot = FrameLayout(context).apply {
            addView(title, FrameLayout.LayoutParams(WRAP_CONTENT, dp(26), Gravity.START or Gravity.CENTER_VERTICAL))
        }
        val open = AtomicBoolean(true)
        var inputPrompt: AlertDialog? = null
        var linkLaunchedAt: Long? = null
        var retainOnStop = false
        fun isActive() = open.get() && isCurrent()
        val photos = NativeOfflineReaderPhotos(activity, web, webSlot, worker, ::isActive) {
            web.loadUrl("https://$AUTHORITY$it")
        }
        fun openLink(link: NativeOfflineTrialLink) {
            if (!hasNetwork(activity)) {
                Toast.makeText(activity, Text.PORTABLE_LINK_OFFLINE, Toast.LENGTH_SHORT).show()
                return
            }
            linkLaunchedAt = SystemClock.elapsedRealtime()
            try {
                when (link) {
                    is NativeOfflineTrialLink.User -> checkNotNull(profileNavigation).run { open(userConfig(activity, link.id)) }
                    is NativeOfflineTrialLink.Portrait -> checkNotNull(profileNavigation).run { open(portraitConfig(activity, link.value)) }
                    is NativeOfflineTrialLink.Web -> activity.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(link.uri.toASCIIString())).addCategory(Intent.CATEGORY_BROWSABLE),
                    )
                }
            } catch (_: Exception) {
                linkLaunchedAt = null
                Toast.makeText(activity, Text.PORTABLE_LINK_FAILED, Toast.LENGTH_SHORT).show()
            }
        }
        fun updateScreen(path: String) {
            val screen = document.screen(path) ?: return
            val photo = screen.kind == ReaderScreenKind.PHOTO
            val dark = night || photo
            val background = when {
                photo -> Color.BLACK
                night -> 0xff191919.toInt()
                else -> Color.WHITE
            }
            val foreground = if (dark) 0xffeeeeee.toInt() else 0xff000311.toInt()
            val forum = screen.kind == ReaderScreenKind.THREAD && screen.title != Text.PORTABLE_TITLE
            title.text = screen.title
            title.textSize = if (photo) 14f else if (forum) 14f else 16f
            title.setTextColor(foreground)
            forumPill.setColor(if (dark) 0xff282a31.toInt() else 0xfff5f6fa.toInt())
            title.background = forumPill.takeIf { forum }
            val inset = if (forum) dp(11) else 0
            title.setPaddingRelative(inset, 0, inset, 0)
            back.color = foreground
            val iconColor = if (dark) foreground else 0xff272829.toInt()
            morePen.color = iconColor
            moreIcon?.setTint(iconColor)
            more.invalidate()
            more.visibility = if (photo) View.GONE else View.VISIBLE
            toolbar.setBackgroundColor(background)
            web.setBackgroundColor(background)
            updateSystemBars(dialog, background, dark)
            photos.update(document.photo(path))
        }

        fun goBack() {
            subfloors?.let { it.back(); return }
            if (isActive()) {
                val history = web.copyBackForwardList()
                fun kind(index: Int) = history.getItemAtIndex(index)?.url?.let(Uri::parse)?.encodedPath?.let(document::screen)?.kind
                val current = kind(history.currentIndex)
                // Reloads for sorting, pagination and viewing adjacent images stay on the same screen.
                val previous = (history.currentIndex - 1 downTo 0).firstOrNull { kind(it) != current }
                if (previous != null) {
                    web.goBackOrForward(previous - history.currentIndex)
                    return
                }
            }
            dialog.dismiss()
        }
        val backCallback = if (Build.VERSION.SDK_INT >= 33) OnBackInvokedCallback { goBack() } else null
        val lifecycle = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStopped(owner: Activity) {
                if (owner === activity && !retainOnStop) dialog.dismiss()
            }
            override fun onActivityDestroyed(owner: Activity) { if (owner === activity) dialog.dismiss() }
            override fun onActivityCreated(owner: Activity, state: Bundle?) = Unit
            override fun onActivitySaveInstanceState(owner: Activity, state: Bundle) = Unit
            override fun onActivityStarted(owner: Activity) = Unit
            override fun onActivityResumed(owner: Activity) {
                if (owner === activity) {
                    retainOnStop = false
                    if (!isActive()) dialog.dismiss()
                }
            }
            override fun onActivityPaused(owner: Activity) {
                if (owner === activity) {
                    retainOnStop = linkLaunchedAt?.let { SystemClock.elapsedRealtime() - it < 3000 } == true
                    linkLaunchedAt = null
                }
            }
        }
        fun close() {
            if (!open.getAndSet(false)) return
            inputPrompt?.dismiss()
            if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
                dialog.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(backCallback)
            }
            activity.application.unregisterActivityLifecycleCallbacks(lifecycle)
            subfloors?.dismiss()
            photos.close()
            document.close()
            webSlot.removeView(web)
            web.destroy()
        }

        fun resetGaps() = web.evaluateJavascript("window.readerResetGaps && window.readerResetGaps()", null)
        fun showFontSlider() {
            val range = NativeOfflineReaderPreferences.fontSizes
            val density = context.resources.displayMetrics.density
            val tokens = UiStyle.tokens(context)
            val padding = settingsDialogPadding(density)
            val label = TextView(context).apply {
                text = Text.readerFontPercent(fontPercent)
                textSize = SETTINGS_VALUE_TEXT_SP
                typeface = Typeface.DEFAULT_BOLD
                includeFontPadding = false
                setTextColor(tokens.accent)
            }
            val header = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = Text.READER_FONT_SCALE
                    applySettingsRowTitleStyle(tokens, density)
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(label)
            }
            val slider = SeekBar(context).apply {
                max = range.last - range.first
                progress = fontPercent - range.first
                keyProgressIncrement = 1
                splitTrack = false
                progressTintList = ColorStateList.valueOf(tokens.accent)
                thumbTintList = ColorStateList.valueOf(tokens.accent)
                progressBackgroundTintList = ColorStateList.valueOf(tokens.divider)
                contentDescription = Text.READER_FONT
            }
            val panel = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, settingsDialogContentTopPadding(padding), padding, 0)
                addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(slider, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
            }
            slider.setOnSeekBarChangeListener(SettingsSliderChangeListener(
                onValueChanged = { progress ->
                    label.text = Text.readerFontPercent(range.first + progress)
                    if (isActive()) web.settings.textZoom = range.first + progress
                },
                onValueCommitted = { if (isActive()) resetGaps() },
            ))
            val prompt = AlertDialog.Builder(context, dialogThemeFor(context)).setSettingsTitle(context, Text.READER_FONT).setView(panel)
                .setNegativeButton(Text.CANCEL, null).setPositiveButton(UiText.Settings.DONE) { _, _ ->
                    val percent = range.first + slider.progress
                    if (isActive() && percent != fontPercent) {
                        fontPercent = percent
                        web.settings.textZoom = percent
                        resetGaps()
                        worker.execute {
                            if (isCurrent()) try { saveFont(percent) } catch (_: Exception) {
                                web.post { if (isActive()) Toast.makeText(context, Text.READER_FONT_FAILED, Toast.LENGTH_SHORT).show() }
                            }
                        }
                    }
                }.create()
            prompt.setOnDismissListener {
                if (isActive() && web.settings.textZoom != fontPercent) {
                    web.settings.textZoom = fontPercent
                    resetGaps()
                }
            }
            prompt.showSettingsDialog(context.resources.displayMetrics.density)
        }

        try {
            fun configureWeb(target: WebView, stillOpen: () -> Boolean) {
            fun owns(view: WebView) = view === target && isActive() && stillOpen()
            target.settings.apply {
                javaScriptEnabled = true
                textZoom = fontPercent
                allowFileAccess = false
                allowContentAccess = false
                blockNetworkLoads = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                useWideViewPort = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }
            target.isHorizontalScrollBarEnabled = false
            target.webViewClient = object : WebViewClient() {
                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    if (!owns(view)) return
                    val path = Uri.parse(url).encodedPath ?: return
                    if (view !== web) { subfloors?.update(path); return }
                    document.photo(path)?.let { photo ->
                        title.text = document.screen(path)?.title
                        photos.update(photo)
                    }
                }
                override fun onPageCommitVisible(view: WebView, url: String) {
                    if (owns(view)) Uri.parse(url).encodedPath?.let { if (view === web) updateScreen(it) else subfloors?.update(it) }
                }

                override fun onPageFinished(view: WebView, url: String) {
                    if (owns(view)) Uri.parse(url).encodedPath?.let { if (view === web) updateScreen(it) else subfloors?.update(it) }
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!owns(view)) {
                        if (!isActive()) dialog.dismiss()
                        return true
                    }
                    val path = localPath(request) ?: return true
                    if (path.startsWith("/out/")) {
                        if (request.isForMainFrame && request.hasGesture() && !request.isRedirect &&
                            request.url.encodedFragment == null &&
                            view.url?.let(Uri::parse)?.encodedPath?.let(document::acceptsPage) == true
                        ) NativeOfflineReaderLink.parse(path)?.let(::openLink)
                        return true
                    }
                    if (view === web && request.isForMainFrame && document.screen(path)?.kind == ReaderScreenKind.SUBFLOOR) {
                        subfloors?.dismiss()
                        subfloors = NativeOfflineReaderSubfloors(activity, surfaces, document, worker, night,
                            ::isActive, ::configureWeb) { subfloors = null }.also { it.show(path, request.url.encodedFragment) }
                        return true
                    }
                    return !request.isForMainFrame || !document.acceptsPage(path) && path !in document.images
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (!owns(view)) return notFound()
                    if (!request.isForMainFrame && request.url.toString().startsWith("data:image/png;base64,")) return null
                    val path = localPath(request) ?: return notFound()
                    if (!request.isForMainFrame && path == "/reader.js") {
                        return ok("application/javascript", "UTF-8", readerScript.byteInputStream())
                    }
                    if (!request.isForMainFrame && path == "/photos.js") {
                        return ok("application/javascript", "UTF-8", NativeOfflineReaderScript.photoSource.byteInputStream())
                    }
                    val chunk = !request.isForMainFrame && path.startsWith("/chunk/")
                    val pagePath = if (chunk) path.removePrefix("/chunk") else path
                    if ((request.isForMainFrame || chunk) && document.acceptsPage(pagePath)) {
                        val page = try {
                            worker.submit<String?> { if (owns(view)) document.render(pagePath, fragment = chunk) else null }.get()
                        } catch (interrupted: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return notFound()
                        } catch (failure: Exception) {
                            null
                        }
                        if (!owns(view)) return notFound()
                        if (page == null) {
                            if (chunk) return notFound()
                            view.post {
                                if (dialog.isShowing && owns(view)) {
                                    dialog.dismiss()
                                    onFailure()
                                }
                            }
                            return notFound()
                        }
                        val html = page.toByteArray(Charsets.UTF_8)
                        return ok(if (chunk) "application/json" else "text/html", "UTF-8", html.inputStream())
                    }
                    val file = document.images[path] ?: return notFound()
                    val mimeType = imageTypes[path.substringAfterLast('.')] ?: return notFound()
                    val data = runCatching { file.inputStream().buffered() }.getOrNull() ?: return notFound()
                    return ok(mimeType, null, data)
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (owns(view)) { dialog.dismiss(); onFailure() }
                    return true
                }
            }
            }
            configureWeb(web, ::isActive)
            back.setOnClickListener { goBack() }
            fun showInputPrompt(
                label: String,
                hint: String,
                initial: String = "",
                numeric: Boolean = false,
                submit: (String) -> Boolean,
            ) {
                if (!isActive()) return
                inputPrompt?.dismiss()
                val density = context.resources.displayMetrics.density
                val tokens = UiStyle.tokens(context)
                val padding = settingsDialogPadding(density)
                val input = EditText(context).apply {
                    setSingleLine(true)
                    inputType = if (numeric) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
                    imeOptions = if (numeric) EditorInfo.IME_ACTION_GO else EditorInfo.IME_ACTION_SEARCH
                    this.hint = if (numeric) Text.READER_PAGE_NUMBER else hint
                    filters = arrayOf(android.text.InputFilter.LengthFilter(if (numeric) 10 else 200))
                    textSize = SETTINGS_INPUT_TEXT_SP
                    includeFontPadding = false
                    setTextColor(tokens.textPrimary)
                    setHintTextColor(tokens.textMuted)
                    background = createSettingsInputBackground(tokens, density)
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    minimumHeight = dp(48)
                    setText(initial)
                    selectAll()
                    prepareSettingsInputForKeyboard(this)
                }
                val panel = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(padding, settingsDialogContentTopPadding(padding), padding, dp(4))
                    if (numeric) addView(TextView(context).apply {
                        text = hint
                        applySettingsRowDescriptionStyle(tokens, density, rightPaddingDp = 0f)
                    })
                    addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                }
                val prompt = AlertDialog.Builder(context, dialogThemeFor(context))
                    .setSettingsTitle(context, label).setView(panel)
                    .setNegativeButton(Text.CANCEL, null)
                    .setPositiveButton(if (numeric) Text.READER_GO else Text.READER_SEARCH, null).create()
                fun confirm() {
                    if (!prompt.isShowing) return
                    if (!isActive()) { prompt.dismiss(); return }
                    val value = input.text.toString().trim()
                    if (value.isBlank()) return
                    if (submit(value)) prompt.dismiss() else input.error = hint
                }
                prompt.setOnDismissListener { if (inputPrompt === prompt) inputPrompt = null }
                input.setOnEditorActionListener { _, action, _ ->
                    if (action == input.imeOptions) { confirm(); true } else false
                }
                prompt.setOnShowListener {
                    val positive = prompt.getButton(AlertDialog.BUTTON_POSITIVE)
                    positive.isEnabled = input.text.toString().isNotBlank()
                    positive.setOnClickListener { confirm() }
                    input.doAfterTextChanged { value ->
                        input.error = null
                        positive.isEnabled = value.isNotBlank()
                    }
                    showSettingsKeyboard(input)
                }
                prompt.window?.let(::prepareSettingsDialogWindowForInput)
                inputPrompt = prompt
                prompt.showSettingsDialog(density)
            }
            more.setOnClickListener {
                val path = web.url?.let(Uri::parse)?.encodedPath ?: document.startPath
                val canJump = document.paging(path)?.let { it.total > 1 } == true
                val actions = if (canJump) arrayOf(Text.READER_JUMP, Text.READER_FONT, Text.READER_SEARCH) else arrayOf(Text.READER_FONT, Text.READER_SEARCH)
                AlertDialog.Builder(context, dialogThemeFor(context)).setItems(actions) { _, selected ->
                    when (actions[selected]) {
                        Text.READER_JUMP -> {
                            val pages = document.paging(path) ?: return@setItems
                            showInputPrompt(Text.READER_JUMP, Text.readerJumpHint(pages.total), pages.number.toString(), numeric = true) { value ->
                                val route = value.toIntOrNull()?.let { document.jump(path, it) }
                                if (route != null) web.loadUrl("https://$AUTHORITY$route#replies")
                                route != null
                            }
                        }
                        Text.READER_FONT -> showFontSlider()
                        Text.READER_SEARCH -> {
                            showInputPrompt(Text.READER_SEARCH, Text.READER_SEARCH_HINT) { value ->
                                val route = NativeOfflineThreadExportArchive.searchPath(value)
                                if (route != null) {
                                    Toast.makeText(context, Text.READER_SEARCH_LOADING, Toast.LENGTH_SHORT).show()
                                    web.loadUrl("https://$AUTHORITY$route")
                                }
                                route != null
                            }
                        }
                    }
                }.create().showSettingsDialog(context.resources.displayMetrics.density)
            }
            toolbar.addView(back, LinearLayout.LayoutParams(dp(44), MATCH_PARENT))
            toolbar.addView(titleSlot, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            toolbar.addView(photos.scope, LinearLayout.LayoutParams(dp(80), dp(24)).apply { marginEnd = dp(12) })
            toolbar.addView(more, LinearLayout.LayoutParams(dp(44), MATCH_PARENT))
            content.addView(toolbar, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)))
            content.addView(webSlot, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            dialog.setContentView(surfaces)
            dialog.setOnKeyListener { _, keyCode, event ->
                if (keyCode != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) goBack()
                return@setOnKeyListener true
            }
            activity.application.registerActivityLifecycleCallbacks(lifecycle)
            dialog.setOnDismissListener { close() }
            updateScreen(document.startPath)
            dialog.showSettingsDialog(context.resources.displayMetrics.density, fullScreen = true)
            if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
                dialog.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
            }
            web.loadUrl("https://$AUTHORITY${document.startPath}")
        } catch (failure: Throwable) {
            if (dialog.isShowing) {
                dialog.setOnDismissListener(null)
                dialog.dismiss()
            }
            close()
            throw failure
        }
    }

    @Suppress("DEPRECATION")
    private fun updateSystemBars(dialog: Dialog, color: Int, dark: Boolean) {
        val window = dialog.window ?: return
        window.statusBarColor = color
        window.navigationBarColor = color
        window.decorView.systemUiVisibility = if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun localPath(request: WebResourceRequest): String? {
        val uri: Uri = request.url
        return uri.encodedPath.takeIf {
            request.method == "GET" && uri.scheme == "https" && uri.encodedAuthority == AUTHORITY && uri.encodedQuery == null
        }
    }

    // The reader runs inside Tieba. Check the grant on its Activity, whose manifest Lint cannot see.
    @SuppressLint("MissingPermission")
    private fun hasNetwork(activity: Activity): Boolean {
        if (activity.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) return true
        val manager = activity.getSystemService(ConnectivityManager::class.java) ?: return true
        val network = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun ok(mimeType: String, encoding: String?, data: InputStream) =
        WebResourceResponse(mimeType, encoding, 200, "OK", responseHeaders, data)

    private fun notFound() = WebResourceResponse(
        "text/plain", "UTF-8", 404, "Not Found", responseHeaders, ByteArray(0).inputStream(),
    )
}
