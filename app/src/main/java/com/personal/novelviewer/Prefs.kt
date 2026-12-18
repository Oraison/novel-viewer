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

    /** 이어서 볼 페이지. 없거나 홈과 같으면 null */
    fun resumeUrl(): String? = lastUrl?.takeIf { it != homeUrl && it.trimEnd('/') != homeUrl.trimEnd('/') }

    companion object {
        const val DEFAULT_HOME = "https://novelpia.com/"
    }
}
