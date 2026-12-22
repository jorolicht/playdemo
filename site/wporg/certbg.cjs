/**
 * Gezeichnete Hintergrundbilder der Urkunden je Sportart (SVG, A4 hochkant 1414 × 2000 px) für die Screenshots auf
 * WordPress.org. make_assets.cjs rendert sie als JPG nach site/wporg/certbg/ und lädt sie in den Testturnieren hoch.
 * Die Urkunde hellt das Bild auf (70 % Weiß), die Farben dürfen daher kräftig sein.
 */

const W = 1414;
const H = 2000;

/**
 * Rahmen eines SVG-Dokuments mit Farbverlauf von oben (hell) nach unten (Sportfarbe).
 *
 * @param top    Farbe oben
 * @param bottom Farbe unten
 * @param body   Inhalt
 * @returns SVG-Quelltext
 */
function svg(top, bottom, body) {
  return `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}">
<defs><linearGradient id="bg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${top}"/><stop offset="1" stop-color="${bottom}"/></linearGradient></defs>
<rect width="${W}" height="${H}" fill="url(#bg)"/>${body}</svg>`;
}

/** Netzmuster (Maschen) mit Farbe c. */
const mesh = (id, c, s = 18) =>
  `<pattern id="${id}" width="${s}" height="${s}" patternUnits="userSpaceOnUse"><path d="M0 0H${s}V${s}" fill="none" stroke="${c}" stroke-width="2"/></pattern>`;

/** Tischtennis: Platte in Perspektive, zwei Schläger, Ball mit Flugbahn. */
function tt() {
  const paddle = (x, y, rot, rubber) => `<g transform="translate(${x} ${y}) rotate(${rot}) scale(0.8)">
    <rect x="-28" y="120" width="56" height="190" rx="18" fill="#b5803f"/><rect x="-28" y="120" width="56" height="190" rx="18" fill="none" stroke="#7a5124" stroke-width="6"/>
    <circle r="165" fill="#d9b48a"/><circle r="152" fill="${rubber}"/></g>`;
  return svg('#e8f2fc', '#0f4c99', `<defs>${mesh('ttnet', '#ffffff', 14)}</defs>
  <g transform="translate(0 800) scale(1 0.6)" opacity="0.6"><rect y="1500" width="${W}" height="500" fill="#0b3772" opacity="0.6"/>
  <rect x="210" y="1760" width="34" height="200" fill="#222"/><rect x="1170" y="1760" width="34" height="200" fill="#222"/>
  <rect x="470" y="1300" width="26" height="120" fill="#222"/><rect x="918" y="1300" width="26" height="120" fill="#222"/>
  <polygon points="400,1250 1014,1250 1294,1770 120,1770" fill="#1565c0" stroke="#fff" stroke-width="14"/>
  <polygon points="120,1770 1294,1770 1294,1800 120,1800" fill="#0d3f80"/>
  <line x1="707" y1="1250" x2="707" y2="1770" stroke="#fff" stroke-width="6"/>
  <rect x="240" y="1420" width="934" height="80" fill="url(#ttnet)" stroke="#333" stroke-width="3"/>
  <rect x="240" y="1414" width="934" height="12" fill="#fff"/>
  <rect x="226" y="1400" width="16" height="110" fill="#333"/><rect x="1172" y="1400" width="16" height="110" fill="#333"/></g>
  ${paddle(150, 1000, -18, '#c62828')}${paddle(1264, 880, 20, '#1b1b1b')}
  <circle cx="1250" cy="1300" r="40" fill="#ff8f00"/><circle cx="1236" cy="1286" r="12" fill="#ffd180"/>`);
}

/** Badminton: Netz, Feldlinien, Federball und Schläger. */
function bd() {
  const feathers = Array.from({ length: 9 }, (_, i) => {
    const x = -110 + i * 27.5;
    return `<line x1="${x * 0.32}" y1="60" x2="${x}" y2="330" stroke="#c9c9c9" stroke-width="3"/>`;
  }).join('');
  return svg('#e2f5f6', '#006670', `<defs>${mesh('bdnet', '#ffffff', 22)}
    <clipPath id="head"><ellipse cx="0" cy="0" rx="150" ry="205"/></clipPath>
    <pattern id="str" width="20" height="20" patternUnits="userSpaceOnUse"><path d="M0 0H20V20" fill="none" stroke="#e0e0e0" stroke-width="2"/></pattern></defs>
  <g transform="translate(0 1100) scale(1 0.45)" opacity="0.6"><polygon points="300,1380 1114,1380 1414,2000 0,2000" fill="#2e7d6b"/>
  <g stroke="#fff" stroke-width="10" fill="none"><polygon points="300,1380 1114,1380 1414,2000 0,2000"/>
    <line x1="707" y1="1380" x2="707" y2="2000"/><line x1="190" y1="1610" x2="1224" y2="1610"/><line x1="340" y1="1380" x2="60" y2="2000"/><line x1="1074" y1="1380" x2="1354" y2="2000"/></g>
  <rect x="90" y="1150" width="1234" height="230" fill="url(#bdnet)"/><rect x="90" y="1140" width="1234" height="22" fill="#fff"/>
  <rect x="70" y="1130" width="24" height="420" fill="#424242"/><rect x="1320" y="1130" width="24" height="420" fill="#424242"/></g>
  <g transform="translate(1260 800) rotate(-20) scale(0.8)">
    <path d="M-35 60 L35 60 L110 330 Q0 360 -110 330 Z" fill="#fafafa" stroke="#bdbdbd" stroke-width="4"/>${feathers}
    <path d="M-104 300 Q0 330 104 300" fill="none" stroke="#00838f" stroke-width="8"/>
    <rect x="-40" y="40" width="80" height="26" rx="6" fill="#00838f"/>
    <path d="M-40 44 A40 50 0 0 1 40 44 Z" transform="translate(0 2)" fill="#f5e6c8" stroke="#c8a96a" stroke-width="4"/></g>
  <g transform="translate(150 820) rotate(-12) scale(0.8)">
    <rect x="-9" y="205" width="18" height="300" fill="#90a4ae"/><rect x="-20" y="480" width="40" height="190" rx="12" fill="#00838f"/>
    <ellipse rx="150" ry="205" fill="url(#str)" clip-path="url(#head)"/><ellipse rx="150" ry="205" fill="none" stroke="#263238" stroke-width="16"/></g>`);
}

/** Pickleball: Court mit Küchenlinie, gelochter Ball, Paddle. */
function pb() {
  const holes = [[0, 0], [-45, -35], [45, -35], [-45, 35], [45, 35], [0, -62], [0, 62], [-70, 0], [70, 0]]
    .map(([x, y]) => `<circle cx="${x}" cy="${y}" r="11" fill="#c0a000"/>`).join('');
  return svg('#e9f5ea', '#1f5e24', `<g transform="translate(0 1000) scale(1 0.5)" opacity="0.6"><polygon points="250,1300 1164,1300 1414,2000 0,2000" fill="#2e7d32"/>
  <polygon points="330,1340 1084,1340 1300,1960 114,1960" fill="#1e5aa8"/>
  <g stroke="#fff" stroke-width="10" fill="none"><polygon points="330,1340 1084,1340 1300,1960 114,1960"/>
    <line x1="290" y1="1560" x2="1124" y2="1560"/><line x1="222" y1="1700" x2="1192" y2="1700"/><line x1="707" y1="1340" x2="707" y2="1560"/><line x1="707" y1="1700" x2="707" y2="1960"/></g>
  <rect x="200" y="1530" width="1014" height="100" fill="#212121" opacity="0.4"/><rect x="200" y="1524" width="1014" height="12" fill="#fff"/></g>
  <g transform="translate(150 900) rotate(-14) scale(0.75)">
    <rect x="-34" y="160" width="68" height="250" rx="22" fill="#37474f"/><rect x="-34" y="380" width="68" height="40" rx="10" fill="#2e7d32"/>
    <rect x="-150" y="-210" width="300" height="390" rx="110" fill="#263238" stroke="#43a047" stroke-width="14"/>
    <path d="M-80 -120 L80 60" stroke="#43a047" stroke-width="10" opacity="0.6"/></g>
  <g transform="translate(1290 1000)"><circle r="85" fill="#fdd835" stroke="#c0a000" stroke-width="5"/>${holes}</g>`);
}

/** Squash: Vorderwand mit Aus-, Aufschlag- und Tinlinie, Boden, Schläger und Ball. */
function sq() {
  return svg('#f4eaf8', '#4a1270', `<rect x="0" y="0" width="${W}" height="1780" fill="#faf7fb" opacity="0.55"/>
  <g stroke="#c62828" stroke-width="14"><line x1="0" y1="110" x2="${W}" y2="110"/><line x1="0" y1="1560" x2="${W}" y2="1560"/><line x1="0" y1="1700" x2="${W}" y2="1700"/></g>
  <rect x="0" y="1707" width="${W}" height="73" fill="#e0d4e6"/>
  <g transform="translate(0 1190) scale(1 0.42)"><polygon points="0,1420 1414,1420 1414,2000 0,2000" fill="#d7b98e"/>
  <g stroke="#c62828" stroke-width="12" fill="none"><line x1="0" y1="1640" x2="1414" y2="1640"/><line x1="707" y1="1640" x2="707" y2="2000"/>
    <rect x="80" y="1640" width="330" height="260"/><rect x="1004" y="1640" width="330" height="260"/></g></g>
  <g transform="translate(1270 900) rotate(18) scale(0.7)">
    <rect x="-12" y="230" width="24" height="300" fill="#b0bec5"/><rect x="-22" y="500" width="44" height="200" rx="12" fill="#6a1b9a"/>
    <path d="M0 -230 C 170 -230 170 120 12 240 L -12 240 C -170 120 -170 -230 0 -230 Z" fill="none" stroke="#212121" stroke-width="16"/>
    <path d="M0 -215 C 150 -215 150 110 0 225 C -150 110 -150 -215 0 -215 Z" fill="none" stroke="#e0e0e0" stroke-width="2" stroke-dasharray="2 18"/></g>
  <circle cx="150" cy="1050" r="38" fill="#111"/><circle cx="138" cy="1038" r="7" fill="#fdd835"/><circle cx="158" cy="1038" r="7" fill="#fdd835"/>`);
}

/** Darts: Dartscheibe mit 20 Segmenten, Doppel-/Triple-Ring, Bull und drei Pfeilen. */
function dt() {
  const cx = 1414, cy = 1000, k = 0.75;   // Mitte am rechten Rand, verkleinert
  const order = [20, 1, 18, 4, 13, 6, 10, 15, 2, 17, 3, 19, 7, 16, 8, 11, 14, 9, 12, 5];
  const pt = (r, a) => [cx + r * Math.sin(a), cy - r * Math.cos(a)];
  const ring = (r1, r2, a1, a2, fill) => {
    const [x1, y1] = pt(r2, a1), [x2, y2] = pt(r2, a2), [x3, y3] = pt(r1, a2), [x4, y4] = pt(r1, a1);
    return `<path d="M${x1} ${y1} A${r2} ${r2} 0 0 1 ${x2} ${y2} L${x3} ${y3} A${r1} ${r1} 0 0 0 ${x4} ${y4} Z" fill="${fill}"/>`;
  };
  let seg = '';
  order.forEach((n, i) => {
    const a1 = (i - 0.5) * Math.PI / 10, a2 = (i + 0.5) * Math.PI / 10, even = i % 2 === 0;
    seg += ring(40, 400, a1, a2, even ? '#1b1b1b' : '#f3e5c0');
    seg += ring(235, 262, a1, a2, even ? '#c62828' : '#2e7d32');
    seg += ring(372, 400, a1, a2, even ? '#c62828' : '#2e7d32');
    const [tx, ty] = pt(450, i * Math.PI / 10);
    seg += `<text x="${tx}" y="${ty + 16}" font-family="Arial, sans-serif" font-weight="bold" font-size="46" fill="#fff" text-anchor="middle">${n}</text>`;
  });
  const dart = (x, y, rot, flight) => `<g transform="translate(${x} ${y}) rotate(${rot})">
    <line x1="0" y1="0" x2="0" y2="-40" stroke="#9e9e9e" stroke-width="6"/><rect x="-10" y="-150" width="20" height="112" rx="6" fill="#b0bec5"/>
    <rect x="-5" y="-260" width="10" height="112" fill="#424242"/><path d="M0 -250 L-55 -330 L-50 -390 L0 -330 L50 -390 L55 -330 Z" fill="${flight}"/></g>`;
  return svg('#fdeeee', '#8e1b1b', `<g transform="translate(${cx} ${cy}) scale(${k}) translate(${-cx} ${-cy})"><circle cx="${cx}" cy="${cy}" r="510" fill="#212121"/>
  <circle cx="${cx}" cy="${cy}" r="410" fill="#1b1b1b"/>${seg}
  <circle cx="${cx}" cy="${cy}" r="40" fill="#2e7d32"/><circle cx="${cx}" cy="${cy}" r="17" fill="#c62828"/>
  <circle cx="${cx}" cy="${cy}" r="400" fill="none" stroke="#bdbdbd" stroke-width="3"/>
  ${dart(cx - 230, cy - 120, -50, '#c62828')}${dart(cx - 120, cy + 60, -70, '#1565c0')}${dart(cx - 300, cy + 200, -35, '#fdd835')}</g>`);
}

/** Schach: schräg liegendes Brett (8 × 8) am unteren Rand, König als große Figur. */
function ch() {
  const s = 120;   // Feldgröße
  let fields = '';
  for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
    fields += `<rect x="${c * s}" y="${r * s}" width="${s}" height="${s}" fill="${(r + c) % 2 === 0 ? '#f3e2c7' : '#8d6e63'}"/>`;
  }
  const board = `<g transform="translate(420 1430) rotate(-18) skewX(12)">
    <rect x="-28" y="-28" width="${8 * s + 56}" height="${8 * s + 56}" rx="10" fill="#3e2723"/>${fields}</g>`;
  const piece = (x, y, size, glyph, fill) =>
    `<text x="${x}" y="${y}" font-family="'DejaVu Sans', 'Segoe UI Symbol', 'Apple Symbols', serif" font-size="${size}"
      fill="${fill}" stroke="#1b0f0b" stroke-width="6" paint-order="stroke" text-anchor="middle">${glyph}</text>`;
  return svg('#f7efe6', '#4e342e', `${board}
  ${piece(1190, 1640, 420, '♚', '#212121')}`);
}

module.exports = { TT: tt, BD: bd, PB: pb, SQ: sq, DT: dt, CH: ch, W, H };
