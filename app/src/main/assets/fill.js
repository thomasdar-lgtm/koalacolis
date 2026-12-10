// Koalacolis : remplit le formulaire de suivi officiel (numéro + code postal), comme le ferait une personne
(function (num, cp) {
  try {
    var inputs = Array.prototype.slice.call(document.querySelectorAll('input[type="text"],input[type="search"],input[type="tel"],input[type="number"],input:not([type])'))
      .filter(function (i) { return !i.disabled && i.type !== 'hidden'; });
    if (!inputs.length) return 0;
    var desc = function (i) {
      var lab = i.id ? document.querySelector('label[for="' + i.id + '"]') : null;
      return ((i.name || '') + ' ' + (i.id || '') + ' ' + (i.placeholder || '') + ' ' + (i.getAttribute('aria-label') || '') + ' ' + (lab ? lab.textContent : '')).toLowerCase();
    };
    var cpInp = inputs.filter(function (i) { return /postal|zip|\bcp\b|codepostal|code_postal|postcode/.test(desc(i)); })[0];
    var numInp = inputs.filter(function (i) { return i !== cpInp && /colis|suivi|track|num|parcel|exp/.test(desc(i)); })[0] ||
      inputs.filter(function (i) { return i !== cpInp; })[0];
    if (!cpInp && inputs.length > 1) cpInp = inputs.filter(function (i) { return i !== numInp; })[0];
    var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    var put = function (inp, v) {
      if (!inp || !v) return;
      setter.call(inp, v);
      inp.dispatchEvent(new Event('input', { bubbles: true }));
      inp.dispatchEvent(new Event('change', { bubbles: true }));
    };
    put(numInp, num); put(cpInp, cp);
    var f = (numInp && numInp.form) || (cpInp && cpInp.form);
    var btn = (f && f.querySelector('button[type="submit"],input[type="submit"],button:not([type])')) ||
      document.querySelector('button[type="submit"],input[type="submit"]') ||
      Array.prototype.slice.call(document.querySelectorAll('button,a,input[type="button"]')).filter(function (b) { return /suivre|rechercher|valider|ok/i.test(b.textContent || b.value || ''); })[0];
    if (btn) btn.click(); else if (f) f.submit();
    return 1;
  } catch (e) { return 0; }
})(NUM, CP);
