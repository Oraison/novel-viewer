package com.personal.novelviewer

import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * 소설 뷰어(/viewer/) 전용 기능.
 * - 볼륨 키로 페이지 넘기기
 * - 터치 위치에 따라 이전 페이지 / 사이트 메뉴 / 다음 페이지
 * - 사이트 메뉴(위·아래 바) 위에 페이지 이동 슬라이더 추가 (assets/reader.js)
 * - 읽기 방식(상하 스크롤 / 좌우 넘김) 선택
 *
 * 메뉴·글꼴 설정·이전화·다음화·댓글은 노벨피아 뷰어에 원래 있는 화면을 그대로 씁니다.
 */
class ReaderController(
    private val activity: AppCompatActivity,
    private val root: FrameLayout,
    private val web: WebView,
    private val prefs: Prefs,
    private val onSettingsChanged: () -> Unit,
) {
    private val readerJs by lazy { activity.assets.open("reader.js").bufferedReader().use { it.readText() } }

    private var tapGuide: View? = null
    private var lastEdge = ""
    private var lastEdgeAt = 0L

    /** 페이지 시작 시점에 넣을 스크립트. 뷰어 주소에서만 동작합니다. */
    fun startScript(): String =
        "window.__nvTapsDefault = ${prefs.tapLayout != "off"};\n$readerJs"

    /** 지금 소설 뷰어 페이지인지 */
    var inViewer = false
        private set

    private fun js(code: String, callback: ((String) -> Unit)? = null) {
        val wrapped = "(function(){ if(!window.__nvReader) return null; return $code; })()"
        web.evaluateJavascript(wrapped) { r -> callback?.invoke(r ?: "null") }
    }

    private fun toast(msg: String) = Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()

    companion object {
        fun isViewerUrl(url: String?): Boolean {
            val uri = url?.let { Uri.parse(it) } ?: return false
            val host = uri.host ?: return false
            if (host != "novelpia.com" && !host.endsWith(".novelpia.com")) return false
            return uri.path.orEmpty().startsWith("/viewer/")
        }
    }

    // ───────────── 페이지 이동에 따라 호출 ─────────────

    /** 주소가 바뀔 때마다 호출합니다. */
    fun onUrlChanged(url: String?) {
        inViewer = isViewerUrl(url)
        if (!inViewer) removeTapGuide()
    }

    /** 페이지 로딩이 끝나면 호출합니다. */
    fun onPageFinished(url: String?) {
        onUrlChanged(url)
        if (!inViewer) return
        web.evaluateJavascript(readerJs, null)
        js("(__nvReader.tapsEnabled = ${prefs.tapLayout != "off"})")
        // 페이지 시작 시점에 읽기 방식을 못 맞춘 기기를 위한 보정입니다(필요하면 다시 열림).
        if (prefs.readerMode.isNotEmpty()) js("__nvReader.ensureMode('${prefs.readerMode}')")
        if (!prefs.tapGuideShown && prefs.tapLayout != "off") {
            prefs.tapGuideShown = true
            showTapGuide()
        }
    }

    // ───────────── 볼륨 키 ─────────────

    /** 처리했으면 true. */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!inViewer || !prefs.volumeKeys) return false
        val forward = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> true
            KeyEvent.KEYCODE_VOLUME_UP -> false
            else -> return false
        }
        // 누르는 순간 한 번만 넘기고, 길게 누를 때의 반복과 손을 뗄 때는 무시합니다(음량은 바뀌지 않음).
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (forward) nextPage() else prevPage()
        }
        return true
    }

    // ───────────── 터치 ─────────────

    /** reader.js가 본문 탭 위치(0~1 비율)를 알려줍니다. */
    fun onTap(x: Float, y: Float) {
        if (tapGuide != null) { removeTapGuide(); return }
        val pos = if (prefs.tapLayout == "tb") y else x
        when {
            pos < 0.3f -> prevPage()
            pos > 0.7f -> nextPage()
            else -> js("__nvReader.toggleSiteUi()") // 사이트 원래 메뉴 + 페이지 슬라이더
        }
    }

    // ───────────── 페이지·회차 이동 ─────────────

    fun nextPage() {
        js("__nvReader.next()") { r ->
            when (r.trim('"')) {
                "end" -> edge("end")
                "ok" -> lastEdge = ""
            }
        }
    }

    fun prevPage() {
        js("__nvReader.prev()") { r ->
            when (r.trim('"')) {
                "start" -> edge("start")
                "ok" -> lastEdge = ""
            }
        }
    }

    /** 끝에서 한 번 더 넘기면 다음화(처음에서는 이전화)로 갑니다. */
    private fun edge(kind: String) {
        val now = SystemClock.uptimeMillis()
        if (prefs.edgeMode == "direct" || (lastEdge == kind && now - lastEdgeAt < 2500)) {
            lastEdge = ""
            if (kind == "end") {
                js("__nvReader.nextEp()") { r -> if (r != "true") toast("다음화가 없습니다") }
            } else {
                js("__nvReader.prevEp()") { r -> if (r != "true") toast("이전화가 없습니다") }
            }
        } else {
            lastEdge = kind
            lastEdgeAt = now
            toast(
                if (kind == "end") "마지막 페이지예요. 한 번 더 넘기면 다음화로 이동합니다"
                else "첫 페이지예요. 한 번 더 넘기면 이전화로 이동합니다",
            )
        }
    }

    /** 뒤로가기 처리. 처리할 게 없으면 [fallback]을 부릅니다. */
    fun onBack(fallback: () -> Unit) {
        when {
            tapGuide != null -> removeTapGuide()
            inViewer -> js(
                "(function(){var R=__nvReader;" +
                    "if(R.commentOpen()){R.toggleComments();return 1;}" +
                    "if(R.siteUiOpen()){R.hideSiteBars();return 1;}return 0;})()",
            ) { r -> if (r != "1") fallback() }
            else -> fallback()
        }
    }

    // ───────────── 설정 ─────────────

    fun showModeDialog() {
        val values = listOf("scroll", "page", "")
        val labels = arrayOf("상하 스크롤", "좌우 넘김 (페이지)", "사이트 설정 따르기")
        AlertDialog.Builder(activity)
            .setTitle("소설 읽기 방식")
            .setSingleChoiceItems(labels, values.indexOf(prefs.readerMode).coerceAtLeast(0)) { d, i ->
                d.dismiss()
                prefs.readerMode = values[i]
                onSettingsChanged()
                // 지금 소설을 보고 있으면 바로 바꿉니다(사이트가 페이지를 다시 엽니다).
                if (inViewer && values[i].isNotEmpty()) js("__nvReader.ensureMode('${values[i]}')")
            }
            .show()
    }

    fun edgeModeText(): String = if (prefs.edgeMode == "direct") "바로 이동" else "한 번 더 넘기면 이동"

    fun showEdgeModeDialog() {
        val values = listOf("confirm", "direct")
        val labels = arrayOf(
            "안내 후 한 번 더 넘기면 이동",
            "바로 다음화·이전화로 이동",
        )
        AlertDialog.Builder(activity)
            .setTitle("회차 끝에서 넘길 때")
            .setSingleChoiceItems(labels, values.indexOf(prefs.edgeMode).coerceAtLeast(0)) { d, i ->
                prefs.edgeMode = values[i]
                lastEdge = ""
                d.dismiss()
            }
            .show()
    }

    fun showTapZoneDialog() {
        val values = listOf("lr", "tb", "off")
        val labels = arrayOf(
            "왼쪽·오른쪽 (왼쪽 이전 / 가운데 메뉴 / 오른쪽 다음)",
            "위·아래 (위 이전 / 가운데 메뉴 / 아래 다음)",
            "사용 안 함 (사이트 기본 동작)",
        )
        AlertDialog.Builder(activity)
            .setTitle("터치 영역")
            .setSingleChoiceItems(labels, values.indexOf(prefs.tapLayout).coerceAtLeast(0)) { d, i ->
                d.dismiss()
                prefs.tapLayout = values[i]
                js("(__nvReader.tapsEnabled = ${values[i] != "off"})")
                onSettingsChanged()
                if (values[i] != "off" && inViewer) showTapGuide()
            }
            .setNeutralButton("안내 보기") { _, _ ->
                if (inViewer) showTapGuide() else toast("소설을 읽는 화면에서 볼 수 있어요")
            }
            .show()
    }

    // ───────────── 터치 영역 안내 ─────────────

    private fun removeTapGuide() {
        tapGuide?.let { root.removeView(it) }
        tapGuide = null
    }

    fun showTapGuide() {
        removeTapGuide()
        if (prefs.tapLayout == "off") return
        js("__nvReader.hideSiteBars()")
        val horizontal = prefs.tapLayout != "tb"
        val density = activity.resources.displayMetrics.density

        val zones = LinearLayout(activity).apply {
            orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        }
        listOf(
            Triple(if (horizontal) "◀\n이전 페이지" else "▲\n이전 페이지", 3f, 0x663B82F6),
            Triple("메뉴\n(이전화·다음화·댓글·\n글꼴·페이지 이동)", 4f, 0x33FFFFFF),
            Triple(if (horizontal) "▶\n다음 페이지" else "▼\n다음 페이지", 3f, 0x6622C55E),
        ).forEach { (text, weight, color) ->
            val tv = TextView(activity).apply {
                this.text = text
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 16f
                setBackgroundColor(color)
            }
            val lp = if (horizontal) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight)
            zones.addView(tv, lp)
        }

        val note = TextView(activity).apply {
            text = buildString {
                if (prefs.volumeKeys) append("볼륨 ▼ 다음 페이지 · 볼륨 ▲ 이전 페이지\n")
                append("메뉴의 ⋯ 버튼으로 앱 설정을 열 수 있어요 · 화면을 탭하면 닫힙니다")
            }
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 13f
            val p = (12 * density).toInt()
            setPadding(p, p, p, p)
            setBackgroundColor(0xCC000000.toInt())
        }

        val guide = FrameLayout(activity).apply {
            setBackgroundColor(0x88000000.toInt())
            isClickable = true
            setOnClickListener { removeTapGuide() }
            addView(zones, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(
                note,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
            )
        }
        root.addView(guide, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tapGuide = guide
    }
}
