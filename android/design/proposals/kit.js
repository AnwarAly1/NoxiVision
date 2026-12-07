/* Shared by the proposals: icons from the app's own drawables, and a camera picture to judge them over. */
(function () {
  function icon(name) {
    var d = window.NOXI_ICONS[name];
    if (!d) return '';
    if (d.w) return '<svg class="i" viewBox="0 0 ' + d.w + ' ' + d.h + '" aria-hidden="true">' + d.d.map(function (p) { return '<path fill-rule="evenodd" d="' + p + '"/>'; }).join('') + '</svg>';
    return '<svg class="i" viewBox="0 -960 960 960" aria-hidden="true"' + (name === 'chevron_left' ? ' style="transform:scaleX(-1)"' : '') + '>' + d.map(function (p) { return '<path d="' + p + '"/>'; }).join('') + '</svg>';
  }
  window.noxiIcon = icon;

  /* A stand-in for the camera: a desk by a window, with a plant, a mug and a laptop. It is busy on
     purpose, bright at the top and dark at the bottom, so a bar that reads here reads anywhere. */
  var SCENE =
    '<svg viewBox="0 0 390 844" preserveAspectRatio="xMidYMid slice" style="position:absolute;inset:0;width:100%;height:100%">' +
    '<defs><filter id="grain"><feTurbulence type="fractalNoise" baseFrequency=".9" numOctaves="2" seed="4"/><feColorMatrix values="0 0 0 0 .5 0 0 0 0 .5 0 0 0 0 .5 0 0 0 .18 0"/><feComposite in2="SourceGraphic" operator="in"/></filter>' +
    '<radialGradient id="light" cx=".7" cy=".1" r=".9"><stop offset="0" stop-color="#F4EAD8"/><stop offset=".55" stop-color="#B9AE9C"/><stop offset="1" stop-color="#5E574D"/></radialGradient>' +
    '<linearGradient id="desk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#7A5636"/><stop offset="1" stop-color="#3B2717"/></linearGradient></defs>' +
    '<rect width="390" height="844" fill="url(#light)"/>' +
    '<rect x="196" y="40" width="170" height="250" rx="4" fill="#E9F1F6" opacity=".9"/><rect x="279" y="40" width="4" height="250" fill="#8C857B"/><rect x="196" y="163" width="170" height="4" fill="#8C857B"/>' +
    '<rect x="0" y="470" width="390" height="374" fill="url(#desk)"/>' +
    '<path d="M0 470 L390 452 L390 476 L0 492Z" fill="#9A7350" opacity=".7"/>' +
    '<path d="M44 300 q-30 -80 10 -150 q10 60 20 90 q0 -90 50 -130 q-20 80 -10 140 q30 -60 70 -70 q-40 60 -50 130Z" fill="#3E6B3A"/>' +
    '<path d="M60 300 q20 -60 70 -90 q-30 50 -36 96Z" fill="#5B8F4E"/>' +
    '<path d="M50 300 h96 l-12 120 h-72Z" fill="#C9653D"/><rect x="46" y="296" width="104" height="14" rx="3" fill="#D8774E"/>' +
    '<path d="M168 520 h230 l-20 -150 h-190Z" fill="#2B2D31"/><path d="M190 372 h186 l16 140 h-218Z" fill="#9BB6D8"/><path d="M200 384 h168 l12 116 h-192Z" fill="#E7EEF7"/>' +
    '<rect x="214" y="400" width="120" height="8" rx="2" fill="#9AA6B5"/><rect x="214" y="416" width="150" height="6" rx="2" fill="#C2CAD4"/><rect x="214" y="430" width="140" height="6" rx="2" fill="#C2CAD4"/><rect x="214" y="444" width="96" height="6" rx="2" fill="#C2CAD4"/>' +
    '<path d="M150 540 h260 l-10 26 h-240Z" fill="#3A3D43"/>' +
    '<rect x="40" y="548" width="74" height="86" rx="10" fill="#EDE6DA"/><path d="M114 568 q34 4 30 30 q-4 22 -30 22" fill="none" stroke="#EDE6DA" stroke-width="10"/><ellipse cx="77" cy="552" rx="34" ry="8" fill="#5A3A22"/>' +
    '<rect x="0" y="640" width="390" height="204" fill="#1A120C" opacity=".35"/>' +
    '<rect width="390" height="844" filter="url(#grain)"/>' +
    '</svg>';
  window.noxiScene = function () { return SCENE; };

  document.addEventListener('DOMContentLoaded', function () {
    document.querySelectorAll('[data-i]').forEach(function (el) { el.innerHTML = icon(el.getAttribute('data-i')); });
    document.querySelectorAll('.cam').forEach(function (el) { el.insertAdjacentHTML('afterbegin', SCENE); });
    document.querySelectorAll('.phone').forEach(function (el) {
      el.insertAdjacentHTML('afterbegin', '<div class="statusbar"><span>9:41</span><span style="display:flex;gap:6px;align-items:center">5G <span style="width:22px;height:11px;border:1.5px solid #fff;border-radius:3px;position:relative;display:inline-block"><span style="position:absolute;inset:1.5px 6px 1.5px 1.5px;background:#fff;border-radius:1px"></span></span></span></div>');
      el.insertAdjacentHTML('beforeend', '<div class="navbar"></div>');
    });
  });
})();
