// Koalacolis : remplit le formulaire de suivi officiel avec le numéro, comme le ferait une personne
(function (num) {
  try {
    var inputs = Array.prototype.slice.call(document.querySelectorAll('input[type="text"],input[type="search"],input:not([type])'));
    var re = /colis|suivi|track|num|parcel|exp/i;
    var inp = inputs.filter(function (i) { return re.test((i.name || '') + ' ' + (i.id || '') + ' ' + (i.placeholder || '') + ' ' + (i.getAttribute('aria-label') || '')); })[0] || inputs[0];
    if (!inp) return 0;
    var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    setter.call(inp, num);
    inp.dispatchEvent(new Event('input', { bubbles: true }));
    inp.dispatchEvent(new Event('change', { bubbles: true }));
    var f = inp.form;
    var btn = (f && f.querySelector('button[type="submit"],input[type="submit"],button:not([type])')) ||
      document.querySelector('button[type="submit"],input[type="submit"]');
    if (btn) btn.click(); else if (f) f.submit();
    else inp.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', keyCode: 13, bubbles: true }));
    return 1;
  } catch (e) { return 0; }
})(NUM);
