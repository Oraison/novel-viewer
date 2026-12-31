package com.personal.novelviewer

import org.json.JSONArray
import org.json.JSONObject

/**
 * 페이지에 넣을 스타일 스크립트를 만듭니다.
 * 숨김 규칙, 다크 모드, 사용자 CSS를 하나의 <style> 요소로 적용하며,
 * 여러 번 실행해도 결과가 같습니다.
 */
object StyleScript {

    // 화면 전체를 반전하고, 사진·영상은 다시 반전해 원래 색으로 되돌립니다.
    // SVG 아이콘(뷰어 메뉴의 검은 아이콘 등)은 페이지와 함께 반전되도록 두어서 어두운 배경에서 밝게 보이게 합니다.
    private const val DARK_CSS = """
html{filter:invert(1) hue-rotate(180deg)!important;background:#fff!important}
img,video,picture,canvas,iframe,svg image,[style*="background-image"]{filter:invert(1) hue-rotate(180deg)!important}
img[src*=".svg"]{filter:none!important}
"""

    /**
     * 소설 뷰어가 열리기 전에 사이트의 읽기 방식 값(viewer_paging)을 앱 설정에 맞춥니다.
     * 페이지 시작 시점에만 실행해야 하므로 따로 등록합니다. 사이트 설정을 따르면 null입니다.
     */
    fun readerModeScript(prefs: Prefs): String? {
        val value = when (prefs.readerMode) {
            "page" -> "'1'"
            "scroll" -> "''"
            else -> return null
        }
        return "(function(){if(location.pathname.indexOf('/viewer/')===0){try{localStorage['viewer_paging']=$value;}catch(e){}}})();"
    }

    fun build(prefs: Prefs): String {
        val rules = JSONArray()
        val presetSelectors = Presets.all.filter { it.id in prefs.enabledPresets }.map { it.selector }
        presetSelectors.forEach { rules.put(JSONObject().put("s", it).put("p", JSONObject.NULL)) }
        prefs.rules.forEach { r ->
            rules.put(JSONObject().put("s", r.selector).put("p", r.scope ?: JSONObject.NULL))
        }
        val extra = (if (prefs.darkMode) DARK_CSS else "") + "\n" + prefs.customCss
        val layoutOrder = JSONArray(prefs.layoutOrder)
        val layoutHidden = JSONArray(prefs.layoutHidden.toList())

        return """
(function(){
  var R=$rules, C=${JSONObject.quote(extra)}, LO=$layoutOrder, LH=$layoutHidden;
  var MAIN='#vue_main_wrapper';
  function match(p){
    if(!p) return true;
    var path=location.pathname;
    if(p==='/') return path==='/'||path==='';
    return path===p||path.indexOf(p+'/')===0;
  }
  // 메인 화면 섹션마다 제목을 이름표(data-nv-key)로 붙입니다.
  function sectionKey(c){
    var t=c.querySelector('.block-title');
    var k=t?t.textContent.replace(/\s+/g,' ').trim():'';
    return k||c.id||'';
  }
  function tagMain(){
    var m=document.querySelector(MAIN);
    if(!m) return;
    for(var i=0;i<m.children.length;i++){
      var c=m.children[i];
      if(c.tagName!=='SECTION') continue;
      var k=sectionKey(c);
      if(k&&c.getAttribute('data-nv-key')!==k) c.setAttribute('data-nv-key',k);
    }
    if(!m.__nvObs){
      // 섹션이 늦게 그려지거나 바뀌어도 이름표를 다시 붙입니다.
      var queued=false;
      m.__nvObs=new MutationObserver(function(){
        if(queued) return;
        queued=true;
        requestAnimationFrame(function(){ queued=false; tagMain(); });
      });
      m.__nvObs.observe(m,{childList:true,subtree:true,characterData:true});
    }
  }
  window.__nvSections=function(){
    tagMain();
    var m=document.querySelector(MAIN), out=[];
    if(!m) return out;
    for(var i=0;i<m.children.length;i++){
      var k=m.children[i].getAttribute('data-nv-key');
      if(k) out.push(k);
    }
    return out;
  };
  function layoutCss(){
    if(!LO.length&&!LH.length) return '';
    var o=MAIN+'{display:flex!important;flex-direction:column!important}\n'+
          MAIN+'>*{order:9999}\n';
    for(var i=0;i<LO.length;i++) o+=MAIN+'>[data-nv-key='+JSON.stringify(LO[i])+']{order:'+i+'}\n';
    for(var j=0;j<LH.length;j++) o+=MAIN+'>[data-nv-key='+JSON.stringify(LH[j])+']{display:none!important}\n';
    return o;
  }
  function css(){
    var o='';
    for(var i=0;i<R.length;i++){
      if(match(R[i].p)) o+=R[i].s+'{display:none!important}\n';
    }
    if(match('/')) o+=layoutCss();
    return o+C;
  }
  function apply(){
    tagMain();
    var s=document.getElementById('__nv_style');
    if(!s){
      s=document.createElement('style');
      s.id='__nv_style';
      (document.head||document.documentElement).appendChild(s);
    }
    var t=css();
    if(s.textContent!==t) s.textContent=t;
  }
  window.__nvApply=apply;
  // 배치 편집 중 미리보기용: 저장하지 않고 순서·숨김만 바꿔 적용합니다.
  window.__nvSetLayout=function(o,h){ LO=o; LH=h; apply(); };
  apply();
  if(!window.__nvHooked){
    window.__nvHooked=true;
    // 페이지 이동 없이 주소만 바뀌는 경우에도 다시 적용합니다.
    ['pushState','replaceState'].forEach(function(k){
      var orig=history[k];
      history[k]=function(){ var r=orig.apply(this,arguments); try{window.__nvApply();}catch(e){} return r; };
    });
    window.addEventListener('popstate',function(){ window.__nvApply(); });
    document.addEventListener('DOMContentLoaded',function(){ window.__nvApply(); });

    // 사이트는 링크를 누르면 '페이지 로딩' 표시(.loads)를 먼저 띄우고, 새 페이지에서만 지웁니다.
    // 이동이 일어나지 않으면(다른 앱으로 열기, 같은 페이지, 뒤로 오기) 계속 남으므로 대신 지웁니다.
    window.__nvHideLoads=function(){
      document.querySelectorAll('body > .loads').forEach(function(l){ l.style.display='none'; });
    };
    window.addEventListener('pageshow',function(){ window.__nvHideLoads(); });
    var loadsSince=0;
    setInterval(function(){
      var l=document.querySelector('body > .loads');
      if(!l || l.offsetHeight===0){ loadsSince=0; return; }
      if(!loadsSince) loadsSince=Date.now();
      else if(Date.now()-loadsSince>5000){ window.__nvHideLoads(); loadsSince=0; }
    },1000);

    // 하단 메뉴(홈·알림·최근기록)는 화면 아래에 떠 있고, 그 밑 공간은 원래 푸터가 채웁니다.
    // 푸터를 숨기면 마지막 내용이 메뉴에 가려지므로, 메뉴 높이만큼 페이지 아래에 여백을 둡니다.
    window.__nvPadNav=function(){
      var b=document.body; if(!b) return;
      var n=document.getElementById('bottom-nav-bar');
      var h=0;
      if(n && n.offsetHeight>0){
        var cs=getComputedStyle(n);
        if(cs.position==='fixed' && cs.display!=='none' && cs.visibility!=='hidden') h=n.offsetHeight;
      }
      var want=h? h+'px' : '';
      if(b.style.getPropertyValue('padding-bottom')!==want){
        if(want) b.style.setProperty('padding-bottom',want,'important');
        else b.style.removeProperty('padding-bottom');
      }
    };
    document.addEventListener('DOMContentLoaded',function(){ window.__nvPadNav(); });
    window.addEventListener('resize',function(){ window.__nvPadNav(); });
    setInterval(function(){ window.__nvPadNav(); },1000);
  }
  if(window.__nvPadNav) window.__nvPadNav();
})();
""".trimIndent()
    }
}
