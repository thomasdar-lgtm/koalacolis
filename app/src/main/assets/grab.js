// Koalacolis : texte visible + données JSON intégrées + lignes des tableaux (même repliés)
(function () {
  try {
    var o = [];
    document.querySelectorAll('script[type*="json"]').forEach(function (s) {
      var t = s.textContent || '';
      if (t.length > 20 && t.length < 3000000) o.push(t);
    });
    var rows = [];
    document.querySelectorAll('tr').forEach(function (tr) {
      if (rows.length > 300) return;
      var cells = [];
      tr.querySelectorAll('td,th').forEach(function (c) {
        var h = (c.innerHTML || '').replace(/<br\s*\/?>/gi, '\n').replace(/<[^>]+>/g, ' ');
        cells.push(h.split('\n').map(function (x) { return x.replace(/\s+/g, ' ').trim(); }).filter(function (x) { return x; }).join(' ¦ '));
      });
      var line = cells.filter(function (x) { return x; }).join(' ¦ ');
      if (line) rows.push(line);
    });
    if (window.KoalaCap) window.KoalaCap.page(document.body ? document.body.innerText : '', JSON.stringify(o), document.title || '', rows.join('\n'));
  } catch (e) {}
  return 1;
})();
