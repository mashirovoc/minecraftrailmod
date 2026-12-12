'use strict';
// All text from the game is inserted with textContent (never as HTML).
const NONE = '00000000-0000-0000-0000-000000000000';
const ERRORS = {
  bad_code: 'ユーザー名かコードが違います(ゲーム内で /rail web を実行して新しいコードを発行してください)',
  slow_down: 'アクセスが多すぎます。少し待ってください', login: 'ログインしてください',
  forbidden: '権限がありません', invalid: '入力が正しくありません', conflict: '他の人が先に変更しました。読み直しました',
  time: '時刻の形式が正しくありません', no_service: '路線がありません', no_formation: '編成がありません',
  name: '名前が空か、同じ名前があります', cars: '両数が正しくありません', full: '車庫がいっぱいです', no_depot: '車庫がありません',
  no_model: 'その車両のパックがありません', train_out: '運行中です', stations: '別々の2駅を選んでください',
  platform_short: 'ホームが編成より短いです', no_route: '経路がありません', occupied: '車庫に別の列車がいます',
  depot_in_use: '編成がある車庫は削除できません',
  couple: 'その便とは併結できません(別の編成で、始点側か終点側の駅が共通の便を選んでください)',
  no_return: 'この変更をすると、車庫に戻れない運用ができるため保存できません', pass_end: 'ルートの始点と終点は通過にできません', depot_short: '車庫の長さより長い編成です', not_found: '見つかりません'
};
const state = { me: { role: 'VISITOR', name: null }, map: null, ed: null, tab: 'map', station: null, service: 0,
  draft: null, formation: null, depot: null, build: [], buildPick: '', buildSel: -1, timer: null,
  pick: null, grid: null, sig: { sel: null, dirty: false, draft: null, key: '' } };

function h(tag, props, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (k === 'class') node.className = v;
    else if (k === 'style') node.style.cssText = v;
    else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
    else if (v !== null && v !== undefined && v !== false) node[k] = v;
  }
  for (const c of children.flat()) if (c !== null && c !== undefined && c !== false) node.append(c);
  return node;
}
const $ = id => document.getElementById(id);
const pad = n => String(n).padStart(2, '0');
const hhmm = s => pad(Math.floor(s / 3600)) + ':' + pad(Math.floor(s / 60) % 60);
const hhmmss = s => hhmm(s) + ':' + pad(Math.floor(s) % 60);
const minsec = s => Math.floor(s / 60) + ':' + pad(Math.floor(s) % 60);
function parseTime(text) {
  const m = /^(\d{1,2}):(\d{2})(?::(\d{2}))?$/.exec((text || '').trim());
  if (!m || +m[1] > 47 || +m[2] > 59 || +(m[3] || 0) > 59) return null;
  return +m[1] * 3600 + +m[2] * 60 + +(m[3] || 0);
}
function toast(text, bad) {
  const t = $('toast');
  t.textContent = text;
  t.className = 'show' + (bad ? ' bad' : '');
  clearTimeout(t.timer);
  t.timer = setTimeout(() => t.className = '', 3500);
}
async function api(path, body) {
  const res = await fetch('api/' + path, body === undefined ? {} :
    { method: 'POST', headers: { 'X-Rail': '1', 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || res.status);
  return data;
}
async function edit(body, done) {
  try {
    await api('edit', body);
    toast(done || '保存しました');
  } catch (e) {
    toast(ERRORS[e.message] || e.message, true);
  }
  await reload();
}

// ---- map canvas shared by the passenger map and the route editor ----
class MapView {
  constructor(canvas, draw, click) {
    this.canvas = canvas; this.draw = draw; this.scale = 0; this.cx = 0; this.cz = 0;
    let down = null;
    canvas.addEventListener('pointerdown', e => { down = { x: e.offsetX, y: e.offsetY, moved: false }; canvas.setPointerCapture(e.pointerId); });
    canvas.addEventListener('pointermove', e => {
      this.mouse = [e.offsetX, e.offsetY];
      if (down) {
        const dx = e.offsetX - down.x, dy = e.offsetY - down.y;
        if (down.moved || Math.hypot(dx, dy) > 4) {
          down.moved = true; this.cx -= dx / this.scale; this.cz -= dy / this.scale; down.x = e.offsetX; down.y = e.offsetY;
        }
      }
      this.render();
    });
    canvas.addEventListener('pointerup', e => { if (down && !down.moved && click) click(e.offsetX, e.offsetY); down = null; });
    canvas.addEventListener('wheel', e => {
      e.preventDefault();
      const [wx, wz] = this.world(e.offsetX, e.offsetY);
      this.scale = Math.min(20, Math.max(0.02, this.scale * Math.pow(1.0015, -e.deltaY)));
      this.cx = wx - (e.offsetX - canvas.clientWidth / 2) / this.scale;
      this.cz = wz - (e.offsetY - canvas.clientHeight / 2) / this.scale;
      this.render();
    }, { passive: false });
    new ResizeObserver(() => this.render()).observe(canvas);
  }
  fit(track) {
    const pts = (track || []).flatMap(t => t.points);
    if (!pts.length || !this.canvas.clientWidth) return;
    const xs = pts.map(p => p[0]), zs = pts.map(p => p[1]);
    const x0 = Math.min(...xs), x1 = Math.max(...xs), z0 = Math.min(...zs), z1 = Math.max(...zs);
    this.cx = (x0 + x1) / 2; this.cz = (z0 + z1) / 2;
    this.scale = Math.min((this.canvas.clientWidth - 80) / Math.max(50, x1 - x0), (this.canvas.clientHeight - 80) / Math.max(50, z1 - z0));
  }
  screen(x, z) { return [this.canvas.clientWidth / 2 + (x - this.cx) * this.scale, this.canvas.clientHeight / 2 + (z - this.cz) * this.scale]; }
  world(x, y) { return [this.cx + (x - this.canvas.clientWidth / 2) / this.scale, this.cz + (y - this.canvas.clientHeight / 2) / this.scale]; }
  render() {
    const c = this.canvas, r = window.devicePixelRatio || 1;
    if (c.width !== c.clientWidth * r || c.height !== c.clientHeight * r) { c.width = c.clientWidth * r; c.height = c.clientHeight * r; }
    const g = c.getContext('2d');
    g.setTransform(r, 0, 0, r, 0, 0);
    g.clearRect(0, 0, c.clientWidth, c.clientHeight);
    this.draw(g, this);
  }
  line(g, points, color, width) {
    if (!points || points.length < 2) return;
    g.strokeStyle = color; g.lineWidth = width; g.lineCap = 'round'; g.lineJoin = 'round';
    g.beginPath();
    points.forEach((p, i) => { const s = this.screen(p[0], p[1]); i ? g.lineTo(s[0], s[1]) : g.moveTo(s[0], s[1]); });
    g.stroke();
  }
  dot(g, x, z, radius, fill, stroke) {
    const [sx, sy] = this.screen(x, z);
    g.beginPath(); g.arc(sx, sy, radius, 0, Math.PI * 2);
    g.fillStyle = fill; g.fill();
    if (stroke) { g.lineWidth = 3; g.strokeStyle = stroke; g.stroke(); }
  }
  label(g, x, z, text, color, dy) {
    const [sx, sy] = this.screen(x, z);
    g.font = '600 13px system-ui, sans-serif'; g.textAlign = 'center';
    g.lineWidth = 4; g.strokeStyle = '#0f141b'; g.strokeText(text, sx, sy + dy); g.fillStyle = color; g.fillText(text, sx, sy + dy);
  }
}

// ---- passenger map ----
let passengerView, boardBox, trainBox, trainFilter = '', trainPrev = {}, trainTime = 0;
function mapPage(root) {
  const canvas = h('canvas');
  boardBox = h('aside', { class: 'right' });
  trainBox = h('aside', { class: 'left' });
  root.append(trainBox, h('div', { class: 'stage' }, canvas, h('div', { class: 'hint' }, 'ドラッグで移動・ホイールで拡大・駅をクリックで発車案内・列車は一覧から')), boardBox);
  passengerView = new MapView(canvas, (g, v) => {
    const m = state.map;
    if (!m) return;
    m.track.forEach(t => v.line(g, t.points, '#364250', 3));
    m.lines.forEach(l => v.line(g, l.path, l.color, 6));
    m.stations.forEach(s => {
      v.dot(g, s.x, s.z, s.name === state.station ? 10 : 7, '#fff', s.name === state.station ? '#3d8bfd' : '#18202b');
      v.label(g, s.x, s.z, s.name, '#fff', -14);
    });
    const f = Math.min(1, (performance.now() - trainTime) / 2000);
    m.trains.forEach(t => {
      const p = trainPrev[t.name] || t;
      const x = p.x + (t.x - p.x) * f, z = p.z + (t.z - p.z) * f;
      if (t.name === state.pick) v.dot(g, x, z, 15, 'rgba(61,139,253,.25)', '#3d8bfd');
      v.dot(g, x, z, 8, t.delay >= 30 ? '#ff6b6b' : '#ffd866', '#0f141b');
      v.label(g, x, z, t.name, '#ffd866', 22);
    });
  }, (x, y) => {
    const hit = state.map.stations.find(s => { const p = passengerView.screen(s.x, s.z); return Math.hypot(p[0] - x, p[1] - y) < 16; });
    state.station = hit ? hit.name : null;
    board(); passengerView.render();
  });
  requestAnimationFrame(() => { passengerView.fit(state.map && state.map.track); passengerView.render(); board(); trainList(); });
}
/** The trains, listed beside the map; a click centres the map on one. */
function trainList() {
  if (!trainBox || !state.map) return;
  const search = h('input', { class: 'search', placeholder: '列車を探す', value: trainFilter,
    oninput: e => { trainFilter = e.target.value; trainList(); } });
  trainBox.replaceChildren(h('h2', {}, '列車一覧 (' + state.map.trains.length + ')'), search);
  const shown = state.map.trains.filter(t => t.name.includes(trainFilter));
  if (!shown.length) trainBox.append(h('div', { class: 'dim' }, state.map.trains.length ? '見つかりません' : 'いまは走っていません'));
  shown.forEach(t => trainBox.append(h('div', { class: 'item' + (t.name === state.pick ? ' sel' : ''),
    onclick: () => { state.pick = t.name; if (passengerView) { passengerView.cx = t.x; passengerView.cz = t.z; passengerView.scale = Math.max(passengerView.scale, 0.6); passengerView.render(); } trainList(); } },
    h('span', { class: 'lamp', style: 'color:' + (t.delay >= 30 ? '#ff6b6b' : t.stopped ? '#ffd866' : '#3ddc84') }),
    h('div', { class: 'grow' }, h('div', {}, t.name), h('div', { class: 'dim' }, t.next ? (t.stopped ? t.next + ' 停車中' : '次は ' + t.next) : '回送')),
    h('div', { class: t.delay >= 30 ? 'bad' : 'dim' }, t.stopped ? '' : t.speed + ' km/h'))));
}
function board() {
  if (!boardBox || !state.map) return;
  const m = state.map, s = m.stations.find(x => x.name === state.station);
  boardBox.replaceChildren();
  if (s) {
    boardBox.append(h('h2', {}, s.name), h('h3', {}, 'つぎの発車'));
    if (!s.departures.length) boardBox.append(h('div', { class: 'dim' }, '今日の発車はありません'));
    boardBox.append(h('table', { class: 'board' }, s.departures.map(d => h('tr', {},
      h('td', { class: 'time' }, hhmm(d.time)),
      h('td', {}, h('span', { class: 'type', style: 'background:' + d.color }, d.type || d.line)),
      h('td', {}, d.destination + ' 行'),
      h('td', { class: 'dim' }, d.platform + '番線')))));
  } else {
    boardBox.append(h('h2', {}, '路線'));
    if (!m.lines.length) boardBox.append(h('div', { class: 'dim' }, 'まだ路線がありません'));
    lineGroups(m).forEach(g => ({ ...g, ...g.routes.reduce((a, b) => b.stations.length > a.stations.length ? b : a) })).forEach(l => boardBox.append(h('div', { class: 'item' }, h('span', { class: 'chip', style: 'background:' + l.color }),
      h('div', { class: 'grow' }, h('div', {}, l.groupName), h('div', { class: 'dim' }, l.stations[0] + ' ⇔ ' + l.stations[l.stations.length - 1])),
      h('span', { class: 'badge' }, [...new Set(l.routes.map(r => r.type))].join('・')))));
    boardBox.append(h('h3', {}, '走行中の列車'));
    if (!m.trains.length) boardBox.append(h('div', { class: 'dim' }, 'いまは走っていません'));
    m.trains.forEach(t => boardBox.append(h('div', { class: 'item' }, h('div', { class: 'grow' },
      h('div', {}, t.name + (t.next ? (t.stopped ? ' ' + t.next + ' 停車中' : ' 次は ' + t.next) : ' 回送')),
      h('div', { class: t.delay >= 30 ? 'bad' : 'dim' }, t.speed + ' km/h ・ ' + (t.delay >= 30 ? '遅れ ' + Math.round(t.delay / 60) + '分' : '定刻'))))));
  }
}
async function loadMap() {
  const next = await api('map');
  trainPrev = {};
  if (state.map) state.map.trains.forEach(t => trainPrev[t.name] = t);
  trainTime = performance.now();
  const first = !state.map;
  state.map = next;
  if (state.tab === 'map' && passengerView) {
    if (first || !passengerView.scale) passengerView.fit(next.track);
    board();
    trainList();
  }
}

// ---- line diagram: lines and their stations, as on a train's wall ----
/** The routes of the passenger data, gathered into their lines. */
function lineGroups(m) {
  const groups = new Map();
  m.lines.forEach(r => {
    if (!groups.has(r.group)) groups.set(r.group, { name: r.groupName, color: r.groupColor, symbol: r.symbol, routes: [] });
    groups.get(r.group).routes.push(r);
  });
  return [...groups.values()].map(g => ({ ...g, color: g.color, groupName: g.name }));
}
/** Lines to draw: routes over the same stations are one stroke. */
function tubeLines(m) {
  const groups = lineGroups(m).map(g => {
    const longest = g.routes.reduce((x, y) => y.stations.length > x.stations.length ? y : x);
    return { name: g.name, color: g.color, symbol: g.symbol, lined: g.routes.some(r => r.lined), paths: g.routes.map(r => r.stations),
      stations: new Set(g.routes.flatMap(r => r.stations)), longest: longest.stations };
  }).sort((x, y) => (y.lined - x.lined) || y.stations.size - x.stations.size);
  const lines = [];
  groups.forEach(g => {
    // a route that only runs over another's stations is drawn as part of it, unless it was made a line of its own
    const host = !g.lined && lines.find(l => [...g.stations].every(s => l.stations.has(s)));
    if (!host) lines.push(g);
  });
  return lines.map(l => {
    // the pairs of neighbouring stations: from the fullest pattern first, so a skipping one adds no second stroke
    const edges = [], joined = new Map(), root = s => { while (joined.has(s) && joined.get(s) !== s) s = joined.get(s); return s; };
    [...l.paths].sort((x, y) => y.length - x.length).forEach(path => path.forEach((s, i) => {
      if (!i) return;
      const p = path[i - 1], rp = root(p), rs = root(s);
      if (rp === rs) return;
      joined.set(rp, rs); joined.set(rs, rs);
      edges.push([p, s]);
    }));
    return { ...l, edges };
  });
}
/** A line between two points of the screen that only runs straight or at 45 degrees. */
function octilinear(a, b) {
  const dx = b[0] - a[0], dy = b[1] - a[1], d = Math.min(Math.abs(dx), Math.abs(dy));
  return [a, [a[0] + Math.sign(dx) * d, a[1] + Math.sign(dy) * d], b];
}
let tubeView;
function diagramPage(root) {
  const m = state.map;
  const lines = m ? tubeLines(m) : [];
  if (!lines.length) { root.append(h('section', { class: 'page' }, h('div', { class: 'dim' }, 'まだ路線がありません'))); return; }
  const canvas = h('canvas');
  const legend = h('aside', {}, h('h2', {}, '路線'), lines.map(l => h('div', { class: 'item' }, h('span', { class: 'chip', style: 'background:' + l.color }),
    h('span', { class: 'grow' }, (l.symbol ? l.symbol + ' ' : '') + l.name))));
  root.append(legend, h('div', { class: 'stage tube' }, canvas, h('div', { class: 'hint' }, 'ドラッグで移動・ホイールで拡大。駅はワールドの位置に置いています')));
  const at = Object.fromEntries(m.stations.map(s => [s.name, s]));
  tubeView = new MapView(canvas, (g, v) => {
    const WIDTH = 9, shared = {};
    const key = (p, q) => [p, q].sort().join('|');
    lines.forEach((l, n) => l.edges.forEach(([p, q]) => (shared[key(p, q)] = shared[key(p, q)] || []).push(n)));
    g.lineCap = 'round'; g.lineJoin = 'round';
    lines.forEach((l, n) => l.edges.forEach(([p, q]) => {
      if (!at[p] || !at[q]) return;
      // lines over the same stretch run side by side, in the same order whichever way it is walked
      const [from, to] = [p, q].sort().map(s => v.screen(at[s].x, at[s].z));
      const all = shared[key(p, q)], off = (all.indexOf(n) - (all.length - 1) / 2) * WIDTH;
      const len = Math.hypot(to[0] - from[0], to[1] - from[1]) || 1, ox = -(to[1] - from[1]) / len * off, oy = (to[0] - from[0]) / len * off;
      const bend = octilinear(from, to);
      g.strokeStyle = l.color; g.lineWidth = WIDTH;
      g.beginPath();
      bend.forEach((pt, i) => i ? g.lineTo(pt[0] + ox, pt[1] + oy) : g.moveTo(pt[0] + ox, pt[1] + oy));
      g.stroke();
    }));
    m.stations.forEach(s => {
      const through = lines.filter(l => l.stations.has(s.name)).length;
      if (!through) return;
      v.dot(g, s.x, s.z, through > 1 ? 10 : 7, '#fff', '#0f141b');
      const [x, y] = v.screen(s.x, s.z);
      // names slant upwards, so that neighbours do not run into each other
      g.save(); g.translate(x + 6, y - 14); g.rotate(-Math.PI / 4);
      g.font = (through > 1 ? '700 ' : '500 ') + '13px system-ui, sans-serif'; g.textAlign = 'left';
      g.lineWidth = 4; g.strokeStyle = '#0f141b'; g.strokeText(s.name, 0, 0); g.fillStyle = '#e8edf3'; g.fillText(s.name, 0, 0);
      g.restore();
    });
  });
  requestAnimationFrame(() => { tubeView.fit([{ points: m.stations.map(s => [s.x, s.z]) }]); tubeView.render(); });
}

// ---- route editor ----
let routeView, routeSide;
const marker = id => state.ed.markers.find(m => m.id === id) || (state.draft && state.draft.vias.find(v => v.id === id));
const platforms = () => state.ed.markers.filter(m => m.kind === 'station' || m.kind === 'stabling')
  .sort((a, b) => a.station.localeCompare(b.station, 'ja') || a.platform.localeCompare(b.platform));
const platformName = m => !m ? '?' : m.kind === 'route' || m.segment ? '◇ 経由点' : m.station + ' ' + m.platform + (m.kind === 'stabling' ? '(留置)' : '');
function selectService(index) {
  state.service = index;
  const s = state.ed.services[index];
  state.draft = s ? { ...JSON.parse(JSON.stringify(s)), vias: [], dirty: false } : null;
  if (state.draft && !state.draft.state) state.draft.state = [-1, -1, -1];
}
function newService() {
  state.draft = { id: crypto.randomUUID(), version: 0, name: '路線 ' + (state.ed.services.length + 1), type: '普通',
    color: '#3d8bfd', stops: [], departures: [], vias: [], state: [-1, -1, -1], dirty: true };
  state.service = state.ed.services.length;
  renderRoutes();
}
function routesPage(root) {
  routeSide = h('aside', {});
  const canvas = h('canvas');
  root.append(routeSide, h('div', { class: 'stage' }, canvas, h('div', { class: 'hint' }, '駅をクリックで追加・線路をクリックで経由点・ドラッグで移動・ホイールで拡大')));
  routeView = new MapView(canvas, (g, v) => {
    const d = state.draft;
    state.ed.track.forEach(t => v.line(g, t.points, '#4a5766', 3));
    if (d && d.path && !d.dirty) v.line(g, d.path, d.color, 6);
    else if (d) v.line(g, d.stops.map(s => marker(s.platform)).filter(Boolean).map(m => [m.x, m.z]), d.color, 3);
    const used = new Set(d ? d.stops.map(s => s.platform) : []);
    platforms().forEach(p => {
      v.dot(g, p.x, p.z, used.has(p.id) ? 9 : 7, used.has(p.id) ? '#ffb000' : p.kind === 'stabling' ? '#6b7785' : '#cfd8e3', '#0f141b');
      v.label(g, p.x, p.z, platformName(p), '#e8edf3', -14);
    });
    state.ed.markers.filter(m => m.kind === 'depot').forEach(m => { v.dot(g, m.x, m.z, 7, '#b455d6'); v.label(g, m.x, m.z, m.name, '#d9a6ec', 20); });
    if (d) d.stops.map(s => marker(s.platform)).filter(m => m && (m.kind === 'route' || m.segment)).forEach(m => v.dot(g, m.x, m.z, 6, '#34c27a', '#0f141b'));
  }, (x, y) => {
    const d = state.draft;
    if (!d) return;
    const hit = platforms().find(p => { const s = routeView.screen(p.x, p.z); return Math.hypot(s[0] - x, s[1] - y) < 12; });
    if (hit) {
      if (!d.stops.length || d.stops[d.stops.length - 1].platform !== hit.id) d.stops.push({ platform: hit.id, pass: false, dwell: -1, run: -1 });
    } else {
      const via = trackAt(x, y);
      if (!via || d.stops.length < 2) return;
      // put the route point into the leg that passes closest to it
      let best = d.stops.length - 2, near = Infinity;
      for (let i = 0; i + 1 < d.stops.length; i++) {
        const a = marker(d.stops[i].platform), b = marker(d.stops[i + 1].platform);
        if (!a || !b) continue;
        const detour = Math.hypot(a.x - via.x, a.z - via.z) + Math.hypot(b.x - via.x, b.z - via.z) - Math.hypot(a.x - b.x, a.z - b.z);
        if (detour < near) { near = detour; best = i; }
      }
      d.vias.push(via);
      d.stops.splice(best + 1, 0, { platform: via.id, pass: true, dwell: -1, run: -1 });
    }
    d.dirty = true;
    renderRoutes();
  });
  if (!state.draft) selectService(Math.min(state.service, state.ed.services.length - 1));
  requestAnimationFrame(() => { routeView.fit(state.ed.track); renderRoutes(); });
}
function trackAt(x, y) {
  let best = null;
  for (const t of state.ed.track) {
    for (let i = 0; i + 1 < t.points.length; i++) {
      const a = routeView.screen(...t.points[i]), b = routeView.screen(...t.points[i + 1]);
      const len = (b[0] - a[0]) ** 2 + (b[1] - a[1]) ** 2;
      const f = len ? Math.max(0, Math.min(1, ((x - a[0]) * (b[0] - a[0]) + (y - a[1]) * (b[1] - a[1])) / len)) : 0;
      const d = Math.hypot(a[0] + (b[0] - a[0]) * f - x, a[1] + (b[1] - a[1]) * f - y);
      if (d < 8 && (!best || d < best.d)) {
        const p = t.points[i], q = t.points[i + 1];
        best = { d, id: crypto.randomUUID(), segment: t.id, s: t.length * (i + f) / (t.points.length - 1),
          x: p[0] + (q[0] - p[0]) * f, z: p[1] + (q[1] - p[1]) * f };
      }
    }
  }
  return best;
}
/** A line's own settings, above its routes. */
function lineRow(line) {
  const name = h('input', { class: 'grow', value: line.name, maxLength: 32 }), symbol = h('input', { value: line.symbol, maxLength: 4, size: 3, placeholder: '記号' });
  const color = h('input', { type: 'color', value: line.color });
  const save = () => edit({ op: 'putLine', id: line.id, version: line.version, name: name.value, symbol: symbol.value, color: color.value }, '保存しました');
  name.onchange = symbol.onchange = color.onchange = save;
  return h('div', { class: 'row', style: 'margin-top:10px' }, color, symbol, name,
    h('button', { class: 'small danger', title: '路線を削除(ルートは残ります)', onclick: () => { if (confirm(line.name + ' を削除しますか?')) edit({ op: 'deleteLine', id: line.id }, '削除しました'); } }, '×'));
}
function renderRoutes() {
  const d = state.draft;
  routeSide.replaceChildren(h('div', { class: 'row' }, h('h2', { class: 'grow' }, 'ルート'), h('button', { class: 'primary', onclick: newService }, '+ 新規')));
  const item = (s, i) => h('div', { class: 'item' + (d && d.id === s.id ? ' on' : ''), onclick: () => { selectService(i); renderRoutes(); } },
    h('span', { class: 'chip', style: 'background:' + s.color }), h('span', { class: 'grow' }, s.name), h('span', { class: 'badge' }, s.type));
  const lines = state.ed.lines || [];
  [...lines, { id: NONE, name: '路線に未割当' }].forEach(line => {
    const members = state.ed.services.map((s, i) => [s, i]).filter(([s]) => (lines.some(l => l.id === s.line) ? s.line : NONE) === line.id);
    if (line.id === NONE) { if (!members.length) return; routeSide.append(h('h3', {}, line.name)); }
    else routeSide.append(lineRow(line));
    members.forEach(([s, i]) => routeSide.append(item(s, i)));
  });
  routeSide.append(h('button', { class: 'small', onclick: () => edit({ op: 'putLine', id: crypto.randomUUID(), version: 0, name: '路線 ' + (lines.length + 1), symbol: '', color: '#0057b8' }) }, '+ 路線を作る(ルートをまとめる)'));
  if (d && d.version > 0) routeSide.append(h('h3', {}, 'このルートの路線'), h('select', { onchange: e => { state.draft = null; edit({ op: 'assignLine', id: d.id, line: e.target.value }, '割り当てました'); } },
    [{ id: NONE, name: '(割り当てない)' }, ...lines].map(l => h('option', { value: l.id, selected: l.id === (d.line || NONE) }, l.name))));
  if (!d) { routeView.render(); return; }
  const change = (key, value) => { d[key] = value; d.dirty = true; routeView.render(); };
  routeSide.append(h('h3', {}, '名前・種別・色'), h('div', { class: 'row' },
    h('input', { class: 'grow', value: d.name, maxLength: 32, oninput: e => change('name', e.target.value) }),
    h('input', { value: d.type, maxLength: 16, style: 'width:80px', oninput: e => change('type', e.target.value) }),
    h('input', { type: 'color', value: d.color, oninput: e => change('color', e.target.value) })),
    h('h3', {}, '車両の状態(このルートの初期値)'),
    h('div', { style: 'display:flex;flex-direction:column;gap:6px' }, stateSelects(d.state, state.formation, ['オン(初期)', '上げ(初期)', '編成の設定'], () => { d.dirty = true; })),
    h('h3', {}, '停車駅(ドラッグで並べ替え)'));
  const list = h('div', { class: 'stoplist', style: 'display:flex;flex-direction:column;gap:6px' });
  let timed = 0;
  d.stops.forEach((s, i) => {
    const time = s.pass ? '' : (!d.dirty && d.times && d.times[timed] !== undefined ? minsec(d.times[timed]) : '');
    if (!s.pass) timed++;
    list.append(h('div', { class: 'item', draggable: true,
      ondragstart: e => e.dataTransfer.setData('text/plain', String(i)),
      ondragover: e => { e.preventDefault(); e.currentTarget.classList.add('drag-over'); },
      ondragleave: e => e.currentTarget.classList.remove('drag-over'),
      ondrop: e => { e.preventDefault(); const [moved] = d.stops.splice(+e.dataTransfer.getData('text/plain'), 1); d.stops.splice(i, 0, moved); d.dirty = true; renderRoutes(); } },
      h('span', { class: 'dim' }, '≡'), h('span', { class: 'grow' + (s.pass ? ' dim' : '') }, platformName(marker(s.platform))),
      h('span', { class: 'dim' }, time),
      h('button', { class: 'small', disabled: !s.pass && (i === 0 || i === d.stops.length - 1), title: i === 0 || i === d.stops.length - 1 ? '始点と終点は停車です' : '', onclick: () => { s.pass = !s.pass; d.dirty = true; renderRoutes(); } }, s.pass ? '通過' : '停車'),
      h('input', { style: 'width:52px;padding:2px 6px', placeholder: '秒', title: '停車秒数(空欄は自動)', value: s.dwell < 0 ? '' : s.dwell,
        onchange: e => { s.dwell = /^\d+$/.test(e.target.value) ? +e.target.value : -1; d.dirty = true; renderRoutes(); } }),
      h('button', { class: 'small danger', onclick: () => { d.stops.splice(i, 1); d.dirty = true; renderRoutes(); } }, '×'),
      s.pass ? null : setSelect(s)));
  });
  routeSide.append(list);
  [d.stops[0], d.stops[d.stops.length - 1]].forEach(s => { if (s && s.pass && marker(s.platform) && marker(s.platform).kind !== 'route' && !marker(s.platform).segment) s.pass = false; });
  if (!d.stops.length) routeSide.append(h('div', { class: 'dim' }, '地図の駅を、停まる順にクリックしてください'));
  else if (!d.dirty && !d.times) routeSide.append(h('div', { class: 'bad' }, '経路がつながっていないため、所要時間を計算できません'));
  routeSide.append(h('div', { class: 'row' },
    h('button', { class: 'primary grow', onclick: () => {
      const { id, version, name, type, color, stops, vias, state: cab } = d;
      state.draft = null;
      edit({ op: 'putService', service: { id, version, name, type, color, stops, state: cab }, vias: vias.filter(v => stops.some(s => s.platform === v.id)) });
    } }, d.dirty ? '保存する' : '保存'),
    d.version > 0 ? h('button', { class: 'danger', onclick: () => { if (confirm(d.name + ' を削除しますか?')) { state.draft = null; edit({ op: 'deleteService', id: d.id }, '削除しました'); } } }, '削除') : null));
  routeView.render();
}

// ---- how the cars are set up: lights, pantograph, destination sign ----
/** At a stop: nothing, or a set of cars that is split off (the front ones) or coupled on at the back there. */
function setSelect(stop) {
  const value = stop.set ? (stop.drop ? 'd:' : 'p:') + stop.set : '';
  const options = [['', '分割・併結なし'], ...state.ed.formations.flatMap(f => [['d:' + f.id, '分割: 前の' + f.name + 'を切り離す'], ['p:' + f.id, '併結: ' + f.name + 'を後ろに連結']])];
  return h('select', { style: 'flex-basis:100%', title: 'この駅で車両を切り離す・連結する', onchange: e => {
    const v = e.target.value;
    stop.set = v ? v.slice(2) : null;
    stop.drop = v.startsWith('d:');
    state.draft.dirty = true;
    renderRoutes();
  } }, options.map(([id, name]) => h('option', { value: id, selected: id === value }, name)));
}

/** The sign names of the vehicle at the head of a formation (or of any formation). */
function signNames(formationId) {
  const forms = state.ed.formations;
  const picked = [forms.find(f => f.id === formationId), ...forms].filter(Boolean);
  for (const f of picked) {
    const head = f.units && f.units[0] && state.ed.vehicles.find(v => v.id === f.units[0].model);
    if (head && head.signs && head.signs.length) return head.signs;
  }
  return [];
}
/** Three selects over a [lights, pantograph, sign] array; 'unset' names what -1 stands for. */
function stateSelects(value, formationId, unset, change) {
  const select = (i, options, title) => h('select', { title, onchange: e => { value[i] = +e.target.value; change(); } },
    options.map(([v, label]) => h('option', { value: v, selected: v === value[i] }, label)));
  return [select(0, [[-1, '室内灯: ' + unset[0]], [1, '室内灯 オン'], [0, '室内灯 オフ']], '室内灯'),
    select(1, [[-1, 'パンタ: ' + unset[1]], [1, 'パンタ 上げ'], [0, 'パンタ 下げ']], 'パンタグラフ'),
    select(2, [[-1, '幕: ' + unset[2]], ...signNames(formationId).map((n, k) => [k, n])], '行先・方向幕')];
}

// ---- timetable ----
const formationName = id => id === NONE ? '未割当' : (state.ed.formations.find(f => f.id === id) || { name: '?' }).name;
const formationSelect = (value, onchange) => h('select', { onchange }, [...state.ed.formations.map(f => [f.id, f.name]), [NONE, '未割当']]
  .map(([id, name]) => h('option', { value: id, selected: id === value }, name)));
function timetablePage(root) {
  const services = state.ed.services;
  const side = h('aside', {}, h('h2', {}, 'ダイヤ'));
  const page = h('section', { class: 'page' });
  root.append(side, page);
  if (!services.length) { page.append(h('div', { class: 'dim' }, '先に「路線」で路線を作ってください')); return; }
  const s = services[Math.min(state.service, services.length - 1)] || services[0];
  services.forEach((x, i) => side.append(h('div', { class: 'item' + (x.id === s.id ? ' on' : ''), onclick: () => { selectService(i); show(); } },
    h('span', { class: 'chip', style: 'background:' + x.color }), h('span', { class: 'grow' }, x.name), h('span', { class: 'badge' }, x.departures.length + '本'))));
  if (state.formation !== NONE && !state.ed.formations.some(f => f.id === state.formation)) state.formation = state.ed.formations[0] ? state.ed.formations[0].id : NONE;
  const from = h('input', { placeholder: '06:00', size: 8 }), to = h('input', { placeholder: '23:00', size: 8 });
  const every = h('input', { value: '10', size: 4 }), offset = h('input', { value: '5', size: 4 });
  const source = h('select', {}, services.filter(x => x.id !== s.id).map(x => h('option', { value: x.id }, x.name)));
  const add = (a, b) => {
    if (a === null || b === null) { toast(ERRORS.time, true); return; }
    edit({ op: 'addDepartures', id: s.id, formation: state.formation, from: a, to: b, interval: (+every.value || 0) * 60 }, '追加しました');
  };
  page.append(h('h2', {}, s.name),
    h('div', { class: 'row' }, h('span', { class: 'dim' }, '編成'), formationSelect(state.formation, e => state.formation = e.target.value)),
    h('div', { class: 'row' }, h('span', { class: 'dim' }, '時刻'), from, h('button', { class: 'primary', onclick: () => add(parseTime(from.value), parseTime(from.value)) }, '1本追加'),
      h('span', { class: 'dim' }, '〜'), to, every, h('span', { class: 'dim' }, '分おき'), h('button', { onclick: () => add(parseTime(from.value), parseTime(to.value)) }, 'まとめて追加')),
    h('div', { class: 'row' }, h('span', { class: 'dim' }, 'コピー'), source, offset, h('span', { class: 'dim' }, '分ずらして'),
      h('button', { disabled: services.length < 2, onclick: () => edit({ op: 'copyDepartures', id: s.id, source: source.value, formation: state.formation, offset: (+offset.value || 0) * 60 }, 'コピーしました') }, 'コピー')));
  timeGrid(page, s);
}
/** The stations (with platform) a route stops at, in order. */
const calling = s => s.stops.filter(x => !x.pass).map(x => { const m = marker(x.platform); return m ? m.station + '/' + m.platform : x.platform; });

/** Whether two routes share one end and differ at the other, so that their trains can run coupled for a part. */
function shareAnEnd(a, b) {
  const x = calling(a), y = calling(b), most = Math.min(x.length, y.length);
  let head = 0, tail = 0;
  while (head < most && x[head] === y[head]) head++;
  while (tail < most && x[x.length - 1 - tail] === y[y.length - 1 - tail]) tail++;
  return [head, tail].some(n => n > 0 && n < x.length && n < y.length);
}

/** What a train couples with: none, or a train of another route within an hour of it. Saved at once. */
function withSelect(s, d) {
  const stored = s.departures.find(x => x.id === d.id);
  const found = state.ed.services.filter(o => o.id !== s.id && shareAnEnd(o, s)).flatMap(o => o.departures
    .filter(x => x.id === stored.with || (x.formation !== d.formation && x.with === NONE && Math.abs(x.time - d.time) <= 3600))
    .map(x => ({ id: x.id, time: x.time, text: o.name + ' ' + hhmm(x.time) })))
    .sort((a, b) => Math.abs(a.time - d.time) - Math.abs(b.time - d.time)).slice(0, 12);
  return h('select', { title: 'この列車をつないで走る相手', onchange: e => edit({ op: 'coupleDeparture', id: s.id, departure: d.id, with: e.target.value }, '併結を保存しました') },
    [[NONE, 'なし'], ...found.map(x => [x.id, x.text])].map(([id, name]) => h('option', { value: id, selected: id === (stored.with || NONE) }, name)));
}

/** The route's trains side by side: a row per stop, a column per train, edited like a spreadsheet. */
function timeGrid(page, s) {
  const stops = s.stops.filter(x => !x.pass);
  if (!s.leaves) { page.append(h('div', { class: 'bad' }, '経路がつながっていないため、時刻表を作れません')); return; }
  if (!state.grid || state.grid.id !== s.id || !state.grid.dirty.size) {
    state.grid = { id: s.id, deps: JSON.parse(JSON.stringify(s.departures)), dirty: new Set() };
  }
  const grid = state.grid, n = stops.length;
  const leaves = (d, i) => i === 0 ? 0 : d.times[i] >= 0 ? d.times[i] : s.leaves[i];
  const arrives = d => s.times[n - 1] + Math.max(0, ...stops.slice(1, n - 1).map((_, k) => leaves(d, k + 1) - s.leaves[k + 1]));
  const clockText = v => v % 60 ? hhmmss(v) : hhmm(v);
  const box = h('div', { class: 'scroll' });
  const bar = h('div', { class: 'row' });
  const draw = () => {
    const table = h('table', { class: 'grid' });
    table.append(h('tr', {}, h('th', {}, '駅 ／ 列車'), grid.deps.map((d, c) => h('th', {}, h('div', {}, (c + 1) + '本目'),
      formationSelect(d.formation, e => { d.formation = e.target.value; grid.dirty.add(d.id); draw(); }),
      h('button', { class: 'small danger', title: 'この列車を削除', onclick: () => { grid.dirty.delete(d.id); edit({ op: 'deleteDeparture', id: s.id, departure: d.id }, '削除しました'); } }, '×'))), h('th', {}, '追加')));
    stops.forEach((stop, i) => {
      const row = h('tr', {}, h('th', {}, platformName(marker(stop.platform)) + (i === n - 1 ? ' 着' : ' 発')));
      [...grid.deps, null].forEach((d, c) => {
        const value = !d ? '' : clockText(d.time + (i === n - 1 ? arrives(d) : leaves(d, i)));
        const input = h('input', { value, size: 7, readOnly: i === n - 1 || (!d && i > 0),
          class: (d && i > 0 && i < n - 1 && d.times[i] >= 0 ? 'hand ' : '') + (d && grid.dirty.has(d.id) ? 'changed' : '') });
        input.dataset.r = i; input.dataset.c = c;
        input.onchange = () => { put(i, c, input.value); draw(); focus(i, c); };
        input.onkeydown = e => {
          const move = { ArrowUp: [-1, 0], ArrowDown: [1, 0], Enter: [1, 0] }[e.key]
            || (e.key === 'ArrowLeft' && input.selectionStart === 0 && input.selectionEnd === 0 ? [0, -1] : null)
            || (e.key === 'ArrowRight' && input.selectionStart === input.value.length ? [0, 1] : null);
          if (!move) return;
          e.preventDefault();
          if (input.value !== value) { put(i, c, input.value); draw(); }
          focus(i + move[0], c + move[1]);
        };
        input.onpaste = e => {
          const text = e.clipboardData.getData('text');
          if (!/[\t\n]/.test(text.trim())) return;
          e.preventDefault();
          // a block copied from a spreadsheet: tabs between trains, lines between stops
          text.replace(/\r/g, '').replace(/\n$/, '').split('\n').forEach((line, dr) => line.split('\t').forEach((cell, dc) => { if (i + dr < n - 1) put(i + dr, c + dc, cell); }));
          draw(); focus(i, c);
        };
        row.append(h('td', {}, input));
      });
      table.append(row);
    });
    // coupling: this train runs as one with another for the part the two routes share
    table.append(h('tr', {}, h('th', {}, '併結先'), grid.deps.map(d => h('td', {}, s.departures.some(x => x.id === d.id) ? withSelect(s, d) : '')), h('td', {})));
    // detail settings, a row each: lights, pantograph, sign
    ['室内灯', 'パンタ', '方向幕'].forEach((label, k) => table.append(h('tr', {}, h('th', {}, label),
      grid.deps.map(d => { if (!d.state) d.state = [-1, -1, -1]; return h('td', {}, stateSelects(d.state, d.formation, ['ルート通り', 'ルート通り', 'ルート通り'], () => { grid.dirty.add(d.id); draw(); })[k]); }),
      h('td', {}))));
    box.replaceChildren(table);
    bar.replaceChildren(h('button', { class: 'primary', disabled: !grid.dirty.size, onclick: save }, '保存' + (grid.dirty.size ? '(' + grid.dirty.size + '本変更)' : '')),
      h('button', { disabled: !grid.dirty.size, onclick: () => { grid.dirty.clear(); state.grid = null; show(); } }, '元に戻す'),
      h('span', { class: 'dim' }, '時刻は 0630 / 6:30 / 6:30:15、「+2」で2分後ろへ。空欄は自動。Excelから貼り付けできます'));
  };
  const focus = (r, c) => { const el = box.querySelector('input[data-r="' + r + '"][data-c="' + c + '"]'); if (el) { el.focus(); el.select(); } };
  const put = (i, c, text) => {
    let d = grid.deps[c];
    const raw = text.trim();
    if (!d) {
      const time = i === 0 ? readTime(raw, null) : null;
      if (time === null || c > grid.deps.length) { if (raw) toast(ERRORS.time, true); return; }
      d = { id: crypto.randomUUID(), time, formation: state.formation, times: [], state: [-1, -1, -1] };
      grid.deps.push(d); grid.dirty.add(d.id);
      return;
    }
    while (d.times.length < n) d.times.push(-1);
    if (!raw && i > 0) { d.times[i] = -1; grid.dirty.add(d.id); return; }
    const time = readTime(raw, d.time + leaves(d, i));
    if (time === null || (i > 0 && time < d.time)) { toast(ERRORS.time, true); return; }
    if (i === 0) d.time = time; else if (i < n - 1) d.times[i] = time - d.time;
    grid.dirty.add(d.id);
  };
  const save = async () => {
    const departures = grid.deps.filter(d => grid.dirty.has(d.id)).map(d => ({ id: d.id, time: d.time, formation: d.formation, times: d.times, state: d.state }));
    grid.dirty.clear();
    state.grid = null;
    await edit({ op: 'setDepartures', id: s.id, departures }, '保存しました');
  };
  page.append(h('h3', {}, '時刻表'), bar, box);
  draw();
}
/** "0630", "6:30", "6:30:15", or "+2" / "-2" minutes from 'now'. */
function readTime(text, now) {
  const shift = /^([+-])(\d{1,3})$/.exec(text);
  if (shift) return now === null ? null : now + (shift[1] === '+' ? 60 : -60) * +shift[2];
  const bare = /^(\d{1,2})(\d{2})$/.exec(text);
  const value = parseTime(bare ? bare[1] + ':' + bare[2] : text);
  return value === null || value >= 48 * 3600 ? null : value;
}

// ---- duty chart ----
function dutyPage(root) {
  const page = h('section', { class: 'page' });
  root.append(page);
  const trips = state.ed.services.flatMap(s => s.departures.map(d => ({ service: s, id: d.id, formation: d.formation,
    time: d.time, end: d.time + (s.times ? s.times[s.times.length - 1] : 60) })));
  page.append(h('div', { class: 'row' }, h('h2', { class: 'grow' }, '運用'), h('span', { class: 'dim' }, '帯を別の編成の行へドラッグすると、担当が変わります')));
  if (!trips.length) { page.append(h('div', { class: 'dim' }, '先に「ダイヤ」で発車を追加してください')); return; }
  const start = Math.floor(Math.min(...trips.map(t => t.time)) / 3600) * 3600;
  const end = Math.ceil((Math.max(...trips.map(t => t.end)) + 60) / 3600) * 3600;
  // wide enough that a few-minute trip can still carry its label
  const shortest = Math.max(60, Math.min(...trips.map(t => t.end - t.time)));
  const width = Math.min(20000, Math.max(900, (end - start) / shortest * 80)), x = t => (t - start) / (end - start) * width;
  const chart = h('div', { class: 'gantt' });
  const head = h('div', { class: 'gantt-lane', style: 'width:' + width + 'px' });
  for (let t = start; t < end; t += 1800) head.append(h('span', { class: 'hour', style: 'left:' + x(t) + 'px' }, hhmm(t)));
  chart.append(h('div', { class: 'gantt-row head' }, h('div', { class: 'gantt-name' }, '編成'), head));
  [...state.ed.formations.map(f => [f.id, f.name]), [NONE, '未割当']].forEach(([id, name]) => {
    const lane = h('div', { class: 'gantt-lane', style: 'width:' + width + 'px',
      ondragover: e => { e.preventDefault(); lane.classList.add('drag-over'); },
      ondragleave: () => lane.classList.remove('drag-over'),
      ondrop: e => {
        e.preventDefault();
        const trip = trips.find(t => t.id === e.dataTransfer.getData('text/plain'));
        if (trip && trip.formation !== id) edit({ op: 'assignDeparture', id: trip.service.id, departure: trip.id, formation: id }, '担当を変えました');
      } });
    const duty = trips.filter(t => t.formation === id).sort((a, b) => a.time - b.time);
    duty.forEach((t, i) => {
      const next = duty[i + 1];
      if (id !== NONE && next && next.time - t.end <= state.ed.stayOut) {
        const gap = next.time - t.end;
        lane.append(h('div', { class: 'gap' + (gap < state.ed.minTurnaround ? ' short' : ''), title: gap < state.ed.minTurnaround ? '折返し時間が足りません' : '折返し ' + minsec(gap),
          style: 'left:' + x(t.end) + 'px;width:' + Math.max(0, x(next.time) - x(t.end)) + 'px' }));
      }
      lane.append(h('div', { class: 'bar', draggable: true, title: hhmmss(t.time) + ' → ' + hhmmss(t.end) + ' ' + t.service.name,
        style: 'left:' + x(t.time) + 'px;width:' + Math.max(14, x(t.end) - x(t.time)) + 'px;background:' + t.service.color,
        ondragstart: e => e.dataTransfer.setData('text/plain', t.id) }, hhmm(t.time) + ' ' + t.service.name));
    });
    chart.append(h('div', { class: 'gantt-row' }, h('div', { class: 'gantt-name' }, name), lane));
  });
  page.append(chart);
}

// ---- 3D preview (WebGL) ----
class Viewer {
  constructor(canvas) {
    this.canvas = canvas; this.yaw = 0.9; this.pitch = 0.25; this.zoom = 1; this.parts = []; this.auto = true; this.length = 20;
    const gl = this.gl = canvas.getContext('webgl', { antialias: true, premultipliedAlpha: false });
    if (!gl) return;
    const shader = (type, code) => { const s = gl.createShader(type); gl.shaderSource(s, code); gl.compileShader(s); return s; };
    const p = this.program = gl.createProgram();
    gl.attachShader(p, shader(gl.VERTEX_SHADER, 'attribute vec3 pos; attribute vec2 uv; uniform mat4 m; varying vec2 t; void main(){ t = uv; gl_Position = m * vec4(pos, 1.0); }'));
    gl.attachShader(p, shader(gl.FRAGMENT_SHADER, 'precision mediump float; uniform sampler2D s; varying vec2 t; void main(){ vec4 c = texture2D(s, t); if (c.a < 0.05) discard; gl_FragColor = c; }'));
    gl.linkProgram(p);
    let last = null;
    canvas.addEventListener('pointerdown', e => { last = [e.clientX, e.clientY]; this.auto = false; canvas.setPointerCapture(e.pointerId); });
    canvas.addEventListener('pointerup', () => last = null);
    canvas.addEventListener('pointermove', e => {
      if (!last) return;
      this.yaw += (e.clientX - last[0]) * 0.01;
      this.pitch = Math.max(-0.2, Math.min(1.4, this.pitch + (e.clientY - last[1]) * 0.01));
      last = [e.clientX, e.clientY];
    });
    canvas.addEventListener('wheel', e => { e.preventDefault(); this.zoom = Math.max(0.5, Math.min(6, this.zoom * Math.pow(1.0012, -e.deltaY))); }, { passive: false });
    const frame = () => { if (!canvas.isConnected) return; this.draw(); requestAnimationFrame(frame); };
    requestAnimationFrame(frame);
  }
  texture(source) {
    const gl = this.gl, t = gl.createTexture();
    gl.bindTexture(gl.TEXTURE_2D, t);
    const set = image => {
      gl.bindTexture(gl.TEXTURE_2D, t);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, image);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    };
    if (Array.isArray(source)) {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array(source));
      gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    } else {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, 1, 1, 0, gl.RGBA, gl.UNSIGNED_BYTE, new Uint8Array([90, 100, 110, 255]));
      const image = new Image();
      // npot textures need no mipmaps, set above
      image.onload = () => set(image);
      image.src = source;
    }
    return t;
  }
  buffer(data) { const b = this.gl.createBuffer(); this.gl.bindBuffer(this.gl.ARRAY_BUFFER, b); this.gl.bufferData(this.gl.ARRAY_BUFFER, new Float32Array(data), this.gl.STATIC_DRAW); return { b, n: data.length / 5 }; }
  box(x0, y0, z0, x1, y1, z1, color) {
    const c = [[x0, y0, z0], [x1, y0, z0], [x1, y1, z0], [x0, y1, z0], [x0, y0, z1], [x1, y0, z1], [x1, y1, z1], [x0, y1, z1]];
    const data = [];
    [[0, 1, 2, 3], [5, 4, 7, 6], [4, 0, 3, 7], [1, 5, 6, 2], [3, 2, 6, 7], [4, 5, 1, 0]].forEach((f, i) => {
      [0, 1, 2, 0, 2, 3].forEach(k => data.push(...c[f[k]], 0, 0));
    });
    return { ...this.buffer(data), texture: this.texture([...color, 255]) };
  }
  async show(model, length) {
    if (!this.gl || model === this.model) return;
    this.model = model; this.length = length || 20;
    if (!model) {
      this.parts = [this.box(-1.4, 1, -9.7, 1.4, 3.6, 9.7, [210, 216, 222]), this.box(-1.42, 1.8, -9.7, 1.42, 2.1, 9.7, [31, 122, 77]),
        this.box(-1, 0.3, -8.5, 1, 1, -5.5, [40, 40, 40]), this.box(-1, 0.3, 5.5, 1, 1, 8.5, [40, 40, 40])];
      return;
    }
    const data = await api('model?id=' + encodeURIComponent(model));
    if (this.model !== model) return;
    const textures = {};
    this.parts = data.parts.map(p => ({ ...this.buffer(p.data),
      texture: textures[p.texture] || (textures[p.texture] = this.texture('api/texture?id=' + encodeURIComponent(model) + '&file=' + encodeURIComponent(p.texture))) }));
  }
  draw() {
    const gl = this.gl, c = this.canvas;
    if (!gl) return;
    if (c.width !== c.clientWidth || c.height !== c.clientHeight) { c.width = c.clientWidth; c.height = c.clientHeight; }
    if (this.auto) this.yaw += 0.006;
    gl.viewport(0, 0, c.width, c.height);
    gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
    gl.enable(gl.DEPTH_TEST); gl.enable(gl.BLEND); gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    gl.useProgram(this.program);
    // orthographic view: turn about y, tilt about x
    const s = 2 / (this.length * 1.1) * this.zoom, ay = s * c.width / c.height;
    const cy = Math.cos(this.yaw), sy = Math.sin(this.yaw), cp = Math.cos(this.pitch), sp = Math.sin(this.pitch);
    const lift = 1.8;
    // the third row is negative: clip space is left handed, the model is right handed
    const m = [s * cy, ay * sy * sp, sy * cp * 0.02, 0, 0, ay * cp, -sp * 0.02, 0, s * sy, -ay * cy * sp, -cy * cp * 0.02, 0,
      0, -lift * ay * cp, lift * sp * 0.02, 1];
    gl.uniformMatrix4fv(gl.getUniformLocation(this.program, 'm'), false, m);
    const pos = gl.getAttribLocation(this.program, 'pos'), uv = gl.getAttribLocation(this.program, 'uv');
    for (const part of this.parts) {
      gl.bindBuffer(gl.ARRAY_BUFFER, part.b);
      gl.enableVertexAttribArray(pos); gl.vertexAttribPointer(pos, 3, gl.FLOAT, false, 20, 0);
      gl.enableVertexAttribArray(uv); gl.vertexAttribPointer(uv, 2, gl.FLOAT, false, 20, 12);
      gl.bindTexture(gl.TEXTURE_2D, part.texture);
      gl.drawArrays(gl.TRIANGLES, 0, part.n);
    }
  }
}

// ---- vehicles and formations ----
/** Where a set of cars is left or picked up by the routes: it has no route of its own, but follows them. */
const setUses = f => state.ed.services.flatMap(sv => sv.stops.filter(st => st.set === f.id)
  .map(st => sv.name + ' の ' + ((marker(st.platform) || {}).station || '?') + (st.drop ? ' で切り離され、車庫へ入ります' : ' で車庫から出て、連結されます')));
let viewer;
const vehicle = id => state.ed.vehicles.find(v => v.id === id) || { id: '', length: 20, maxSpeed: 100, seats: 16, signs: [] };
const vehicleName = id => id || '内蔵の車両';
function vehiclesPage(root) {
  const side = h('aside', {}), page = h('section', { class: 'page' });
  root.append(side, page);
  const canvas = h('canvas'), info = h('div', { class: 'hint' }), strip = h('div', { class: 'train-strip' }), summary = h('div', { class: 'dim' });
  const search = h('input', { placeholder: '車両をさがす', oninput: () => list() });
  const items = h('div', { style: 'display:flex;flex-direction:column;gap:4px' });
  side.append(h('h2', {}, '車両'), search, items);
  const preview = id => {
    const v = vehicle(id);
    viewer.show(id, v.length);
    info.textContent = vehicleName(id) + ' ・ ' + v.length + 'm ・ 最高 ' + v.maxSpeed + 'km/h ・ 座席 ' + v.seats + '(ドラッグで回転、ホイールで拡大)';
  };
  const list = () => {
    items.replaceChildren(...['', ...state.ed.vehicles.map(v => v.id)].filter(id => vehicleName(id).includes(search.value)).map(id =>
      h('div', { class: 'item' + (id === state.buildPick ? ' on' : ''), onclick: () => { state.buildPick = id; state.buildSel = -1; list(); cars(); preview(id); } },
        h('span', { class: 'grow' }, vehicleName(id)),
        h('button', { class: 'small', title: '編成の後ろに追加', onclick: e => { e.stopPropagation(); if (state.build.length < 16) state.build.push({ model: id, reversed: false }); cars(); } }, '+ 追加'))));
  };
  const cars = () => {
    strip.replaceChildren(...state.build.map((car, i) => h('div', { class: 'car' + (i === state.buildSel ? ' on' : ''), draggable: true,
      onclick: () => { state.buildSel = i; cars(); preview(car.model); },
      ondragstart: e => e.dataTransfer.setData('text/plain', String(i)),
      ondragover: e => e.preventDefault(),
      ondrop: e => { e.preventDefault(); const [moved] = state.build.splice(+e.dataTransfer.getData('text/plain'), 1); state.build.splice(i, 0, moved); cars(); } },
      h('div', {}, (i + 1) + '号車 ' + (car.reversed ? '◀' : '▶')), h('div', { class: 'dim' }, car.model.replace(/^.*?_(?=\d)/, '') || '内蔵'),
      h('div', { class: 'row', style: 'justify-content:center;gap:4px' },
        h('button', { class: 'small', onclick: e => { e.stopPropagation(); car.reversed = !car.reversed; cars(); } }, '反転'),
        h('button', { class: 'small danger', onclick: e => { e.stopPropagation(); state.build.splice(i, 1); state.buildSel = -1; cars(); } }, '×')))));
    if (!state.build.length) strip.append(h('div', { class: 'dim' }, '左の「+ 追加」で、1両ずつ並べます(左が先頭。ドラッグで並べ替え)'));
    summary.textContent = state.build.length + '両 ・ ' + Math.round(state.build.reduce((n, c) => n + vehicle(c.model).length, 0)) + 'm';
  };
  const depots = state.ed.markers.filter(m => m.kind === 'depot');
  if (!depots.some(d => d.id === state.depot)) state.depot = depots[0] ? depots[0].id : null;
  const name = h('input', { placeholder: '編成名', maxLength: 32 });
  const stations = platforms().filter(p => p.kind === 'station');
  const pick = (selected) => h('select', {}, stations.map((p, i) => h('option', { value: p.id, selected: i === selected }, platformName(p))));
  const rows = state.ed.formations.map(f => {
    const from = pick(0), to = pick(Math.min(1, stations.length - 1)), trips = h('input', { value: '1', size: 2 });
    const signs = vehicle(f.units[0].model).signs;
    return h('div', { class: 'item', style: 'cursor:default;flex-wrap:wrap' },
      h('div', { class: 'grow' }, h('b', {}, f.name), ' ', h('span', { class: 'dim' }, f.units.length + '両 ' + Math.round(f.length) + 'm'), ' ',
        h('span', { class: 'badge' }, f.out ? '運行中' : '車庫内'), setUses(f).length ? h('span', { class: 'badge' }, '増結用') : null,
        setUses(f).map(t => h('div', { class: 'dim' }, t))),
      signs.length ? h('select', { title: '行先表示', onchange: e => edit({ op: 'sign', formation: f.id, sign: +e.target.value }) },
        signs.map((s, i) => h('option', { value: i, selected: i === f.sign % signs.length }, s))) : null,
      f.out ? h('button', { onclick: () => edit({ op: 'recall', formation: f.id }, '車庫に戻しました') }, '車庫に戻す')
        : h('span', { class: 'row' }, '試運転:', from, '⇔', to, trips, '往復',
          h('button', { onclick: () => edit({ op: 'dispatch', formation: f.id, from: from.value, to: to.value, trips: +trips.value || 1 }, '出庫しました') }, '出庫')),
      h('button', { class: 'small danger', disabled: f.out, onclick: () => { if (confirm(f.name + ' を削除しますか?')) edit({ op: 'deleteFormation', formation: f.id }, '削除しました'); } }, '削除'));
  });
  page.append(h('div', { class: 'viewer' }, canvas, info), h('h3', {}, '組み立て中の編成'), strip, summary,
    h('div', { class: 'row' }, h('span', { class: 'dim' }, '車庫'),
      h('select', { onchange: e => state.depot = e.target.value }, depots.map(d => h('option', { value: d.id, selected: d.id === state.depot }, d.name + '(' + d.length + 'm)'))),
      name, h('button', { class: 'primary', onclick: () => {
        if (!state.depot) { toast('先にゲーム内で車庫マーカーを置いてください', true); return; }
        if (!state.build.length) { toast('車両を追加してください', true); return; }
        edit({ op: 'register', depot: state.depot, name: name.value, units: state.build }, '編成を登録しました');
      } }, 'この編成を登録')),
    h('h3', {}, '登録済みの編成'), ...rows);
  viewer = new Viewer(canvas);
  list(); cars(); preview(state.buildSel >= 0 && state.build[state.buildSel] ? state.build[state.buildSel].model : state.buildPick);
}

// ---- track equipment and members ----
function equipmentPage(root) {
  const page = h('section', { class: 'page' });
  root.append(page);
  if (state.me.role === 'ADMIN') {
    page.append(h('h2', {}, 'メンバー(接続中のプレイヤー)'), h('table', { class: 'board', style: 'max-width:520px' },
      state.ed.players.map(p => h('tr', {}, h('td', {}, p.name), h('td', {}, h('span', { class: 'badge' }, { ADMIN: 'アドミン', BUILDER: 'ビルダー', VISITOR: 'ビジター' }[p.role])),
        h('td', {}, p.role === 'ADMIN' ? h('span', { class: 'dim' }, 'サーバー管理者') :
          h('button', { class: 'small', onclick: () => edit({ op: 'setRole', player: p.id, builder: p.role !== 'BUILDER' }) }, p.role === 'BUILDER' ? 'ビジターにする' : 'ビルダーにする'))))));
  }
  const kinds = { station: '駅', stabling: '留置線', depot: '車庫', speed: '制限速度', signal: '信号', route: '経由点', spot: 'スポット' };
  page.append(h('h2', {}, 'マーカー'), h('table', { class: 'board' }, state.ed.markers.map(m => {
    const station = m.kind === 'station' || m.kind === 'stabling';
    const name = station ? h('input', { value: m.station, size: 14 }) : null, platform = station ? h('input', { value: m.platform, size: 4 }) : null;
    const length = station ? h('input', { value: m.length, size: 4 }) : null;
    return h('tr', {}, h('td', {}, h('span', { class: 'badge' }, kinds[m.kind])),
      h('td', {}, station ? h('span', { class: 'row' }, name, platform, '番線', length, 'm',
        h('button', { class: 'small', onclick: () => edit({ op: 'renameStation', id: m.id, station: name.value, platform: platform.value, length: +length.value || 0 }) }, '変更'))
        : m.kind === 'depot' || m.kind === 'spot' ? m.name : m.kind === 'speed' ? m.kmh + ' km/h' : ''),
      h('td', { class: 'dim' }, Math.round(m.x) + ', ' + Math.round(m.z)),
      h('td', {}, h('button', { class: 'small danger', onclick: () => { if (confirm('このマーカーを削除しますか?')) edit({ op: 'deleteMarker', id: m.id }, '削除しました'); } }, '削除')));
  })));
}

// ---- signals: a CTC board of the line, signal blocks and their rules ----
const ASPECT = ['#ff4d4d', '#ffb020', '#ffd84d', '#a6e22e', '#3ddc84', '#20ffc8'];
const ASPECT_NAME = ['停止', '警戒', '注意', '減速', '進行', '高速進行'];
const CAPS = ['制限なし', '停止(赤)', '警戒(YY)', '注意(Y)', '減速(YG)'];
let sigView, sigList, sigSide, sigLive = {};
const blockKey = b => b.x + ',' + b.y + ',' + b.z;
const sigBlocks = () => (state.ed && state.ed.signalBlocks) || [];
const sigMarkers = kind => (state.ed ? state.ed.markers.filter(m => m.kind === kind) : []);
const sigSelected = () => sigBlocks().find(b => blockKey(b) === state.sig.sel) || null;
function signalsPage(root) {
  const canvas = h('canvas');
  sigList = h('aside', { class: 'left' });
  sigSide = h('aside', { class: 'right wide' });
  root.append(sigList, h('div', { class: 'stage' }, canvas, h('div', { class: 'hint' }, 'シグナルブロック(□)や信号(●)をクリックして選択')), sigSide);
  sigView = new MapView(canvas, drawCtc, (x, y) => {
    let best = null, bestD = 16;
    sigBlocks().forEach(b => { const p = sigView.screen(b.x + 0.5, b.z + 0.5), d = Math.hypot(p[0] - x, p[1] - y); if (d < bestD) { bestD = d; best = blockKey(b); } });
    if (best) { state.sig.sel = best; state.sig.dirty = false; sigPanels(); sigView.render(); }
  });
  requestAnimationFrame(() => { sigView.fit(state.ed.track); sigView.render(); sigPanels(); });
}
function drawCtc(g, v) {
  const ed = state.ed;
  if (!ed) return;
  ed.track.forEach(t => v.line(g, t.points, '#364250', 3));
  const seen = {};
  ed.markers.forEach(m => {
    if ((m.kind === 'station') && !seen[m.station + m.platform]) { seen[m.station + m.platform] = 1; v.dot(g, m.x, m.z, 5, '#fff', '#18202b'); v.label(g, m.x, m.z, m.station + ' ' + m.platform, '#9fb4cc', -11); }
    if (m.kind === 'spot') {
      const [sx, sy] = v.screen(m.x, m.z);
      g.fillStyle = '#ffa040'; g.beginPath(); g.moveTo(sx, sy - 7); g.lineTo(sx + 7, sy); g.lineTo(sx, sy + 7); g.lineTo(sx - 7, sy); g.closePath(); g.fill();
      v.label(g, m.x, m.z, m.name, '#ffb866', 20);
    }
    if (m.kind === 'signal') {
      const color = ASPECT[Math.max(0, Math.min(5, m.aspect))];
      v.dot(g, m.x, m.z, 7, color, '#0f141b');
    }
  });
  const sel = sigSelected();
  sigBlocks().forEach(b => {
    const [sx, sy] = v.screen(b.x + 0.5, b.z + 0.5);
    g.fillStyle = b.power > 0 ? '#ff6b6b' : '#3fd0f0';
    g.fillRect(sx - 7, sy - 7, 14, 14);
    g.lineWidth = 2; g.strokeStyle = sel && blockKey(sel) === blockKey(b) ? '#fff' : '#0f141b'; g.strokeRect(sx - 7, sy - 7, 14, 14);
  });
  (ed.trains || []).forEach(t => {
    v.dot(g, t.x, t.z, 8, t.delay >= 30 ? '#ff6b6b' : '#ffd866', '#0f141b');
    v.label(g, t.x, t.z, t.name, '#ffd866', 22);
  });
}
const readingChips = l => !('aspect' in l) ? [h('span', { class: 'live' }, '-')] : [
  h('span', { class: 'badge' + (l.occupied ? ' on' : '') }, l.occupied ? '在線' : 'なし'),
  h('span', { class: 'live' }, l.passes >= 9999 ? '-' : l.passes + 's'),
  h('span', { class: 'live' }, l.departs >= 9999 ? '-' : l.departs + 's')];
function sigPanels() {
  if (!sigList) return;
  const blocks = sigBlocks(), signals = sigMarkers('signal');
  sigList.replaceChildren(h('h2', {}, 'シグナルブロック (' + blocks.length + ')'));
  if (!blocks.length) sigList.append(h('div', { class: 'dim' }, 'まだありません。ゲーム内でシグナルブロックを置くと、ここに出ます'));
  blocks.forEach(b => sigList.append(h('div', { class: 'item' + (blockKey(b) === state.sig.sel ? ' sel' : ''),
    onclick: () => { state.sig.sel = blockKey(b); state.sig.dirty = false; if (sigView) { sigView.cx = b.x; sigView.cz = b.z; sigView.render(); } sigPanels(); } },
    h('span', { class: 'lamp', style: 'color:' + (b.power > 0 ? '#ff6b6b' : '#3fd0f0') }),
    h('div', { class: 'grow' }, h('div', { class: 'mono' }, b.x + ', ' + b.y + ', ' + b.z), h('div', { class: 'dim' }, '接続 ' + b.links.length + ' ・ ルール ' + b.rules.length)),
    b.power > 0 ? h('span', { class: 'badge on' }, '赤石 ' + b.power) : null)));
  sigList.append(h('h3', {}, '信号 (' + signals.length + ')'));
  signals.forEach(m => sigList.append(h('div', { class: 'item', onclick: () => { if (sigView) { sigView.cx = m.x; sigView.cz = m.z; sigView.render(); } } },
    h('span', { class: 'lamp', style: 'color:' + ASPECT[Math.max(0, Math.min(5, m.aspect))] }),
    h('div', { class: 'grow mono' }, Math.round(m.x) + ', ' + Math.round(m.z)), h('span', { class: 'dim' }, ASPECT_NAME[Math.max(0, Math.min(5, m.aspect))]))));
  sigDetail();
}
function sigDetail() {
  if (!sigSide) return;
  const block = sigSelected();
  sigLive = {};
  if (!block) { sigSide.replaceChildren(h('h2', {}, 'シグナルブロック'), h('div', { class: 'dim' }, '左の一覧か地図で選んでください。'),
    h('h3', {}, '使い方'), h('div', { class: 'dim' }, '1. シグナルリンクでブロックを選び、マーカー・信号機をクリックして接続'),
    h('div', { class: 'dim' }, '2. ここで条件式を書く  例: cross.passes < 30'), h('div', { class: 'dim' }, '3. 条件が成り立つ間、信号を制限し、赤石を出す')); return; }
  const admin = state.me.role === 'ADMIN';
  const key = blockKey(block);
  if (state.sig.key !== key || !state.sig.draft || !state.sig.dirty) {
    state.sig.key = key;
    state.sig.draft = { aliases: block.links.map(l => l.alias), rules: block.rules.map(r => ({ expr: r.expr, cap: r.cap, power: r.power })) };
    state.sig.dirty = false;
  }
  const d = state.sig.draft;
  const dirty = () => { state.sig.dirty = true; };
  sigSide.replaceChildren(h('div', { class: 'row' }, h('h2', { class: 'grow mono' }, block.x + ', ' + block.y + ', ' + block.z),
    h('span', { id: 'sig-power', class: 'badge' + (block.power > 0 ? ' on' : '') }, '赤石 ' + block.power)));
  sigSide.append(h('h3', {}, '接続(読み取るもの)'));
  if (!block.links.length) sigSide.append(h('div', { class: 'dim' }, 'つながっていません'));
  const grid = h('div', { class: 'sig-grid' });
  if (block.links.length) grid.append(h('span', { class: 'dim' }, '名前'), h('span', { class: 'dim' }, '対象'), h('span', { class: 'dim' }, '在線'), h('span', { class: 'dim' }, '通過まで'), h('span', { class: 'dim' }, '出発まで'), h('span', {}));
  block.links.forEach((l, i) => {
    const alias = h('input', { class: 'mono', value: d.aliases[i], size: 9, maxLength: 16, disabled: !admin, oninput: e => { d.aliases[i] = e.target.value; dirty(); } });
    const cells = h('span', { class: 'row' }), pass = h('span', { class: 'live' }), dep = h('span', { class: 'live' });
    sigLive[l.alias] = { cells, pass, dep };
    grid.append(alias, h('span', {}, l.label), cells, pass, dep,
      admin ? h('button', { class: 'small danger', title: '接続を外す', onclick: () => { d.aliases[i] = ''; dirty(); saveSignalBlock(block); } }, '×') : h('span', {}));
    liveFill(l);
  });
  sigSide.append(grid);
  sigSide.append(h('h3', {}, 'ルール(条件を選ぶ)'));
  const names = d.aliases.filter(Boolean);
  d.rules.forEach((r, i) => {
    const err = block.rules[i] && block.rules[i].error && !state.sig.dirty ? block.rules[i].error : '';
    const card = h('div', { class: 'item', style: 'flex-direction:column;align-items:stretch;gap:8px' });
    const parsed = parseCond(r.expr);
    const update = () => { r.expr = condText(parsed); dirty(); sigDetail(); };
    if (!parsed) {
      card.append(h('div', { class: 'row' }, h('input', { class: 'expr', value: r.expr, disabled: !admin, oninput: e => { r.expr = e.target.value; dirty(); } }),
        admin ? h('button', { class: 'small', onclick: () => { r.expr = ''; dirty(); sigDetail(); } }, 'ボタンで作り直す') : null));
    } else {
      parsed.clauses.forEach((c, n) => {
        const pick = (opts, value, change) => h('select', { disabled: !admin, onchange: e => change(e.target.value) }, opts.map(([v, label]) => h('option', { value: v, selected: String(v) === String(value) }, label)));
        const row = h('div', { class: 'row' },
          pick((names.length ? names : [c.alias]).map(x => [x, x]), c.alias, v => { c.alias = v; update(); }),
          pick(COND_FIELDS.map((f, k) => [k, f[1]]), c.field, v => { Object.assign(c, condField(c, +v)); update(); }));
        if (c.field === 0) row.append(pick([[0, 'いる'], [1, 'いない']], c.negate ? 1 : 0, v => { c.negate = v === '1'; update(); }));
        else row.append(pick(COND_OPS.map((o, k) => [k, o[1]]), c.op, v => { c.op = +v; update(); }),
          c.field === 3 ? pick(ASPECT_NAME.map((x, k) => [k, x]), c.value, v => { c.value = +v; update(); })
            : pick(COND_SECONDS.map(s => [s, s + '秒']), c.value, v => { c.value = +v; update(); }));
        if (admin) row.append(h('button', { class: 'small danger', onclick: () => { parsed.clauses.splice(n, 1); update(); } }, '×'));
        card.append(row);
      });
      if (admin) {
        const bar = h('div', { class: 'row' });
        if (parsed.clauses.length < 4 && names.length) bar.append(h('button', { class: 'small', onclick: () => { parsed.clauses.push({ alias: names[0], field: 1, op: 0, value: 30, negate: false }); update(); } }, '+ 条件'));
        if (parsed.clauses.length > 1) bar.append(h('select', { onchange: e => { parsed.all = e.target.value === 'all'; update(); } },
          h('option', { value: 'all', selected: parsed.all }, 'すべて満たす'), h('option', { value: 'any', selected: !parsed.all }, 'どれか満たす')));
        card.append(bar);
      }
      if (!parsed.clauses.length) card.append(h('div', { class: 'dim' }, '条件がありません。「+ 条件」で追加(' + (names.length ? '' : '先にゲーム内でシグナルリンクをつなぐ') + ')'));
    }
    card.append(h('div', { class: 'row' }, h('span', { class: 'dim' }, '成り立つ間 信号を'),
      h('select', { disabled: !admin, onchange: e => { r.cap = +e.target.value; dirty(); } }, CAPS.map((c, k) => h('option', { value: k - 1, selected: k - 1 === r.cap }, c))),
      h('span', { class: 'dim' }, '出力'),
      h('select', { disabled: !admin, onchange: e => { r.power = +e.target.value; dirty(); } }, [0, 1, 5, 10, 15].map(p => h('option', { value: p, selected: p === r.power }, '赤石 ' + p))),
      admin ? h('button', { class: 'small danger', onclick: () => { d.rules.splice(i, 1); dirty(); sigDetail(); } }, 'ルールを消す') : null));
    if (err) card.append(h('div', { class: 'err', style: 'color:var(--warn);font-size:12px' }, err));
    sigSide.append(card);
  });
  if (admin) sigSide.append(h('div', { class: 'row' },
    h('button', { onclick: () => { if (d.rules.length < 12) { d.rules.push({ expr: '', cap: -1, power: 0 }); dirty(); sigDetail(); } } }, '+ ルール'),
    h('button', { class: 'primary', onclick: () => saveSignalBlock(block) }, '保存')));
  else sigSide.append(h('div', { class: 'dim' }, '編集はアドミンだけができます'));
}
// conditions as buttons: the same form the game's screen writes
const COND_FIELDS = [['occupied', '在線'], ['passes', '通過まで'], ['departs', '出発まで'], ['aspect', '信号']];
const COND_OPS = [['<', 'より小さい'], ['>', 'より大きい'], ['==', 'と同じ']];
const COND_SECONDS = [0, 5, 10, 15, 20, 30, 45, 60, 90, 120, 180, 300];
function condField(c, field) {
  return { field, op: field === 3 ? 2 : c.op, value: field === 3 || field === 0 ? 0 : (c.field === 3 || c.field === 0 ? 30 : c.value), negate: false };
}
function condText(p) {
  return p.clauses.map(c => c.field === 0 ? (c.negate ? 'not ' : '') + c.alias + '.occupied'
    : c.alias + '.' + COND_FIELDS[c.field][0] + ' ' + COND_OPS[c.op][0] + ' ' + c.value).join(p.all ? ' and ' : ' or ');
}
function parseCond(expr) {
  const text = expr.trim();
  if (!text) return { all: true, clauses: [] };
  const hasOr = text.includes(' or '), hasAnd = text.includes(' and ');
  if ((hasOr && hasAnd) || text.includes('(')) return null;
  const clauses = [];
  for (const part of text.split(hasOr ? ' or ' : ' and ')) {
    let m = /^(not )?([^\s.()<>=!]+)\.occupied$/.exec(part.trim());
    if (m) { clauses.push({ alias: m[2], field: 0, op: 0, value: 0, negate: !!m[1] }); continue; }
    m = /^([^\s.()<>=!]+)\.(passes|departs|aspect) (<|>|==) (\d{1,4})$/.exec(part.trim());
    if (!m) return null;
    clauses.push({ alias: m[1], field: { passes: 1, departs: 2, aspect: 3 }[m[2]], op: ['<', '>', '=='].indexOf(m[3]), value: +m[4], negate: false });
  }
  return { all: !hasOr, clauses };
}
function liveFill(l) {
  const c = sigLive[l.alias];
  if (!c) return;
  const chips = readingChips(l);
  c.cells.replaceChildren(chips[0]);
  c.pass.textContent = chips[1] ? chips[1].textContent : '';
  c.dep.textContent = chips[2] ? chips[2].textContent : '';
}
async function saveSignalBlock(block) {
  const d = state.sig.draft;
  state.sig.dirty = false;
  await edit({ op: 'signalBlock', x: block.x, y: block.y, z: block.z, aliases: d.aliases, rules: d.rules }, '保存しました');
}
/** Every two seconds: the numbers move in place, so that what is being typed is not lost. */
async function sigRefresh() {
  try { state.ed = await api('editor'); } catch (e) { return; }
  if (!sigView) return;
  sigView.render();
  const block = sigSelected();
  const shape = JSON.stringify(sigBlocks().map(b => [blockKey(b), b.links.length, b.rules.length, b.power]));
  if (shape !== state.sig.shape || (!state.sig.dirty && block && JSON.stringify(block.rules) !== state.sig.rules)) {
    state.sig.shape = shape; state.sig.rules = block ? JSON.stringify(block.rules) : '';
    sigPanels();
  } else if (block) {
    block.links.forEach(liveFill);
    const badge = document.getElementById('sig-power');
    if (badge) { badge.textContent = '赤石 ' + block.power; badge.className = 'badge' + (block.power > 0 ? ' on' : ''); }
  }
}

// ---- shell ----

const PAGES = { map: ['配線図', mapPage, 'VISITOR'], diagram: ['路線図', diagramPage, 'VISITOR'], routes: ['ルート', routesPage, 'ADMIN'], timetable: ['ダイヤ', timetablePage, 'ADMIN'],
  duty: ['運用', dutyPage, 'ADMIN'], vehicles: ['車両', vehiclesPage, 'ADMIN'], signals: ['信号', signalsPage, 'BUILDER'], equipment: ['設備・メンバー', equipmentPage, 'BUILDER'] };
const SVG = 'http://www.w3.org/2000/svg';
// small line icons of the mod's own
const ICONS = { diagram: ['M3 12h18', 'M6 12a1.6 1.6 0 1 0 .01 0', 'M12 12a1.6 1.6 0 1 0 .01 0', 'M18 12a1.6 1.6 0 1 0 .01 0'], map: ['M3 6l6-2 6 2 6-2v14l-6 2-6-2-6 2z', 'M9 4v14', 'M15 6v14'], routes: ['M4 19c4 0 4-14 8-14s4 14 8 14', 'M4 19h.01', 'M20 19h.01'],
  timetable: ['M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18z', 'M12 7v5l3 2'], duty: ['M4 6h16v14H4z', 'M4 10h16', 'M8 3v4', 'M16 3v4'],
  vehicles: ['M6 4h12a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z', 'M4 11h16', 'M8 20l2-3', 'M16 20l-2-3'],
  signals: ['M9 3h6a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z', 'M12 7h.01', 'M12 10h.01', 'M12 13h.01', 'M12 17v4'],
  equipment: ['M14 7a4 4 0 0 0-5 5l-6 6 3 3 6-6a4 4 0 0 0 5-5l-3 2-2-2z'] };
function icon(name) {
  const svg = document.createElementNS(SVG, 'svg');
  svg.setAttribute('viewBox', '0 0 24 24');
  (ICONS[name] || []).forEach(d => { const p = document.createElementNS(SVG, 'path'); p.setAttribute('d', d); svg.append(p); });
  return svg;
}
const RANK = { VISITOR: 0, BUILDER: 1, ADMIN: 2 };
function show() {
  const allowed = Object.entries(PAGES).filter(([, p]) => RANK[state.me.role] >= RANK[p[2]]);
  if (!allowed.some(([k]) => k === state.tab)) state.tab = 'map';
  $('tabs').replaceChildren(...allowed.map(([key, p]) => h('button', { class: key === state.tab ? 'on' : '', title: p[0], onclick: () => { state.tab = key; state.draft = null; location.hash = key; reload(); } }, h('span', { class: 'pill' }, icon(key)), p[0])));
  $('title').textContent = PAGES[state.tab][0];
  $('account').replaceChildren(state.me.name
    ? h('span', { class: 'row' }, h('span', {}, state.me.name), h('span', { class: 'badge' }, { ADMIN: 'アドミン', BUILDER: 'ビルダー', VISITOR: 'ビジター' }[state.me.role]),
      h('button', { class: 'small', onclick: async () => { await api('logout', {}); state.ed = null; await start(); } }, 'ログアウト'))
    : h('button', { class: 'primary', onclick: loginDialog }, 'ログイン'));
  const view = $('view');
  view.replaceChildren();
  passengerView = null; boardBox = null; trainBox = null; sigView = null; sigList = null; sigSide = null; state.sig.shape = '';
  PAGES[state.tab][1](view);
}
async function reload() {
  try {
    if (state.tab !== 'map' && state.tab !== 'diagram' && RANK[state.me.role] > 0) state.ed = await api('editor');
    else await loadMap();
  } catch (e) {
    toast(ERRORS[e.message] || 'サーバーに接続できません', true);
  }
  show();
}
function loginDialog() {
  const name = h('input', { placeholder: 'ユーザー名(Minecraftの名前)', autocomplete: 'username' });
  const code = h('input', { placeholder: 'ワンタイムコード', autocomplete: 'one-time-code', maxLength: 11, style: 'text-transform:uppercase;letter-spacing:3px' });
  const dialog = h('div', { class: 'modal', onclick: e => { if (e.target === dialog) dialog.remove(); } },
    h('form', { class: 'card', onsubmit: async e => { e.preventDefault(); if (await login(name.value, code.value)) dialog.remove(); } },
      h('h2', {}, 'ログイン'), h('div', { class: 'dim' }, 'ゲーム内のチャットで /rail web と入力すると、コードが表示されます(5分間有効)。'),
      name, code, h('button', { class: 'primary' }, 'ログイン')));
  document.body.append(dialog);
  name.focus();
}
async function login(name, code) {
  try {
    await api('login', { name, code });
    await start();
    toast('ログインしました');
    return true;
  } catch (e) {
    toast(ERRORS[e.message] || e.message, true);
    return false;
  }
}
async function start() {
  state.me = await api('me');
  await reload();
  if (!state.me.name && !state.me.publicMap) loginDialog();
}
(async () => {
  // a link from the game logs in directly: #login=name:code (kept out of server logs)
  const m = /^#login=([^:]+):([A-Za-z0-9-]+)$/.exec(location.hash);
  const page = location.hash.slice(1);
  if (m) {
    history.replaceState(null, '', location.pathname);
    // a link never replaces an existing login: nobody can be switched into another account by a link
    try {
      if (!(await api("me")).name) await api("login", { name: decodeURIComponent(m[1]), code: m[2] });
    } catch (e) { toast(ERRORS[e.message] || e.message, true); }
  } else if (page.startsWith("vehicles/")) {
    // a link to one vehicle
    state.tab = "vehicles";
    state.buildPick = decodeURIComponent(page.slice(9));
  } else if (PAGES[page]) state.tab = page;
  await start();
  setInterval(async () => {
    if (state.tab === 'map') { try { await loadMap(); } catch (e) { /* the game may be closed */ } }
    else if (state.tab === 'signals') await sigRefresh();
  }, 2000);
  const animate = () => { if (state.tab === 'map' && passengerView) passengerView.render(); requestAnimationFrame(animate); };
  animate();
  setInterval(() => {
    if (state.map) { state.map.now += 1; $('clock').textContent = hhmmss(state.map.now); }
  }, 1000);
})();
