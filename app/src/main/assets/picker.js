// 요소 선택 모드: 탭한 요소를 표시하고, 그 요소를 가리키는 CSS 선택자를 앱에 넘깁니다.
(function () {
  if (window.__nvPicker) { window.__nvPicker.start(); return; }

  var cur = null, box = null, on = false;

  function ensureBox() {
    if (box && box.isConnected) return box;
    box = document.createElement('div');
    box.id = '__nv_pick_box';
    box.style.cssText = 'position:fixed;z-index:2147483647;pointer-events:none;display:none;' +
      'border:2px solid #ff3b6b;background:rgba(255,59,107,.2);border-radius:3px;box-sizing:border-box';
    document.documentElement.appendChild(box);
    return box;
  }

  function draw() {
    if (!cur) { if (box) box.style.display = 'none'; return; }
    var r = cur.getBoundingClientRect(), b = ensureBox();
    b.style.display = 'block';
    b.style.left = r.left + 'px';
    b.style.top = r.top + 'px';
    b.style.width = r.width + 'px';
    b.style.height = r.height + 'px';
  }

  function esc(s) {
    return (window.CSS && CSS.escape) ? CSS.escape(s) : s.replace(/([^\w-])/g, '\\$1');
  }

  // 숫자가 길게 붙은 이름이나 상태를 나타내는 이름은 페이지마다 바뀌기 쉬워서 쓰지 않습니다.
  function stableName(n) {
    return n && n.length < 40 && !/\d{3,}/.test(n) &&
      !/^(swiper|s_inv$|active$|on$|show$|hide$|open$|selected$|m_show$|mobile_|no-select$)/.test(n);
  }

  function uniqueId(el) {
    if (!stableName(el.id)) return false;
    try { return document.querySelectorAll('#' + esc(el.id)).length === 1; } catch (e) { return false; }
  }

  function part(el) {
    var tag = el.tagName.toLowerCase();
    // 페이지에서 드물게 쓰이는(더 구별되는) 클래스를 먼저 고릅니다.
    var cls = (typeof el.className === 'string' ? el.className.trim().split(/\s+/) : [])
      .filter(stableName)
      .sort(function (a, b) {
        return document.getElementsByClassName(a).length - document.getElementsByClassName(b).length;
      })
      .slice(0, 2);
    var s = tag + cls.map(function (c) { return '.' + esc(c); }).join('');
    if (tag === 'a' && el.getAttribute('href') && /^\/[\w\-\/]*$/.test(el.getAttribute('href'))) {
      s += '[href="' + el.getAttribute('href') + '"]';
    }
    var p = el.parentElement;
    if (p) {
      var same = [].filter.call(p.children, function (x) {
        try { return x.matches(s); } catch (e) { return false; }
      });
      if (same.length > 1) {
        var sameTag = [].filter.call(p.children, function (x) { return x.tagName === el.tagName; });
        s += ':nth-of-type(' + (sameTag.indexOf(el) + 1) + ')';
      }
    }
    return s;
  }

  function isUnique(sel) {
    try { return document.querySelectorAll(sel).length === 1; } catch (e) { return false; }
  }

  function selectorFor(el) {
    var parts = [], e = el;
    while (e && e.nodeType === 1 && e !== document.body && e !== document.documentElement) {
      if (uniqueId(e)) { parts.unshift('#' + esc(e.id)); return parts.join(' > '); }
      parts.unshift(part(e));
      var sel = parts.join(' > ');
      if (isUnique(sel)) return sel;
      e = e.parentElement;
    }
    return 'body > ' + parts.join(' > ');
  }

  function describe(el) {
    var t = (el.getAttribute('aria-label') || el.getAttribute('alt') || el.innerText || '')
      .replace(/\s+/g, ' ').trim();
    if (!t) { var img = el.querySelector && el.querySelector('img[alt]'); if (img) t = img.alt; }
    if (t.length > 28) t = t.slice(0, 28) + '…';
    return t ? t : '<' + el.tagName.toLowerCase() + '> 영역';
  }

  function report() {
    draw();
    if (cur && window.NvBridge) NvBridge.onPick(selectorFor(cur), describe(cur));
  }

  // 사이트의 터치 동작(링크 이동, 슬라이드 등)을 막습니다. 스크롤은 그대로 됩니다.
  function block(e) { if (on) e.stopPropagation(); }
  function onClick(e) {
    if (!on) return;
    e.preventDefault();
    e.stopPropagation();
    var t = e.target;
    if (!t || t === document.body || t === document.documentElement || t === box) return;
    cur = t;
    report();
  }
  function onScroll() { if (on && cur) draw(); }

  var blocked = ['touchstart', 'touchend', 'mousedown', 'mouseup', 'pointerdown', 'pointerup'];

  window.__nvPicker = {
    start: function () {
      if (on) return;
      on = true;
      blocked.forEach(function (k) { window.addEventListener(k, block, true); });
      window.addEventListener('click', onClick, true);
      window.addEventListener('scroll', onScroll, true);
    },
    stop: function () {
      on = false;
      cur = null;
      blocked.forEach(function (k) { window.removeEventListener(k, block, true); });
      window.removeEventListener('click', onClick, true);
      window.removeEventListener('scroll', onScroll, true);
      draw();
    },
    parent: function () {
      if (cur && cur.parentElement && cur.parentElement !== document.body &&
          cur.parentElement !== document.documentElement) {
        cur = cur.parentElement;
      }
      report();
    },
    clear: function () { cur = null; draw(); }
  };
  window.__nvPicker.start();
})();
