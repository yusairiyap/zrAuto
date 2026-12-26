// Draws the album covers of the made-up songs in the pictures, and the video: node covers.js <folder>. All of it is ours, no artist's work.
const { chromium } = require('playwright');
const path = require('path');

let seed = 1;
const rnd = (a, b) => { seed = (seed * 16807) % 2147483647; return a + (b - a) * seed / 2147483647; };
const many = (n, f) => Array.from({ length: n }, (_, i) => f(i)).join('');
const grad = (id, ...c) => `<linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1">${c.map((x, i) =>
  `<stop offset="${i / (c.length - 1)}" stop-color="${x}"/>`).join('')}</linearGradient>`;
const ridge = (y, amp, fill) => {
  let d = `M0 800V${y}`;
  for (let x = 0; x <= 800; x += 50) d += `L${x} ${y + rnd(-amp, amp)}`;
  return `<path d="${d}V800Z" fill="${fill}"/>`;
};
const sky = (...c) => `<defs>${grad('s', ...c)}</defs><rect width="800" height="800" fill="url(#s)"/>`;
const stars = n => many(n, () => `<circle cx="${rnd(0, 800)}" cy="${rnd(0, 420)}" r="${rnd(.8, 3)}" fill="#fff" opacity="${rnd(.3, .95)}"/>`);

// What plays on the tablet, 1280 x 800: northern lights over a lake, a lit cabin on its shore.
const video = () => {
  const curtain = (y, h, amp, hue, w, o) => many(w, i => {
    const x = i * 1400 / w - 60, t = i / w;
    return `<rect x="${x}" y="${y + amp * Math.sin(t * 7 + hue) - h * (.75 + .25 * Math.sin(t * 23))}" width="${1400 / w + 3}" height="${h * (1.15 + .3 * Math.sin(t * 17))}" fill="url(#a${hue > 165 ? 1 : 0})" opacity="${o * (.55 + .45 * Math.sin(t * 11 + 1))}"/>`;
  });
  const up = c => `<stop offset="0" stop-color="${c}" stop-opacity="0"/><stop offset=".72" stop-color="${c}" stop-opacity=".85"/><stop offset="1" stop-color="${c}" stop-opacity="0"/>`;
  const range = (y, amp, step, fill) => {
    let d = `M-20 560V${y}`;
    for (let x = -20; x <= 1320; x += step) d += `L${x} ${y - rnd(0, amp) * (Math.floor(x / step) % 2 ? 1 : .35)}`;
    return `<path d="${d}V560Z" fill="${fill}"/>`;
  };
  const land = `<rect width="1280" height="560" fill="url(#sky)"/>` + many(230, () => `<circle cx="${rnd(0, 1280)}" cy="${rnd(0, 430)}" r="${rnd(.5, 1.9)}" fill="#fff" opacity="${rnd(.25, .9)}"/>`) +
    `<g style="filter:blur(13px)">` + curtain(420, 360, 46, 170, 70, 1) + curtain(350, 300, 60, 150, 60, 1) + curtain(300, 260, 50, 153, 60, .8) + '</g>' +
    range(470, 190, 88, '#12416b') + range(505, 110, 62, '#0c2f50') + range(545, 44, 40, '#071d30') +
    many(46, i => { const x = i < 26 ? i * 15 - 10 : 905 + (i - 26) * 20, h = rnd(38, 112) * (i < 26 ? 1.15 - i * .02 : .55 + (i - 26) * .035); return `<path d="M${x} ${560 - h}l${h * .2} ${h}h${-h * .4}z" fill="#020b14"/>`; });
  return `<defs><linearGradient id="sky" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#04123a"/><stop offset=".6" stop-color="#0c4680"/><stop offset="1" stop-color="#1688a0"/></linearGradient>` +
    `<linearGradient id="a0" x1="0" y1="0" x2="0" y2="1">${up('#2ff0c0')}</linearGradient><linearGradient id="a1" x1="0" y1="0" x2="0" y2="1">${up('#3a9bff')}</linearGradient>` +
    `<linearGradient id="deep" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#04182c" stop-opacity=".1"/><stop offset="1" stop-color="#020a16" stop-opacity=".8"/></linearGradient><clipPath id="lake"><rect y="559" width="1280" height="241"/></clipPath>` +
    `<radialGradient id="warm"><stop offset="0" stop-color="#ffb760" stop-opacity=".8"/><stop offset="1" stop-color="#ffb760" stop-opacity="0"/></radialGradient></defs>` +
    land + `<g clip-path="url(#lake)"><g transform="translate(-26 1106) scale(1.04 -1)" style="filter:blur(4px)">${land}</g></g><rect y="558" width="1280" height="242" fill="url(#deep)"/>` +
    many(34, () => { const y = rnd(566, 790); return `<rect x="${rnd(-40, 1240)}" y="${y}" width="${rnd(30, 150) * (y - 480) / 180}" height="${1 + (y - 560) / 130}" rx="1" fill="#8ffff0" opacity="${rnd(.04, .2)}"/>`; }) +
    `<circle cx="846" cy="536" r="92" fill="url(#warm)"/><path d="M800 560v-32l34-26 34 26v32z" fill="#1c1113"/><path d="M793 531l41-33 41 33" fill="none" stroke="#dff4ff" stroke-width="5" stroke-linejoin="round"/>` +
    `<rect x="812" y="533" width="15" height="14" fill="#ffd488"/><rect x="841" y="533" width="15" height="27" fill="#ffc36a"/><rect x="808" y="566" width="52" height="58" fill="#ffb760" opacity=".28" style="filter:blur(6px)"/>`;
};

const covers = {
  // A road into a low sun.
  'midnight-exit': () => sky('#1b0b3b', '#7a1f6b', '#ff5e62', '#ffb36b') + stars(60) +
    `<defs>${grad('sun', '#fff1a8', '#ff7a59', '#ff3d77')}</defs><circle cx="400" cy="430" r="190" fill="url(#sun)"/>` +
    many(6, i => `<rect x="190" y="${440 + i * 26}" width="420" height="${4 + i * 2.4}" fill="#8b2569"/>`) +
    ridge(540, 26, '#3a1150') + `<rect y="575" width="800" height="225" fill="#150824"/><path d="M385 575h30L700 800H100Z" fill="#29123f"/>` +
    many(5, i => `<path d="M${398 - i} ${585 + i * i * 9 + i * 8}h${4 + i * 2}l${2 + i} ${9 + i * 8}h${-(8 + i * 4)}z" fill="#ffd36b"/>`),
  // Paper lanterns over water.
  'paper-lanterns': () => sky('#0c1a3a', '#17406b', '#1f6f86') + stars(50) + many(13, i => {
    const x = rnd(60, 740), y = rnd(60, 540), r = rnd(26, 72);
    return `<circle cx="${x}" cy="${y}" r="${r * 2.1}" fill="#ffb547" opacity=".13"/><ellipse cx="${x}" cy="${y}" rx="${r}" ry="${r * 1.2}" fill="#ff9b45"/>` +
      `<ellipse cx="${x}" cy="${y + r * .25}" rx="${r * .62}" ry="${r * .8}" fill="#ffe08a"/>`;
  }) + `<rect y="620" width="800" height="180" fill="#0a1d3c"/>` + many(26, () => `<rect x="${rnd(0, 720)}" y="${rnd(630, 790)}" width="${rnd(30, 130)}" height="5" rx="2.5" fill="#ffb547" opacity="${rnd(.15, .6)}"/>`),
  // Layers of hills in the morning.
  'slow-morning': () => sky('#ffe7c2', '#ffc6a0', '#f59b8b') + `<circle cx="560" cy="250" r="86" fill="#fff6df"/>` +
    ridge(400, 40, '#e0808a') + ridge(490, 38, '#b75d80') + ridge(580, 34, '#7c4370') + ridge(680, 26, '#432a55'),
  // Rings of a record seen as a planet.
  'saturn-radio': () => sky('#07080f', '#1b1440') + stars(130) + `<g transform="rotate(-20 400 400)">` +
    many(9, i => `<ellipse cx="400" cy="400" rx="${250 + i * 15}" ry="${62 + i * 4}" fill="none" stroke="${i % 2 ? '#ffcf70' : '#ff7ab8'}" stroke-width="6" opacity="${.95 - i * .08}"/>`) +
    `<defs>${grad('p', '#8ef0ff', '#5b6cff', '#7a2bd6')}</defs><circle cx="400" cy="400" r="175" fill="url(#p)"/>` +
    many(5, i => `<path d="M${400 - 250 - i * 15} 400a${250 + i * 15} ${62 + i * 4} 0 0 0 ${500 + i * 30} 0" fill="none" stroke="${i % 2 ? '#ffcf70' : '#ff7ab8'}" stroke-width="6"/>`) + '</g>',
  // Waves.
  'salt-and-static': () => sky('#e9f7f4', '#a5e0dc') + many(11, i => {
    let d = `M-60 ${230 + i * 54}`;
    for (let x = 0; x < 6; x++) d += `q80 ${-70 + i * 3} 160 0`;
    return `<path d="${d}V820H-60Z" transform="translate(${-(i % 3) * 52} 0)" fill="hsl(${184 + i * 3} ${50 + i * 3}% ${68 - i * 5}%)"/>`;
  }) + `<circle cx="600" cy="150" r="62" fill="#ff8562"/>`,
  // A city in the rain.
  'neon-umbrella': () => sky('#0b0f24', '#241a4d', '#5c1f6e') + many(15, i => {
    const h = rnd(230, 560), x = i * 56 - 10;
    return `<rect x="${x}" y="${800 - h}" width="50" height="${h}" fill="#0d0b20"/>` + many(Math.floor(h / 34), j =>
      rnd(0, 1) > .42 ? `<rect x="${x + 8 + (rnd(0, 1) > .5 ? 20 : 0)}" y="${812 - h + j * 32}" width="13" height="15" fill="${['#ff4fa3', '#45e0ff', '#ffd45e'][Math.floor(rnd(0, 2.99))]}"/>` : '');
  }) + many(90, () => { const x = rnd(0, 820), y = rnd(-20, 780); return `<path d="M${x} ${y}l-9 44" stroke="#bfe6ff" stroke-width="2.4" opacity=".38"/>`; }) +
    `<path d="M240 560a160 150 0 0 1 320 0q-27-26-53 0q-27-26-54 0q-27-26-53 0q-27-26-54 0q-27-26-53 0q-27-26-53 0" fill="#ff3d8b"/><path d="M400 552v150q0 28-28 28t-28-24" fill="none" stroke="#fff" stroke-width="9" stroke-linecap="round"/>`,
  // Leaves.
  'greenhouse': () => sky('#083b2f', '#0f5c40') + many(34, i => {
    const s = rnd(.8, 2.1);
    return `<g transform="translate(${rnd(0, 800)} ${rnd(0, 800)}) rotate(${rnd(0, 360)}) scale(${s})"><path d="M0 0q46-60 0-150q-46 90 0 150" fill="hsl(${rnd(95, 165)} ${rnd(45, 70)}% ${rnd(26, 58)}%)"/><path d="M0 0v-140" stroke="#ffffff55" stroke-width="2"/></g>`;
  }) + `<circle cx="400" cy="400" r="120" fill="#ffd95a"/>`,
  // Blocks.
  'left-lane-disco': () => `<rect width="800" height="800" fill="#ff4d3d"/>` + many(64, i => {
    const x = (i % 8) * 100, y = Math.floor(i / 8) * 100, c = ['#ffd23f', '#3bceac', '#0ead69', '#540d6e', '#ee4266', '#1f2a6b'][Math.floor(rnd(0, 5.99))];
    const k = Math.floor(rnd(0, 3.99));
    return `<rect x="${x}" y="${y}" width="100" height="100" fill="${c}"/>` + (k < 1 ? `<circle cx="${x + 50}" cy="${y + 50}" r="42" fill="#fff3d6"/>` :
      k < 2 ? `<path d="M${x} ${y}h100L${x} ${y + 100}z" fill="#fff3d6"/>` : k < 3 ? `<path d="M${x} ${y}a100 100 0 0 1 100 100H${x}z" fill="#1a1440"/>` : '');
  }),
  // Northern lights.
  'far-north-fm': () => sky('#020617', '#07233b', '#0b3b4a') + stars(120) + `<g style="filter:blur(16px)">` + many(26, i =>
    `<rect x="${i * 32 - 10}" y="${190 + 90 * Math.sin(i / 3.4)}" width="34" height="${250 + 70 * Math.sin(i / 2)}" fill="hsl(${150 + i * 5} 90% 60%)" opacity=".55"/>`) + '</g>' +
    ridge(620, 46, '#06182a') + ridge(700, 20, '#020a14'),
  // Balloons of colour.
  'sugar-cloud': () => sky('#ffd1e8', '#c9c4ff', '#a7e3ff') + many(16, i =>
    `<circle cx="${rnd(60, 740)}" cy="${rnd(300, 800)}" r="${rnd(70, 150)}" fill="${i % 3 ? '#ffffff' : '#ffe3f1'}" opacity=".85"/>`) + `<circle cx="250" cy="200" r="84" fill="#ff7eb6"/><circle cx="222" cy="172" r="24" fill="#ffc3de"/>`,
};

(async () => {
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 800, height: 800 } });
  for (const [name, draw] of Object.entries(covers)) {
    seed = 7;
    await p.setContent(`<style>body{margin:0}</style><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 800" width="800" height="800">${draw()}</svg>`);
    await p.screenshot({ path: path.join(process.argv[2], name + '.jpg'), type: 'jpeg', quality: 92 });
  }
  const c = await b.newPage({ viewport: { width: 1280, height: 800 }, deviceScaleFactor: 2 });
  await c.setContent(`<style>body{margin:0}</style><svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1280 800" width="1280" height="800">${video()}</svg>`);
  await c.screenshot({ path: path.join(process.argv[2], 'video.jpg'), type: 'jpeg', quality: 93 });
  await b.close();
})();
