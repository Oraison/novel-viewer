// 소설 뷰어(/viewer/) 제어: 사이트에 이미 있는 기능(page_next, page_goto 등)을 앱에서 쓰기 쉽게 감쌉니다.
(function () {
  if (window.__nvReader || !/^\/viewer\//.test(location.pathname)) return;

  function call(fn) {
    try { return fn(); } catch (e) { return undefined; }
  }

  function box() { return document.getElementById('novel_box'); }
  function prevEl() { return document.querySelector('.menu-bottom-item[onclick*="/viewer/"]'); }
  function nextEl() { return document.querySelector('.menu-next-item'); }

  var R = window.__nvReader = {
    tapsEnabled: window.__nvTapsDefault === true,

    isPaged: function () { return localStorage['viewer_paging'] == 1; },

    commentOpen: function () {
      return call(function () { return option_btn_comment == 1; }) === true;
    },

    state: function () {
      var paged = R.isPaged(), page = 1, max = 1, atStart = true, atEnd = true;
      if (paged) {
        page = call(function () { return this_page; }) || 1;
        max = call(function () { return max_page; }) || 1;
        atStart = page <= 1;
        atEnd = page >= max;
      } else {
        var b = box();
        if (b) {
          var h = b.clientHeight || 1;
          max = Math.max(1, Math.ceil((b.scrollHeight - h) / h) + 1);
          page = Math.min(max, Math.round(b.scrollTop / h) + 1);
          atStart = b.scrollTop <= 2;
          atEnd = b.scrollTop + h >= b.scrollHeight - 4;
          if (atEnd) page = max;
        }
      }
      var t = (document.title || '').split(' - ');
      return {
        paged: paged, page: page, max: max, atStart: atStart, atEnd: atEnd,
        comment: R.commentOpen(), hasPrev: !!prevEl(), hasNext: !!nextEl(),
        title: t[t.length - 1] || ''
      };
    },

    // 반환값: 'ok' | 'end' (마지막 페이지) | 'comment' (댓글 창이 열려 있음)
    next: function () {
      if (R.commentOpen()) return 'comment';
      if (R.state().atEnd) return 'end';
      call(function () { page_next(); });
      return 'ok';
    },

    // 반환값: 'ok' | 'start' (첫 페이지) | 'comment'
    prev: function () {
      if (R.commentOpen()) return 'comment';
      if (R.state().atStart) return 'start';
      call(function () { page_back(); });
      return 'ok';
    },

    goTo: function (n) {
      call(function () { move_key = 0; });
      call(function () { page_goto(n); });
    },

    nextEp: function () { var e = nextEl(); if (e) e.click(); return !!e; },
    prevEp: function () { var e = prevEl(); if (e) e.click(); return !!e; },
    toggleComments: function () {
      var wasOpen = R.commentOpen();
      call(function () { btn_comment2(); });
      if (wasOpen) R.hideSiteBars();
    },
    // 사이트의 글꼴 설정 창(#theme_box)은 위쪽 메뉴(#header_bar) 안에 있어서, 위쪽 메뉴를 먼저 보여줘야 합니다.
    openSettings: function () {
      call(function () { if (toggle_navi == 1) navi_view(); });
      call(function () { $('#header_bar').show(); toggle_navi = 0; });
      call(function () { if (option_btn_theme != 1) btn_theme2(); });
    },
    openList: function () { call(function () { btn_list2(); }); },

    // 사이트 자체의 위·아래 메뉴, 글꼴 설정, 목차가 열려 있는지
    // 목차는 주소 끝의 #lists로 열고 닫힙니다.
    listOpen: function () { return location.hash === '#lists'; },

    siteUiOpen: function () {
      var h = document.getElementById('header_bar');
      return R.listOpen() ||
        call(function () { return option_btn_theme == 1; }) === true ||
        !!(h && getComputedStyle(h).display !== 'none');
    },

    // 사이트 메뉴를 모두 닫습니다(앱 메뉴를 쓰므로).
    hideSiteBars: function () {
      if (R.listOpen()) call(function () { btn_list2(); });
      call(function () {
        $('#footer_bar').hide(); $('#header_bar').hide(); $('#theme_box').hide(); $('#float-menu').hide();
      });
      call(function () { up_down_btn_view('off'); });
      call(function () { toggle_navi = 1; option_btn_theme = 0; });
    },

    // 사이트 원래 메뉴(위·아래 바)를 엽니다.
    showSiteBars: function () {
      call(function () { if (toggle_navi == 1) navi_view(); });
    },

    toggleSiteUi: function () {
      if (R.siteUiOpen()) R.hideSiteBars(); else R.showSiteBars();
    },

    // 읽기 방식이 앱 설정과 다르면 사이트 기능으로 바꿉니다(페이지가 다시 열립니다).
    ensureMode: function (mode) {
      if (mode === 'page' && !R.isPaged()) call(function () { viewer_2_btn(); });
      else if (mode === 'scroll' && R.isPaged()) call(function () { viewer_1_btn(); });
    }
  };

  // 본문을 탭하면 사이트 메뉴 대신 앱에 위치를 알려줍니다.
  function isReadingArea(t) {
    if (!t || !t.closest) return false;
    if (!t.closest('#novel_box, #novel_drawing_page_c, #viewer_no_drag')) return false;
    if (t.closest('a, button, input, select, textarea, label, #comment_box, #theme_box, #header_bar, #footer_bar, .modal')) return false;
    var oc = t.closest('[onclick]');
    if (oc && !/navi_view|page_back|page_next/.test(oc.getAttribute('onclick'))) return false;
    return true;
  }

  window.addEventListener('click', function (e) {
    if (!R.tapsEnabled || R.commentOpen() || !isReadingArea(e.target)) return;
    e.preventDefault();
    e.stopPropagation();
    e.stopImmediatePropagation();
    // 사이트 메뉴(글꼴 설정 등)가 열려 있으면 그것만 닫습니다.
    if (R.siteUiOpen()) { R.hideSiteBars(); return; }
    if (window.NvBridge) NvBridge.onReaderTap(e.clientX / window.innerWidth, e.clientY / window.innerHeight);
  }, true);

  // ── 페이지 이동 슬라이더: 사이트 아래 메뉴 바로 위에 붙고, 메뉴와 함께 보였다 숨겨집니다 ──
  var bar = null, range = null, label = null, dragging = false, queued = false;

  function footer() { return document.getElementById('footer_bar'); }
  function shown(el) { return !!(el && getComputedStyle(el).display !== 'none' && el.offsetHeight > 0); }

  function buildBar() {
    if (bar && bar.isConnected) return;
    bar = document.createElement('div');
    bar.id = '__nv_page_bar';
    bar.style.cssText = 'position:fixed;left:0;right:0;z-index:2147483000;display:none;align-items:center;' +
      'gap:10px;padding:4px 8px 4px 16px;box-sizing:border-box;border-top:1px solid rgba(128,128,128,.25);' +
      'font-size:13px;font-family:inherit';

    label = document.createElement('span');
    label.style.cssText = 'min-width:58px;white-space:nowrap';

    range = document.createElement('input');
    range.type = 'range';
    range.min = 1;
    range.step = 1;
    range.style.cssText = 'flex:1;margin:0;height:32px;accent-color:#6b5ce7';
    range.addEventListener('input', function () {
      dragging = true;
      label.textContent = range.value + ' / ' + range.max;
    });
    range.addEventListener('change', function () {
      dragging = false;
      R.goTo(parseInt(range.value, 10));
      setTimeout(sync, 400);
    });

    var menu = document.createElement('span');
    menu.textContent = '⋯';
    menu.setAttribute('role', 'button');
    menu.setAttribute('aria-label', '앱 메뉴');
    menu.style.cssText = 'font-size:24px;line-height:1;padding:0 8px 6px 8px;cursor:pointer';
    menu.addEventListener('click', function () { if (window.NvBridge) NvBridge.openAppMenu(); });

    // 슬라이더를 끌 때 사이트의 좌우 스와이프(페이지 넘김)가 같이 일어나지 않게 합니다.
    ['touchstart', 'touchmove', 'touchend', 'mousedown', 'click'].forEach(function (k) {
      bar.addEventListener(k, function (e) { e.stopPropagation(); });
    });

    bar.appendChild(label);
    bar.appendChild(range);
    bar.appendChild(menu);
    document.body.appendChild(bar);
  }

  function sync() {
    var f = footer();
    if (!shown(f) || R.commentOpen() || R.listOpen()) {
      if (bar) bar.style.display = 'none';
      return;
    }
    buildBar();
    var cs = getComputedStyle(f);
    var bg = cs.backgroundColor;
    bar.style.background = (!bg || bg === 'rgba(0, 0, 0, 0)' || bg === 'transparent') ? '#fff' : bg;
    bar.style.color = cs.color;
    bar.style.bottom = Math.max(0, window.innerHeight - f.getBoundingClientRect().top) + 'px';
    bar.style.display = 'flex';
    if (!dragging) {
      var s = R.state();
      range.max = s.max;
      range.value = s.page;
      label.textContent = s.page + ' / ' + s.max;
    }
  }

  function syncSoon() {
    if (queued) return;
    queued = true;
    setTimeout(function () { queued = false; sync(); }, 30);
  }

  function watch(id, opts) {
    var el = document.getElementById(id);
    if (el) new MutationObserver(syncSoon).observe(el, opts);
  }

  // 사이트 메뉴가 열리고 닫힐 때, 페이지가 넘어갈 때마다 다시 맞춥니다.
  function setup() {
    watch('footer_bar', { attributes: true, attributeFilter: ['style', 'class'] });
    watch('comment_box', { attributes: true, attributeFilter: ['style', 'class'] });
    ['novel_box', 'novel_drawing_page_c'].forEach(function (id) {
      var el = document.getElementById(id);
      if (el) el.addEventListener('scroll', function () { if (bar && bar.style.display !== 'none') syncSoon(); }, { passive: true });
    });
    syncSoon();
  }
  window.addEventListener('hashchange', syncSoon);
  window.addEventListener('resize', syncSoon);

  // 앱이 페이지 시작 시점에 넣으므로, 사이트 화면(DOM)이 만들어진 뒤에 연결합니다.
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', setup);
  else setup();

  // 놓친 변화가 있어도 메뉴와 슬라이더가 어긋난 채로 남지 않게 가볍게 확인합니다.
  setInterval(function () {
    if (document.hidden) return;
    var f = footer();
    var want = shown(f) && !R.commentOpen() && !R.listOpen();
    var has = !!(bar && bar.style.display !== 'none');
    if (want !== has) sync();
  }, 300);
})();
