// Draws the album covers of the made-up songs in the pictures: node covers.js <folder>. All of it is ours, no artist's work.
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
  await b.close();
})();
