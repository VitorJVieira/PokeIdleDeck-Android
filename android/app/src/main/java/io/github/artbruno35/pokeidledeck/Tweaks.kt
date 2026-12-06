package io.github.artbruno35.pokeidledeck

/**
 * Scripts injetados nas páginas do jogo.
 *
 * O WebView do Android não tem "mudo" por aba, então o som é cortado por JavaScript:
 * o script de início de documento embrulha o AudioContext e o play() dos elementos de mídia
 * antes do jogo carregar, e o [apply] liga/desliga o som depois.
 */
object Tweaks {

    const val DOC_START = """
(function () {
  if (window.__pid) return;
  var p = window.__pid = { ctx: [], muted: false };
  try { p.muted = localStorage.getItem('__pidMuted') === '1'; } catch (e) {}

  var AC = window.AudioContext || window.webkitAudioContext;
  if (AC) {
    p.resume = AC.prototype.resume;
    AC.prototype.resume = function () {
      if (p.muted) return Promise.resolve();
      return p.resume.apply(this, arguments);
    };
    var Wrapped = function () {
      var c = Reflect.construct(AC, arguments, new.target || Wrapped);
      p.ctx.push(c);
      if (p.muted) { try { c.suspend(); } catch (e) {} }
      return c;
    };
    Wrapped.prototype = AC.prototype;
    window.AudioContext = Wrapped;
    if (window.webkitAudioContext) window.webkitAudioContext = Wrapped;
  }

  var play = HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play = function () {
    if (p.muted) this.muted = true;
    return play.apply(this, arguments);
  };
})();
"""

    private const val ULTRA_CSS =
        "*,*::before,*::after{animation:none!important;transition:none!important;" +
            "scroll-behavior:auto!important}"

    fun apply(ultra: Boolean, zoom: Int, muted: Boolean): String = """
(function () {
  var p = window.__pid || (window.__pid = { ctx: [] });
  var muted = $muted;
  p.muted = muted;
  try { localStorage.setItem('__pidMuted', muted ? '1' : '0'); } catch (e) {}
  document.querySelectorAll('audio,video').forEach(function (m) { m.muted = muted; });
  p.ctx.forEach(function (c) {
    try { if (muted) c.suspend(); else (p.resume || c.resume).call(c); } catch (e) {}
  });

  var s = document.getElementById('__pidUltra');
  if ($ultra) {
    if (!s) {
      s = document.createElement('style');
      s.id = '__pidUltra';
      s.textContent = '$ULTRA_CSS';
      (document.head || document.documentElement).appendChild(s);
    }
  } else if (s) { s.remove(); }

  document.documentElement.style.zoom = ${if (zoom == 100) "''" else "'${zoom / 100.0}'"};
})();
"""
}
