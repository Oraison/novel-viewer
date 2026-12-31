package com.personal.novelviewer

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * 숨길 요소 하나.
 * @param selector CSS 선택자
 * @param label 목록에 보여줄 설명
 * @param scope null이면 모든 페이지, "/"이면 메인 화면만, "/viewer" 같은 값이면 그 경로 아래에서만
 */
data class HideRule(val selector: String, val label: String, val scope: String?)

/** 미리 준비해 둔 숨김 항목. 사이트가 개편되면 선택자가 맞지 않을 수 있습니다. */
data class Preset(val id: String, val label: String, val selector: String)

object Presets {
    val all = listOf(
        Preset("novelchat_header", "상단 노벨챗(CHAT) 버튼", ".slogo-novelchat"),
        Preset("novelchat_section", "메인 '채팅으로' 노벨챗 코너", "section.chatple-curation"),
        Preset("webtoon_tab", "상단 웹툰 탭", ".top_nav a[href=\"/comic_main\"]"),
        Preset("top_banner", "메인 상단 배너 슬라이드", ".main-slide-wrapper"),
        Preset("review", "메인 우수 리뷰", "#review_curation_swiper"),
        Preset("event_banner", "메인 진행중인 이벤트", "#main_event_banner_swiper"),
        Preset("bottom_nav_chat", "하단 메뉴바의 채팅 버튼", "#bottom-nav-bar .bt-nv-menu:has(img[src*=\"nv_icon_chat\"])"),
        Preset("bottom_nav_event", "하단 메뉴바의 이벤트 버튼", "#bottom-nav-bar .bt-nv-menu.event"),
        Preset("bottom_nav", "하단 메뉴바 전체 (홈·채팅·알림·최근기록)", "#bottom-nav-bar"),
        Preset("copyright", "하단 저작권 안내 띠", "#copyright_bar"),
        Preset("footer", "페이지 맨 아래 푸터", "body > footer"),
    )
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var homeUrl: String
        get() = sp.getString("homeUrl", null) ?: DEFAULT_HOME
        set(v) = sp.edit { putString("homeUrl", v) }

    var lastUrl: String?
        get() = sp.getString("lastUrl", null)
        set(v) = sp.edit { putString("lastUrl", v) }

    /** 마지막으로 보던 페이지의 제목(이어 보기 확인 창에 표시) */
    var lastTitle: String?
        get() = sp.getString("lastTitle", null)
        set(v) = sp.edit { putString("lastTitle", v) }

    /** 앱을 열 때: "ask" 매번 묻기, "last" 바로 이어서 보기, "home" 메인 화면 */
    var startMode: String
        get() = sp.getString("startMode", null)
            ?: if (sp.getBoolean("rememberLast", true)) "ask" else "home"
        set(v) = sp.edit { putString("startMode", v) }

    var darkMode: Boolean
        get() = sp.getBoolean("darkMode", false)
        set(v) = sp.edit { putBoolean("darkMode", v) }

    var textZoom: Int
        get() = sp.getInt("textZoom", 100)
        set(v) = sp.edit { putInt("textZoom", v) }

    var pullToRefresh: Boolean
        get() = sp.getBoolean("pullToRefresh", true)
        set(v) = sp.edit { putBoolean("pullToRefresh", v) }

    var customCss: String
        get() = sp.getString("customCss", "") ?: ""
        set(v) = sp.edit { putString("customCss", v) }

    var enabledPresets: Set<String>
        get() = sp.getStringSet("enabledPresets", emptySet()) ?: emptySet()
        set(v) = sp.edit { putStringSet("enabledPresets", HashSet(v)) }

    var rules: List<HideRule>
        get() {
            val raw = sp.getString("rules", null) ?: return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    HideRule(
                        selector = o.getString("s"),
                        label = o.optString("l", o.getString("s")),
                        scope = if (o.isNull("p")) null else o.optString("p"),
                    )
                }
            }.getOrDefault(emptyList())
        }
        set(v) {
            val arr = JSONArray()
            v.forEach { r ->
                arr.put(JSONObject().apply {
                    put("s", r.selector)
                    put("l", r.label)
                    put("p", r.scope ?: JSONObject.NULL)
                })
            }
            sp.edit { putString("rules", arr.toString()) }
        }

    /** 메인 화면 섹션 순서 (섹션 제목 목록). 비어 있으면 사이트 기본 순서입니다. */
    var layoutOrder: List<String>
        get() = runCatching {
            val arr = JSONArray(sp.getString("layoutOrder", "[]"))
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
        set(v) = sp.edit { putString("layoutOrder", JSONArray(v).toString()) }

    /** 메인 화면에서 숨긴 섹션 제목 */
    var layoutHidden: Set<String>
        get() = runCatching {
            val arr = JSONArray(sp.getString("layoutHidden", "[]"))
            (0 until arr.length()).map { arr.getString(it) }.toSet()
        }.getOrDefault(emptySet())
        set(v) = sp.edit { putString("layoutHidden", JSONArray(v.toList()).toString()) }

    /** 소설 뷰어 읽기 방식: "scroll"(상하 스크롤), "page"(좌우 넘김), ""(사이트 설정을 따름) */
    var readerMode: String
        get() = sp.getString("readerMode", "") ?: ""
        set(v) = sp.edit { putString("readerMode", v) }

    /** 볼륨 키로 페이지 넘기기 */
    var volumeKeys: Boolean
        get() = sp.getBoolean("volumeKeys", true)
        set(v) = sp.edit { putBoolean("volumeKeys", v) }

    /**
     * 회차의 마지막(첫) 페이지에서 더 넘길 때:
     * "confirm" 안내 후 한 번 더 넘기면 이동, "direct" 바로 다음화(이전화)
     */
    var edgeMode: String
        get() = if (sp.getString("edgeMode", null) == "direct") "direct" else "confirm"
        set(v) = sp.edit { putString("edgeMode", v) }

    /** 터치 영역 배치: "lr"(왼쪽·오른쪽), "tb"(위·아래), "off"(사이트 기본 동작) */
    var tapLayout: String
        get() = sp.getString("tapLayout", "lr") ?: "lr"
        set(v) = sp.edit { putString("tapLayout", v) }

    /** 터치 영역 안내를 한 번 보여줬는지 */
    var tapGuideShown: Boolean
        get() = sp.getBoolean("tapGuideShown", false)
        set(v) = sp.edit { putBoolean("tapGuideShown", v) }

    /** 앱을 열 때 새 버전이 있는지 확인(하루 한 번) */
    var autoUpdateCheck: Boolean
        get() = sp.getBoolean("autoUpdateCheck", true)
        set(v) = sp.edit { putBoolean("autoUpdateCheck", v) }

    /** 마지막으로 업데이트를 확인한 시각(ms) */
    var lastUpdateCheck: Long
        get() = sp.getLong("lastUpdateCheck", 0L)
        set(v) = sp.edit { putLong("lastUpdateCheck", v) }

    /** '이 버전 건너뛰기'를 고른 버전. 자동 확인에서만 건너뜁니다. */
    var skippedVersion: String?
        get() = sp.getString("skippedVersion", null)
        set(v) = sp.edit { putString("skippedVersion", v) }

    /** 이어서 볼 소설 회차. 예전 버전이 저장한 소설 외 페이지는 무시합니다. */
    fun resumeUrl(): String? = lastUrl?.takeIf { ReaderController.isViewerUrl(it) }

    /**
     * 모든 설정을 JSON으로 내보냅니다(숨김 규칙, 프리셋, 메인 배치, 읽기 설정 등).
     * 값마다 형식(t)을 같이 적어서 가져올 때 그대로 되살립니다.
     */
    fun exportJson(): String {
        val settings = JSONObject()
        sp.all.forEach { (key, value) ->
            val entry = when (value) {
                is String -> JSONObject().put("t", "s").put("v", value)
                is Boolean -> JSONObject().put("t", "b").put("v", value)
                is Int -> JSONObject().put("t", "i").put("v", value)
                is Long -> JSONObject().put("t", "l").put("v", value)
                is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
                is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(value.map { it.toString() }))
                else -> null
            }
            if (entry != null) settings.put(key, entry)
        }
        return JSONObject()
            .put("app", EXPORT_APP)
            .put("format", 1)
            .put("settings", settings)
            .toString(2)
    }

    /**
     * 내보낸 JSON으로 지금 설정을 모두 바꿉니다. 형식이 맞지 않으면 아무것도 바꾸지 않고 예외를 던집니다.
     * @return 가져온 설정 개수
     */
    fun importJson(text: String): Int {
        val root = JSONObject(text)
        require(root.optString("app") == EXPORT_APP) { "노벨 뷰어 설정 파일이 아닙니다" }
        val settings = root.getJSONObject("settings")
        // 먼저 전부 읽어 본 뒤에 저장합니다(중간에 실패해도 기존 설정이 남도록).
        val values = settings.keys().asSequence().map { key ->
            val e = settings.getJSONObject(key)
            key to when (e.getString("t")) {
                "s" -> e.getString("v")
                "b" -> e.getBoolean("v")
                "i" -> e.getInt("v")
                "l" -> e.getLong("v")
                "f" -> e.getDouble("v").toFloat()
                "set" -> e.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> throw IllegalArgumentException("알 수 없는 설정 형식: $key")
            }
        }.toList()
        sp.edit(commit = true) {
            clear()
            values.forEach { (key, v) ->
                when (v) {
                    is String -> putString(key, v)
                    is Boolean -> putBoolean(key, v)
                    is Int -> putInt(key, v)
                    is Long -> putLong(key, v)
                    is Float -> putFloat(key, v)
                    is Set<*> -> putStringSet(key, v.map { it.toString() }.toSet())
                }
            }
        }
        return values.size
    }

    companion object {
        const val DEFAULT_HOME = "https://novelpia.com/"
        private const val EXPORT_APP = "novel-viewer"
    }
}
