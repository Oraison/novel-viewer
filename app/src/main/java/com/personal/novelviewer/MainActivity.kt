package com.personal.novelviewer

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ScriptHandler
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var reader: ReaderController
    private lateinit var updater: Updater
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var progress: ProgressBar
    private lateinit var fab: ImageButton
    private lateinit var pickerBar: View

    private var styleScript = ""
    private var startScriptHandler: ScriptHandler? = null
    private var modeScriptHandler: ScriptHandler? = null
    private var readerScriptHandler: ScriptHandler? = null
    private var askingResume = false
    private var clearHistoryOnLoad = false
    private var lastBackAt = 0L
    private var pickerActive = false
    private var fabShown = true
    private var pendingLayoutEdit = false

    // 설정 내보내기·가져오기: 안드로이드 파일 선택 화면으로 저장할 곳과 불러올 파일을 고릅니다.
    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let { exportSettings(it) }
        }
    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let { confirmImport(it) }
        }

    private val pickerJs by lazy { assets.open("picker.js").bufferedReader().use { it.readText() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        updater = Updater(this, prefs)

        root = findViewById(R.id.root)
        web = findViewById(R.id.web)
        swipe = findViewById(R.id.swipe)
        progress = findViewById(R.id.progress)
        fab = findViewById(R.id.fab)
        pickerBar = findViewById(R.id.pickerBar)

        // 상태 표시줄·내비게이션 바·키보드 영역만큼 안쪽 여백을 줍니다.
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }

        reader = ReaderController(
            activity = this,
            root = root,
            web = web,
            prefs = prefs,
            onSettingsChanged = { refreshStyles(); updateControls() },
        )
        setupWebView()
        setupUi()
        applyChromeColors()
        refreshStyles()

        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) {
            openStartPage()
        }
        updater.checkOnStart()
    }

    /** 앱을 처음 열 때: 설정에 따라 이어서 보기 / 메인 화면 / 매번 묻기 */
    private fun openStartPage() {
        val resume = prefs.resumeUrl()
        when {
            resume == null || prefs.startMode == "home" -> web.loadUrl(prefs.homeUrl)
            // 뒤로 갈 기록이 없으면 뒤로가기가 메인 화면으로 보내 줍니다(goBackOrHome).
            prefs.startMode == "last" -> web.loadUrl(resume)
            else -> {
                // 고르는 동안 메인 화면을 미리 엽니다. 고르기 전에는 '마지막 페이지'를 덮어쓰지 않습니다.
                askingResume = true
                web.loadUrl(prefs.homeUrl)
                val title = prefs.lastTitle
                    ?.substringAfterLast(" - ")
                    ?.takeIf { it.isNotBlank() }
                AlertDialog.Builder(this)
                    .setTitle("이어서 볼까요?")
                    .setMessage(title ?: resume)
                    .setPositiveButton("이어서 보기") { _, _ -> askingResume = false; web.loadUrl(resume) }
                    .setNegativeButton("메인 화면") { _, _ -> askingResume = false }
                    .setNeutralButton("설정") { _, _ -> askingResume = false; showStartModeDialog() }
                    .setOnCancelListener { askingResume = false }
                    .show()
            }
        }
    }

    private fun showStartModeDialog() {
        val values = listOf("ask", "last", "home")
        val labels = arrayOf("매번 묻기", "바로 이어서 보기", "메인 화면으로 시작")
        AlertDialog.Builder(this)
            .setTitle("앱을 열 때")
            .setSingleChoiceItems(labels, values.indexOf(prefs.startMode).coerceAtLeast(0)) { d, i ->
                prefs.startMode = values[i]
                d.dismiss()
            }
            .show()
    }

    // ───────────────────────── WebView ─────────────────────────

    /**
     * 핸드폰이 다크 모드에서 화면을 자동으로 어둡게 바꾸지 못하게 합니다.
     * 일부 핸드폰은 페이지와 아이콘 색을 강제로 뒤집는데, 그러면 앱의 다크 모드와 겹쳐 아이콘이 안 보이거나 색이 이상해집니다.
     * 이 앱에서는 메뉴의 '다크 모드'만 화면을 어둡게 합니다.
     */
    @Suppress("DEPRECATION")
    private fun disableForcedDark() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            web.isForceDarkAllowed = false
            root.isForceDarkAllowed = false
        }
        when {
            WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) ->
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, false)
            WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK) ->
                WebSettingsCompat.setForceDark(web.settings, WebSettingsCompat.FORCE_DARK_OFF)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false) // 새 창 요청은 현재 화면에서 엽니다.
            textZoom = prefs.textZoom
            // WebView 표시("; wv")를 빼서 일반 모바일 브라우저처럼 보이게 합니다.
            userAgentString = userAgentString.replace("; wv", "")
        }
        disableForcedDark()

        // 로그인 유지: 쿠키 허용
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        web.addJavascriptInterface(WebBridge(), "NvBridge")

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return when (request.url.scheme) {
                    "http", "https" -> false
                    else -> {
                        openExternal(url)
                        true
                    }
                }
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                injectStyles(url)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                reader.onUrlChanged(url)
                updateControls()
            }

            override fun onPageFinished(view: WebView, url: String) {
                injectStyles(url)
                reader.onPageFinished(url)
                updateControls()
                swipe.isRefreshing = false
                // 이어보기에는 소설 뷰어 화면만 저장합니다(랭킹·내 서재 등은 저장하지 않음).
                if (ReaderController.isViewerUrl(url) && !askingResume) {
                    prefs.lastUrl = url
                    prefs.lastTitle = view.title
                }
                if (clearHistoryOnLoad) {
                    clearHistoryOnLoad = false
                    view.clearHistory()
                }
                if (pickerActive) view.evaluateJavascript(pickerJs, null)
                if (pendingLayoutEdit && isMainPage(url)) {
                    pendingLayoutEdit = false
                    // 메인 화면의 섹션이 그려질 시간을 조금 줍니다.
                    view.postDelayed({ openLayoutEditor() }, 800)
                }
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.progress = newProgress
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
            }
        }

        // 아래로 스크롤하면 메뉴 버튼을 숨기고, 위로 스크롤하면 다시 보여줍니다.
        web.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (pickerActive || reader.inViewer) return@setOnScrollChangeListener
            if (y > oldY + 12) setFabVisible(false)
            else if (y < oldY - 12) setFabVisible(true)
        }
    }

    private fun isSiteUrl(url: String?): Boolean {
        val host = url?.let { Uri.parse(it).host } ?: return false
        return host == "novelpia.com" || host.endsWith(".novelpia.com")
    }

    /** 숨김 규칙·다크 모드 설정이 바뀌면 호출합니다. */
    private fun refreshStyles() {
        styleScript = StyleScript.build(prefs)
        // 지원되는 기기에서는 페이지가 그려지기 전에 적용해 깜빡임을 줄입니다.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val origins = setOf("https://novelpia.com", "https://*.novelpia.com")
            startScriptHandler?.remove()
            startScriptHandler = WebViewCompat.addDocumentStartJavaScript(web, styleScript, origins)
            // 소설 뷰어 읽기 방식은 사이트 스크립트가 읽기 전에 맞춰야 해서 시작 시점에만 넣습니다.
            modeScriptHandler?.remove()
            modeScriptHandler = StyleScript.readerModeScript(prefs)?.let {
                WebViewCompat.addDocumentStartJavaScript(web, it, origins)
            }
            // 소설 뷰어 제어·페이지 슬라이더도 페이지가 다 열리기를 기다리지 않고 바로 넣습니다.
            readerScriptHandler?.remove()
            readerScriptHandler = WebViewCompat.addDocumentStartJavaScript(web, reader.startScript(), origins)
        }
        injectStyles(web.url)
    }

    private fun injectStyles(url: String?) {
        if (isSiteUrl(url)) web.evaluateJavascript(styleScript, null)
    }

    private fun applyChromeColors() {
        val dark = prefs.darkMode
        val bg = if (dark) Color.BLACK else Color.WHITE
        root.setBackgroundColor(bg)
        web.setBackgroundColor(bg)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    /** 사이트의 '페이지 로딩' 표시를 지웁니다(이동이 일어나지 않았을 때). */
    private fun hideSiteLoading() {
        web.evaluateJavascript("window.__nvHideLoads && window.__nvHideLoads()", null)
    }

    private fun openExternal(url: String) {
        // 다른 앱으로 넘기면 웹페이지는 그대로라서, 사이트가 띄운 로딩 표시를 지워 둡니다.
        hideSiteLoading()
        try {
            val intent = if (url.startsWith("intent:")) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // 앱이 없으면 intent에 들어 있는 대체 주소를 열어 봅니다.
            val fallback = runCatching {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
            }.getOrNull()
            if (fallback != null) web.loadUrl(fallback) else toast("이 링크를 열 수 있는 앱이 없습니다")
        } catch (e: Exception) {
            toast("링크를 열 수 없습니다")
        }
    }

    // ───────────────────────── 화면 조작 ─────────────────────────

    private fun setupUi() {
        fab.setOnClickListener { showMenu() }
        findViewById<View>(R.id.pickerDone).setOnClickListener { stopPicker() }

        swipe.setColorSchemeColors(getColor(R.color.accent))
        swipe.setOnRefreshListener { web.reload() }
        // 페이지 맨 위에 있을 때만 당겨서 새로고침이 동작합니다.
        swipe.setOnChildScrollUpCallback { _, _ -> web.scrollY > 0 }
        swipe.isEnabled = prefs.pullToRefresh

        onBackPressedDispatcher.addCallback(this) {
            if (pickerActive) {
                stopPicker()
            } else {
                reader.onBack { goBackOrHome() }
            }
        }
    }

    /** 볼륨 키를 소설 뷰어 페이지 넘김에 씁니다. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!pickerActive && reader.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    /** 페이지 종류에 따라 메뉴 버튼과 당겨서 새로고침을 켜고 끕니다. */
    private fun updateControls() {
        // 소설 뷰어는 자체 스크롤을 쓰므로 당겨서 새로고침이 읽기를 방해합니다.
        swipe.isEnabled = prefs.pullToRefresh && !pickerActive && !reader.inViewer
        // 소설 뷰어에서는 가운데 탭 메뉴의 '앱 메뉴'를 씁니다.
        if (!pickerActive) setFabVisible(!reader.inViewer || prefs.tapLayout == "off")
    }

    private fun setFabVisible(show: Boolean) {
        if (show == fabShown) return
        fabShown = show
        fab.animate().cancel()
        if (show) {
            fab.visibility = View.VISIBLE
            fab.animate().alpha(1f).setDuration(150).start()
        } else {
            fab.animate().alpha(0f).setDuration(150).withEndAction { fab.visibility = View.INVISIBLE }.start()
        }
    }

    /**
     * 뒤로 갈 페이지가 있으면 뒤로, 없으면 메인 화면으로 갑니다.
     * 메인 화면에서는 2초 안에 한 번 더 눌러야 앱이 닫힙니다.
     */
    private fun goBackOrHome() {
        // 메인 화면은 맨 처음 화면으로 칩니다. 뒤로 갈 기록이 남아 있어도(이어보기로 열었던 소설 등)
        // 거기로 돌아가지 않고 종료 확인으로 갑니다.
        val atHome = isHomeUrl(web.url)
        when {
            atHome && System.currentTimeMillis() - lastBackAt < 2000 -> finish()
            atHome -> {
                lastBackAt = System.currentTimeMillis()
                toast("한 번 더 누르면 종료합니다")
            }
            web.canGoBack() -> web.goBack()
            else -> {
                clearHistoryOnLoad = true // 메인 화면에서 뒤로가기가 다시 소설로 가지 않게
                web.loadUrl(prefs.homeUrl)
            }
        }
    }

    /**
     * 메인 화면인지. 노벨피아 첫 화면(?sid=… 쿼리나 #해시가 붙어도)이나,
     * 메뉴에서 홈으로 정한 페이지면 메인으로 봅니다.
     */
    private fun isHomeUrl(url: String?): Boolean {
        if (url != null && url.trimEnd('/') == prefs.homeUrl.trimEnd('/')) return true
        val uri = url?.let { Uri.parse(it) } ?: return true
        val host = uri.host ?: return true
        if (host != "novelpia.com" && !host.endsWith(".novelpia.com")) return false
        val path = uri.path.orEmpty()
        return path.isEmpty() || path == "/"
    }

    private fun item(label: String, action: () -> Unit) = label to action

    private fun onOff(b: Boolean) = if (b) "켜짐" else "꺼짐"

    private fun readerModeText() = when (prefs.readerMode) {
        "scroll" -> "상하 스크롤"
        "page" -> "좌우 넘김"
        else -> "사이트 설정"
    }

    private fun tapLayoutText() = when (prefs.tapLayout) {
        "lr" -> "왼쪽·오른쪽"
        "tb" -> "위·아래"
        else -> "사용 안 함"
    }

    private fun showMenu() {
        val items = listOf(
            item("홈으로") { web.loadUrl(prefs.homeUrl) },
            item("새로고침") { web.reload() },
            item("메인 화면 배치 편집") { startLayoutEdit() },
            item("숨길 요소 직접 선택하기") { startPicker() },
            item("숨김 프리셋 (노벨챗 등)") { showPresets() },
            item("숨긴 요소 관리 (${prefs.rules.size}개)") { showRuleManager() },
            item("다크 모드: ${onOff(prefs.darkMode)}") {
                prefs.darkMode = !prefs.darkMode
                applyChromeColors()
                refreshStyles()
            },
            item("글자 크기: ${prefs.textZoom}%") { showTextZoom() },
            item("소설 읽기 방식: ${readerModeText()}") { reader.showModeDialog() },
            item("소설 터치 영역: ${tapLayoutText()}") { reader.showTapZoneDialog() },
            item("볼륨 키로 페이지 넘기기: ${onOff(prefs.volumeKeys)}") {
                prefs.volumeKeys = !prefs.volumeKeys
            },
            item("회차 끝에서 넘길 때: ${reader.edgeModeText()}") { reader.showEdgeModeDialog() },
            item("당겨서 새로고침: ${onOff(prefs.pullToRefresh)}") {
                prefs.pullToRefresh = !prefs.pullToRefresh
                updateControls()
            },
            item(
                "앱을 열 때: " + when (prefs.startMode) {
                    "last" -> "바로 이어서 보기"
                    "home" -> "메인 화면"
                    else -> "매번 묻기"
                },
            ) { showStartModeDialog() },
            item("현재 페이지를 홈으로 설정") {
                web.url?.let { prefs.homeUrl = it; toast("홈 화면으로 설정했습니다") }
            },
            item("사용자 CSS 편집 (고급)") { showCssEditor() },
            item("설정 내보내기 (파일로 저장)") {
                exportLauncher.launch("novel-viewer-settings-${java.time.LocalDate.now()}.json")
            },
            item("설정 가져오기 (파일에서 불러오기)") {
                importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            },
            item("외부 브라우저로 열기") { web.url?.let { openExternal(it) } },
            item("업데이트 확인 (지금 ${updater.currentVersion})") { updater.checkNow() },
            item("앱을 열 때 업데이트 확인: ${onOff(prefs.autoUpdateCheck)}") {
                prefs.autoUpdateCheck = !prefs.autoUpdateCheck
            },
        )
        AlertDialog.Builder(this)
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun exportSettings(uri: Uri) {
        runCatching {
            contentResolver.openOutputStream(uri, "wt")!!.use { it.write(prefs.exportJson().toByteArray()) }
        }.onSuccess {
            toast("설정을 저장했습니다")
        }.onFailure {
            toast("저장하지 못했습니다: ${it.message}")
        }
    }

    private fun confirmImport(uri: Uri) {
        val text = runCatching {
            contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrElse {
            toast("파일을 읽지 못했습니다: ${it.message}")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("설정 가져오기")
            .setMessage("지금 설정(숨긴 요소, 메인 배치, 읽기 설정 등)을 이 파일의 설정으로 모두 바꿉니다.")
            .setPositiveButton("가져오기") { _, _ ->
                runCatching { prefs.importJson(text) }
                    .onSuccess {
                        web.settings.textZoom = prefs.textZoom
                        applyChromeColors()
                        refreshStyles()
                        updateControls()
                        web.reload()
                        toast("설정을 가져왔습니다")
                    }
                    .onFailure { toast("가져오지 못했습니다: ${it.message}") }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showPresets() {
        val presets = Presets.all
        val enabled = prefs.enabledPresets
        val checked = presets.map { it.id in enabled }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("숨길 항목 선택")
            .setMultiChoiceItems(presets.map { it.label }.toTypedArray(), checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton("적용") { _, _ ->
                prefs.enabledPresets = presets.filterIndexed { i, _ -> checked[i] }.map { it.id }.toSet()
                refreshStyles()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun scopeText(scope: String?) = when (scope) {
        null -> "모든 페이지"
        "/" -> "메인 화면에서만"
        else -> "$scope 페이지에서만"
    }

    private fun showRuleManager() {
        val rules = prefs.rules
        if (rules.isEmpty()) {
            toast("직접 숨긴 요소가 없습니다")
            return
        }
        val checked = BooleanArray(rules.size)
        AlertDialog.Builder(this)
            .setTitle("체크한 항목을 다시 표시")
            .setMultiChoiceItems(
                rules.map { "${it.label}\n(${scopeText(it.scope)})" }.toTypedArray(), checked,
            ) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("다시 표시") { _, _ ->
                prefs.rules = rules.filterIndexed { i, _ -> !checked[i] }
                refreshStyles()
            }
            .setNeutralButton("모두 지우기") { _, _ ->
                AlertDialog.Builder(this)
                    .setMessage("직접 숨긴 요소 ${rules.size}개를 모두 다시 표시할까요?")
                    .setPositiveButton("모두 지우기") { _, _ ->
                        prefs.rules = emptyList()
                        refreshStyles()
                    }
                    .setNegativeButton("취소", null)
                    .show()
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun showTextZoom() {
        val original = prefs.textZoom
        val pad = (20 * resources.displayMetrics.density).toInt()
        val label = TextView(this).apply {
            text = "$original%"
            textSize = 18f
            gravity = Gravity.CENTER
        }
        // 50% ~ 200%, 10% 단위
        val seek = SeekBar(this).apply {
            max = 15
            progress = ((original - 50) / 10).coerceIn(0, 15)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                    val zoom = 50 + p * 10
                    label.text = "$zoom%"
                    web.settings.textZoom = zoom
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
            addView(label)
            addView(seek)
        }
        AlertDialog.Builder(this)
            .setTitle("글자 크기")
            .setView(box)
            .setPositiveButton("확인") { _, _ -> prefs.textZoom = web.settings.textZoom }
            .setNeutralButton("기본값") { _, _ ->
                prefs.textZoom = 100
                web.settings.textZoom = 100
            }
            .setNegativeButton("취소") { _, _ -> web.settings.textZoom = original }
            .setOnCancelListener { web.settings.textZoom = original }
            .show()
    }

    private fun showCssEditor() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply {
            setText(prefs.customCss)
            hint = "예) .some-banner { display: none !important; }"
            typeface = Typeface.MONOSPACE
            textSize = 13f
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val box = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle("사용자 CSS")
            .setView(box)
            .setPositiveButton("저장") { _, _ ->
                prefs.customCss = input.text.toString()
                refreshStyles()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ───────────────────────── 메인 화면 배치 편집 ─────────────────────────

    private fun isMainPage(url: String?): Boolean {
        if (url == null || !isSiteUrl(url)) return false
        val path = Uri.parse(url).path.orEmpty()
        return path.isEmpty() || path == "/"
    }

    private fun startLayoutEdit() {
        if (isMainPage(web.url)) {
            openLayoutEditor()
        } else {
            // 메인 화면으로 이동한 뒤 편집 창을 엽니다.
            pendingLayoutEdit = true
            web.loadUrl(Prefs.DEFAULT_HOME)
        }
    }

    private fun openLayoutEditor() {
        web.evaluateJavascript("window.__nvSections?window.__nvSections():[]") { result ->
            val onPage = runCatching {
                val arr = org.json.JSONArray(result)
                (0 until arr.length()).map { arr.getString(it) }
            }.getOrDefault(emptyList()).distinct()

            if (onPage.isEmpty()) {
                toast("메인 화면 섹션을 찾지 못했습니다. 잠시 후 다시 시도해 주세요")
                return@evaluateJavascript
            }
            showLayoutDialog(onPage)
        }
    }

    private fun showLayoutDialog(onPage: List<String>) {
        val savedOrder = prefs.layoutOrder
        val savedHidden = prefs.layoutHidden

        // 저장된 순서를 먼저, 새로 생긴 섹션은 사이트 순서대로 그 뒤에 둡니다.
        val items = (savedOrder.filter { it in onPage } + onPage.filter { it !in savedOrder }).toMutableList()
        val hidden = savedHidden.filter { it in onPage }.toMutableSet()

        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad / 2, 0)
        }

        fun preview() {
            val o = org.json.JSONArray(items).toString()
            val h = org.json.JSONArray(hidden.toList()).toString()
            web.evaluateJavascript("window.__nvSetLayout&&window.__nvSetLayout($o,$h)", null)
        }

        fun render() {
            list.removeAllViews()
            items.forEachIndexed { index, key ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val check = android.widget.CheckBox(this).apply {
                    text = key
                    isChecked = key !in hidden
                    alpha = if (isChecked) 1f else 0.5f
                    setOnCheckedChangeListener { v, checked ->
                        if (checked) hidden.remove(key) else hidden.add(key)
                        v.alpha = if (checked) 1f else 0.5f
                        preview()
                    }
                }
                row.addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                fun arrow(label: String, enabled: Boolean, move: Int) = TextView(this).apply {
                    text = label
                    textSize = 18f
                    gravity = Gravity.CENTER
                    val size = (40 * density).toInt()
                    minWidth = size
                    minHeight = size
                    isEnabled = enabled
                    alpha = if (enabled) 1f else 0.25f
                    contentDescription = if (move < 0) "위로" else "아래로"
                    setOnClickListener {
                        items.add(index + move, items.removeAt(index))
                        render()
                        preview()
                    }
                }
                row.addView(arrow("▲", index > 0, -1))
                row.addView(arrow("▼", index < items.size - 1, 1))
                list.addView(row)
            }
        }
        render()

        val hint = TextView(this).apply {
            text = "체크를 해제하면 숨겨지고, ▲▼로 순서를 바꿉니다."
            textSize = 13f
            alpha = 0.7f
            setPadding(pad, pad / 2, pad, 0)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(hint)
            addView(android.widget.ScrollView(this@MainActivity).apply { addView(list) })
        }

        AlertDialog.Builder(this)
            .setTitle("메인 화면 배치 편집")
            .setView(content)
            .setPositiveButton("저장") { _, _ ->
                // 지금 화면에 없는 섹션(로그인 상태에 따라 보이는 섹션 등)의 설정은 그대로 둡니다.
                prefs.layoutOrder = items + savedOrder.filter { it !in onPage }
                prefs.layoutHidden = hidden + savedHidden.filter { it !in onPage }
                refreshStyles()
                toast("배치를 저장했습니다")
            }
            .setNeutralButton("기본 배치로") { _, _ ->
                prefs.layoutOrder = emptyList()
                prefs.layoutHidden = emptySet()
                refreshStyles()
                toast("사이트 기본 배치로 되돌렸습니다")
            }
            .setNegativeButton("취소") { _, _ -> refreshStyles() }
            .setOnCancelListener { refreshStyles() }
            .show()
    }

    // ───────────────────────── 요소 선택 모드 ─────────────────────────

    private fun startPicker() {
        if (!isSiteUrl(web.url)) {
            toast("노벨피아 페이지에서만 사용할 수 있습니다")
            return
        }
        pickerActive = true
        pickerBar.visibility = View.VISIBLE
        setFabVisible(false)
        swipe.isEnabled = false
        // 소설 뷰어의 터치 영역이 선택 동작을 가로채지 않도록 잠시 끕니다.
        web.evaluateJavascript("window.__nvReader&&(window.__nvReader.tapsEnabled=false)", null)
        web.evaluateJavascript(pickerJs, null)
    }

    private fun stopPicker() {
        pickerActive = false
        pickerBar.visibility = View.GONE
        web.evaluateJavascript("window.__nvPicker&&window.__nvPicker.stop()", null)
        web.evaluateJavascript(
            "window.__nvReader&&(window.__nvReader.tapsEnabled=${prefs.tapLayout != "off"})", null,
        )
        updateControls()
    }

    private fun showPickDialog(selector: String, desc: String) {
        val path = Uri.parse(web.url ?: "").path.orEmpty()
        val firstSeg = path.trim('/').substringBefore('/')
        val scope = if (firstSeg.isEmpty()) "/" else "/$firstSeg"

        val options = arrayOf(
            "숨기기 (모든 페이지)",
            "숨기기 (${scopeText(scope)})",
            "한 단계 바깥 영역 선택",
            "취소",
        )
        AlertDialog.Builder(this)
            .setTitle(desc)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> addRule(HideRule(selector, desc, null))
                    1 -> addRule(HideRule(selector, desc, scope))
                    2 -> web.evaluateJavascript("window.__nvPicker&&window.__nvPicker.parent()", null)
                    else -> clearPick()
                }
            }
            .setOnCancelListener { clearPick() }
            .show()
    }

    private fun clearPick() {
        web.evaluateJavascript("window.__nvPicker&&window.__nvPicker.clear()", null)
    }

    private fun addRule(rule: HideRule) {
        prefs.rules = prefs.rules.filterNot { it.selector == rule.selector && it.scope == rule.scope } + rule
        refreshStyles()
        clearPick()
        toast("숨겼습니다. 메뉴 > 숨긴 요소 관리에서 되돌릴 수 있어요")
    }

    /** 페이지에 넣은 스크립트(picker.js, reader.js)가 앱을 부를 때 씁니다. */
    private inner class WebBridge {
        /** 요소 선택 모드에서 요소를 골랐을 때 */
        @JavascriptInterface
        fun onPick(selector: String, desc: String) {
            runOnUiThread {
                if (pickerActive && isSiteUrl(web.url)) showPickDialog(selector, desc)
            }
        }

        /** 소설 뷰어 본문을 탭했을 때(x, y는 화면 대비 0~1 비율) */
        @JavascriptInterface
        fun onReaderTap(x: Double, y: Double) {
            runOnUiThread {
                if (!pickerActive && reader.inViewer) reader.onTap(x.toFloat(), y.toFloat())
            }
        }

        /** 소설 뷰어 페이지 슬라이더 옆의 ⋯ 버튼 */
        @JavascriptInterface
        fun openAppMenu() {
            runOnUiThread { if (!pickerActive && isSiteUrl(web.url)) showMenu() }
        }
    }

    // ───────────────────────── 생명주기 ─────────────────────────

    override fun onPause() {
        super.onPause()
        web.onPause()
        CookieManager.getInstance().flush()
        if (!askingResume) web.url?.let {
            if (ReaderController.isViewerUrl(it)) {
                prefs.lastUrl = it
                web.title?.takeIf { t -> t.isNotBlank() }?.let { t -> prefs.lastTitle = t }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        updater.onResume()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
