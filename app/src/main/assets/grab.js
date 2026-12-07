// Koalacolis : texte visible + données JSON intégrées à la page
(function () {
  try {
    var o = [];
    document.querySelectorAll('script[type*="json"]').forEach(function (s) {
      var t = s.textContent || '';
      if (t.length > 20 && t.length < 3000000) o.push(t);
    });
    if (window.KoalaCap) window.KoalaCap.page(document.body ? document.body.innerText : '', JSON.stringify(o), document.title || '');
  } catch (e) {}
  return 1;
})();
