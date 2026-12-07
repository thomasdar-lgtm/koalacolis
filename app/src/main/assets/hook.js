// Koalacolis : copie les réponses JSON chargées par la page de suivi
(function () {
  if (window.__koalaHook) return;
  window.__koalaHook = 1;
  function send(u, t) {
    try {
      if (!t || t.length > 3000000 || !window.KoalaCap) return;
      var s = String(t).trim();
      var c = s.charAt(0);
      if (c === '{' || c === '[') window.KoalaCap.json(String(u || ''), s);
    } catch (e) {}
  }
  var of = window.fetch;
  if (of) {
    window.fetch = function () {
      return of.apply(this, arguments).then(function (r) {
        try { r.clone().text().then(function (t) { send(r.url, t); }).catch(function () {}); } catch (e) {}
        return r;
      });
    };
  }
  var P = XMLHttpRequest.prototype, oo = P.open, os = P.send;
  P.open = function (m, u) { this.__koalaUrl = u; return oo.apply(this, arguments); };
  P.send = function () {
    var x = this;
    x.addEventListener('load', function () {
      try {
        if (x.responseType === '' || x.responseType === 'text') send(x.__koalaUrl, x.responseText);
        else if (x.responseType === 'json') send(x.__koalaUrl, JSON.stringify(x.response));
      } catch (e) {}
    });
    return os.apply(this, arguments);
  };
})();
