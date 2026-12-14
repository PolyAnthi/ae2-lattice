'use strict';

const $ = id => document.getElementById(id);
const svgNS = 'http://www.w3.org/2000/svg';
const phases = {
  CRAFTING: 'In machine', QUEUED: 'Queued', SCHEDULED: 'To do',
  AVAILABLE: 'Ready', STALLED: 'Problem', DONE: 'Done'
};
const machineStates = {
  WORKING: 'Working', WAITING: 'Waiting', IDLE: 'Idle', SUSPENDED: 'Switched off',
  NO_FUEL: 'No fuel', OUTPUT_FULL: 'Output full', INPUT_FULL: 'Input full',
  UNLOADED: 'Unloaded', UNKNOWN: 'Status unknown'
};
const messages = {
  closed: ['Open Crafting Status', 'Open an AE2 crafting CPU or the Crafting Status screen in Minecraft. Keep it open to see live updates here.'],
  waiting: ['Waiting for crafting data', 'Keep Crafting Status open and Minecraft running. Check that the game is unpaused.'],
  idle: ['CPU idle', 'This crafting CPU has no active job. Select a busy CPU in Minecraft to follow its progress.'],
  unselected: ['No CPU selected', 'Select a crafting CPU in Minecraft to start monitoring it.'],
  blocked: ['Can’t store contents', 'ME storage cannot accept the remaining items or fluids. Open Grid in Minecraft to check storage capacity and filters.'],
  unsupported: ['Item counts unavailable', 'This AE2 build does not expose its grid. Try Tree in Minecraft if the server has Lattice.'],
  error: ['Couldn’t read crafting data', 'Reopen Crafting Status in Minecraft. Check the client log if this continues.'],
  expired: ['Open a new private link', 'Click Web in Minecraft to open this monitor, or Ctrl-click Web to copy the current link.'],
  offline: ['Monitor offline', 'Check that Minecraft is running. Click Web in Crafting Status to start another session.']
};

function element(tag, text, className) {
  const el = document.createElement(tag);
  if (text != null) el.textContent = text;
  if (className) el.className = className;
  return el;
}
function icon(name) {
  const svg = document.createElementNS(svgNS, 'svg');
  const use = document.createElementNS(svgNS, 'use');
  use.setAttribute('href', '#' + name);
  svg.append(use);
  return svg;
}
function percent(value) {
  return Math.round(Math.max(0, Math.min(1, value)) * 1000) / 10 + '%';
}
function duration(seconds) {
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  return (hours ? hours + 'h ' : '') + (hours || minutes ? minutes + 'm ' : '') + seconds % 60 + 's';
}
function label(output) {
  return output.amount + ' × ' + output.name;
}

let page, jobKey, view = 'tree', selected, filter = '', detailKey;
let items = new Map(), matches = [], matchIndex = -1;
const canvas = $('canvas');
const cards = new Map(), rows = new Map();
const table = document.querySelector('tbody');

function updateCpus(cpus) {
  $('processors').hidden = !cpus?.length;
  if (!cpus?.length) {
    $('processors').open = false;
    $('cpu-list').replaceChildren();
    $('cpu-name').textContent = '';
    return;
  }
  $('cpu-name').textContent = cpus.find(cpu => cpu.selected)?.name || 'Crafting CPUs';
  $('cpu-list').replaceChildren(...cpus.map(cpu => {
    const row = element('div', null, 'processor' + (cpu.selected ? ' selected' : ''));
    const title = element('div');
    const status = cpu.progress == null ? (cpu.output ? 'Active' : 'Idle') : percent(cpu.progress);
    title.append(element('b', cpu.name), element('span', status));
    row.append(title);
    if (cpu.output) row.append(element('small', label(cpu.output)));
    return row;
  }));
}
document.addEventListener('click', e => {
  if (!$('processors').contains(e.target)) $('processors').open = false;
});

function update(next) {
  const graph = next.state === 'tree';
  const active = graph || next.state === 'grid';
  const live = active || ['complete', 'cancelled', 'idle', 'blocked', 'unselected'].includes(next.state);
  $('connection').classList.toggle('live', live);
  $('connection').textContent = live ? 'Live' : ['expired', 'offline'].includes(next.state) ? 'Offline' : 'Waiting';
  $('empty').hidden = active;
  for (const id of ['workspace', 'job', 'filters']) $(id).hidden = !active;
  updateCpus(next.cpus);
  const key = [next.state, next.cpu, next.job].join('/');
  const changed = jobKey !== key;
  const rebuild = changed || next.structure !== page?.structure ||
    (graph && (next.nodes.length !== items.size || next.nodes.some(n => !items.has(n.id))));
  page = next;
  jobKey = key;
  if (changed) {
    selected = detailKey = null;
    $('query').value = filter = '';
    matchIndex = -1;
    $('list').scrollTop = 0;
    view = graph ? 'tree' : 'list';
    clearViews();
    $('detail').replaceChildren();
    $('selected-name').textContent = '';
    $('output').textContent = $('output').title = '';
    $('quantity').textContent = $('steps').textContent = $('elapsed').textContent = '';
  }
  items = new Map((next.nodes || []).map(node => [node.id, node]));
  if (!active) {
    const finished = next.state === 'complete' || next.state === 'cancelled';
    const [title, hint] = finished
      ? [next.state === 'complete' ? 'Job complete' : 'Job cancelled',
         label(next.output) + (next.state === 'cancelled' ? ' · ' + next.remaining + ' remaining' : '') +
         ' · ' + duration(next.elapsed) + ' · ' + next.steps + ' steps · ' + next.machines + ' machines']
      : messages[next.state];
    $('message').textContent = title;
    $('hint').textContent = hint;
    return;
  }
  $('message').textContent = $('hint').textContent = '';
  $('output').textContent = $('output').title = next.output?.name || 'Crafting status';
  $('quantity').textContent = next.output ? next.output.amount + ' requested' +
    (next.remaining != null ? ' · ' + next.remaining + ' remaining' : '') : '';
  const count = graph ? next.nodes.filter(n => n.inputs).length : next.nodes.length;
  const unit = graph ? (count === 1 ? 'step' : 'steps') : (count === 1 ? 'entry' : 'entries');
  $('steps').replaceChildren(icon(graph ? 'recipe' : 'rows'), count + ' ' + unit);
  $('elapsed').replaceChildren(icon('clock'), duration(next.elapsed));
  $('paused').hidden = !next.suspended;
  $('completion').hidden = next.progress == null;
  if (next.progress != null) {
    $('percent').textContent = percent(next.progress);
    $('completion').querySelector('progress').value = next.progress;
  }
  $('views').hidden = !graph;
  $('source').hidden = graph;
  $('machine-heading').hidden = !graph;
  if (!items.has(selected)) selected = null;
  if (rebuild) {
    clearViews();
    autoFit = true;
  }
  render();
}

function clearViews() {
  cards.clear();
  rows.clear();
  matches = [];
  parents.clear();
  $('cards').replaceChildren();
  $('edges').replaceChildren();
  table.replaceChildren();
}
function render() {
  const graph = view === 'tree';
  $('show-tree').setAttribute('aria-pressed', graph);
  $('show-list').setAttribute('aria-pressed', !graph);
  canvas.hidden = $('zoom').hidden = !graph;
  $('list').hidden = graph;
  if (graph) {
    if (!cards.size) buildGraph();
    for (const node of items.values()) updateCard(node);
  } else {
    updateRows();
  }
  updateInspector();
  filterItems();
  if (graph && autoFit) fit();
}

const W = 268, H = 96, spacingX = 358, spacingY = 132;
const parents = new Map();
const x = node => node.x * spacingX;
const y = node => node.y * spacingY;
let bounds, zoom = 1, left = 0, topY = 0, autoFit = true;
function buildGraph() {
  bounds = { left: Infinity, right: -Infinity, top: Infinity, bottom: -Infinity };
  const fragment = document.createDocumentFragment();
  const columns = new Map();
  for (const node of items.values()) {
    if (!columns.has(node.x)) columns.set(node.x, []);
    columns.get(node.x).push(y(node));
    const card = $('card').content.firstElementChild.cloneNode(true);
    card.dataset.id = node.id;
    card.dataset.root = !!node.root;
    card.style.left = x(node) + 'px';
    card.style.top = y(node) + 'px';
    card.querySelector('use').setAttribute('href', node.inputs ? '#recipe' : '#cube');
    card.querySelector('strong').textContent = node.name;
    card.title = node.name;
    fragment.append(card);
    cards.set(node.id, card);
    parents.set(node.id, []);
    bounds.left = Math.min(bounds.left, x(node));
    bounds.right = Math.max(bounds.right, x(node) + W);
    bounds.top = Math.min(bounds.top, y(node));
    bounds.bottom = Math.max(bounds.bottom, y(node) + H);
  }
  $('cards').append(fragment);
  for (const edge of page.edges) parents.get(edge.to).push(edge);
  for (const group of parents.values()) group.sort((a, b) => items.get(a.from).y - items.get(b.from).y);
  for (const edge of page.edges) {
    const from = items.get(edge.from), to = items.get(edge.to);
    const siblings = parents.get(edge.to);
    const x1 = x(from) + W, y1 = y(from) + H / 2;
    const x2 = x(to), y2 = y(to) + 12 + (H - 24) * (siblings.indexOf(edge) + 1) / (siblings.length + 1);
    const path = document.createElementNS(svgNS, 'path');
    const title = document.createElementNS(svgNS, 'title');
    path.append(title);
    let d = 'M' + x1 + ' ' + y1;
    if (from.x === to.x) {
      // Recycled ingredients can connect two recipes within one column.
      d += ` C${x1 + 50} ${y1} ${x1 + 50} ${y2} ${x1} ${y2}`;
    } else {
      // Cross intervening columns horizontally through the nearest free gap between cards.
      let px = x1, py = y1;
      for (let column = from.x + 1; column < to.x; column++) {
        const cx = column * spacingX;
        let cy = y1 + (y2 - y1) * (column - from.x) / (to.x - from.x);
        const obstacle = columns.get(column)?.find(top => cy > top - 12 && cy < top + H + 12);
        if (obstacle != null) cy = cy < obstacle + H / 2 ? obstacle - 12 : obstacle + H + 12;
        d += ` C${px + 46} ${py} ${cx - 46} ${cy} ${cx} ${cy} H${cx + W}`;
        px = cx + W;
        py = cy;
      }
      d += ` C${px + 46} ${py} ${x2 - 46} ${y2} ${x2} ${y2}`;
    }
    path.setAttribute('d', d);
    $('edges').append(path);
  }
}

function machineSummary(node) {
  const list = node.machines || [];
  const machine = list.find(m => m.reason) || list.find(m => m.progress != null) || list[0];
  if (machine) return [machine.name + (list.length > 1 ? ' +' + (list.length - 1) : ''), machine.progress];
  if (node.missing?.length) return ['Waiting on ' + node.missing.length + (node.missing.length === 1 ? ' ingredient' : ' ingredients')];
  return [node.inputs ? 'Machine not reported' : ''];
}
function updateCard(node) {
  const card = cards.get(node.id);
  card.dataset.status = node.status;
  const amount = node.status === 'AVAILABLE' ? node.stored : node.active || node.pending;
  const phase = phases[node.status] + (amount && node.status !== 'STALLED' ? ' · ' + amount : '');
  card.querySelector('.phase').textContent = phase;
  const [machine, progress] = machineSummary(node);
  const bar = card.querySelector('progress');
  card.querySelector('.destination').hidden = !machine;
  card.querySelector('.destination span').textContent = machine;
  card.querySelector('.destination b').textContent = progress == null ? '' : percent(progress);
  bar.hidden = progress == null;
  if (progress != null) bar.value = progress;
}

function updateRows() {
  for (const [id, row] of rows) {
    if (!items.has(id)) {
      row.remove();
      rows.delete(id);
    }
  }
  let position = table.firstElementChild;
  for (const node of items.values()) {
    let row = rows.get(node.id);
    if (!row) {
      row = element('tr');
      row.dataset.id = node.id;
      const button = element('button');
      button.append(icon(node.inputs ? 'recipe' : 'cube'), element('span', node.name));
      row.insertCell().append(button);
      row.insertCell().append(element('span', null, 'phase'));
      for (let i = 0; i < 3; i++) row.insertCell();
      if (page.state === 'tree') row.insertCell();
      rows.set(node.id, row);
    }
    if (row !== position) table.insertBefore(row, position);
    position = row.nextElementSibling;
    row.dataset.status = node.status;
    row.querySelector('button span').textContent = node.name;
    row.querySelector('.phase').textContent = phases[node.status];
    row.cells[2].textContent = node.stored || '—';
    row.cells[3].textContent = node.active || '—';
    row.cells[4].textContent = node.pending || '—';
    if (row.cells[5]) row.cells[5].textContent = machineSummary(node)[0] || '—';
  }
}

function select(id) {
  selected = id;
  updateInspector();
  filterItems();
}
function updateInspector() {
  const node = items.get(selected);
  $('inspector').hidden = !node;
  const key = JSON.stringify(node);
  if (key === detailKey) return;
  detailKey = key;
  const body = $('detail');
  body.replaceChildren();
  if (!node) return;
  if (body.dataset.id !== selected) $('inspector').scrollTop = 0;
  body.dataset.id = selected;
  body.dataset.status = node.status;
  $('selected-name').textContent = node.name;
  body.append(element('span', phases[node.status], 'phase'));
  function section(title) {
    const group = element('section');
    group.append(element('h3', title));
    body.append(group);
    return group;
  }
  function metric(group, name, amount) {
    const row = element('div', null, 'metric');
    row.append(element('span', name), element('b', amount));
    group.append(row);
  }
  const counts = section('Current counts');
  metric(counts, 'Ready in CPU', node.stored || '0');
  metric(counts, 'In machine', node.active || '0');
  metric(counts, 'To do', node.pending || '0');
  if (node.servedBy) counts.append(element('p', 'AE2 serves ' + node.servedBy + ' first.'));
  if (node.inputs) {
    const machines = section('Machines');
    if (!node.machines?.length) machines.append(element('p', 'No machine reported for this step.'));
    for (const m of node.machines || []) {
      const box = element('div', null, 'machine');
      const other = m.target === 'OTHER' ? ' · ' + (m.busy || 'Another recipe') : '';
      box.append(element('b', m.name), element('p', machineStates[m.state] + other +
        (m.progress == null ? '' : ' · ' + percent(m.progress))));
      if (m.reason) box.append(element('p', m.reason));
      if (m.progress != null) {
        const bar = element('progress');
        bar.value = m.progress;
        bar.setAttribute('aria-label', m.name);
        box.append(bar);
      }
      box.append(element('small', m.location));
      machines.append(box);
    }
    for (const [title, stacks] of [['Missing for next craft', node.missing],
        ['Inputs per craft', node.inputs], ['Outputs per craft', node.outputs]]) {
      if (!stacks?.length) continue;
      const group = section(title);
      for (const stack of stacks) metric(group, stack.name, stack.amount);
    }
  }
}
// Status and text filters dim the tree so matching steps keep their context.
for (const [status, name] of [['', 'All'], ...Object.entries(phases)]) {
  const button = element('button', name);
  button.append(element('b'));
  if (status) button.dataset.status = status;
  button.onclick = () => {
    filter = filter === status ? '' : status;
    matchIndex = -1;
    select(null);
  };
  $('filters').append(button);
}
function filterItems() {
  const query = $('query').value.trim().toLowerCase();
  const counts = {};
  const branch = new Set();
  if (selected && view === 'tree') {
    branch.add(selected);
    for (const id of branch) for (const edge of parents.get(id)) branch.add(edge.from);
  }
  matches = [];
  for (const node of items.values()) {
    counts[node.status] = (counts[node.status] || 0) + 1;
    const pass = (!filter || node.status === filter) && (!query || node.name.toLowerCase().includes(query)
      || node.machines?.some(m => m.name.toLowerCase().includes(query)));
    if (pass) matches.push(node.id);
    if (view === 'tree') {
      const card = cards.get(node.id);
      card.classList.toggle('dim', !pass || (branch.size && !branch.has(node.id)));
      card.setAttribute('aria-pressed', node.id === selected);
    } else {
      const row = rows.get(node.id);
      row.hidden = !pass;
      row.classList.toggle('selected', node.id === selected);
    }
  }
  if (view === 'tree') {
    const paths = $('edges').children;
    page.edges.forEach((edge, i) => {
      const path = paths[i];
      path.classList.toggle('highlight', branch.has(edge.to));
      path.classList.toggle('dim', branch.size > 0 && !branch.has(edge.to));
      path.firstChild.textContent = edge.name + ' · ' + edge.amount + ' per craft · ' + edge.needed + ' still needed';
    });
  }
  for (const button of $('filters').children) {
    const status = button.dataset.status || '';
    const count = status ? counts[status] || 0 : items.size;
    button.hidden = !count && status !== filter;
    button.setAttribute('aria-pressed', status === filter);
    button.querySelector('b').textContent = count;
  }
  $('matches').textContent = query ? matches.length + ' found' : '';
  $('no-results').hidden = !!matches.length;
}
function center(id) {
  const node = items.get(id);
  if (!node) return;
  if (view === 'tree') {
    autoFit = false;
    zoom = Math.max(1, zoom);
    left = canvas.clientWidth / 2 - (x(node) + W / 2) * zoom;
    topY = canvas.clientHeight / 2 - (y(node) + H / 2) * zoom;
    transform();
  } else {
    rows.get(id).scrollIntoView({block: 'center'});
  }
}
$('query').oninput = () => {
  matchIndex = -1;
  select(null);
};
$('query').onkeydown = e => {
  if (e.key === 'Enter' && matches.length) {
    matchIndex = (matchIndex + 1) % matches.length;
    select(matches[matchIndex]);
    center(selected);
  }
};
$('show-tree').onclick = () => { view = 'tree'; render(); };
$('show-list').onclick = () => { view = 'list'; render(); };
table.onclick = e => {
  const row = e.target.closest('tr');
  if (row) select(row.dataset.id);
};
$('dismiss').onclick = () => select(null);

function transform() {
  $('world').style.transform = 'translate(' + left + 'px,' + topY + 'px) scale(' + zoom + ')';
  $('scale').textContent = Math.round(zoom * 100) + '%';
  canvas.style.backgroundPosition = left + 'px ' + topY + 'px';
}
function fit() {
  if (!canvas.clientWidth || !cards.size) return;
  autoFit = true;
  const width = bounds.right - bounds.left, height = bounds.bottom - bounds.top;
  zoom = Math.min(1.15, Math.max(20, canvas.clientWidth - 60) / width,
      Math.max(20, canvas.clientHeight - 155) / height);
  left = (canvas.clientWidth - width * zoom) / 2 - bounds.left * zoom;
  topY = (canvas.clientHeight - height * zoom) / 2 - bounds.top * zoom;
  transform();
}
function zoomAt(value, px = canvas.clientWidth / 2, py = canvas.clientHeight / 2) {
  autoFit = false;
  const next = Math.min(2.8, Math.max(Math.min(zoom, .05), value));
  left = px - (px - left) * next / zoom;
  topY = py - (py - topY) * next / zoom;
  zoom = next;
  transform();
}
$('fit-view').onclick = fit;
$('out').onclick = () => zoomAt(zoom / 1.25);
$('in').onclick = () => zoomAt(zoom * 1.25);
$('scale').onclick = () => zoomAt(1);
new ResizeObserver(() => { if (autoFit) fit(); }).observe(canvas);
canvas.addEventListener('wheel', e => {
  e.preventDefault();
  const rect = canvas.getBoundingClientRect();
  zoomAt(zoom * (e.deltaY > 0 ? 1 / 1.14 : 1.14), e.clientX - rect.left, e.clientY - rect.top);
}, {passive: false});
let drag;
canvas.onpointerdown = e => {
  if (e.button !== 0 || !e.isPrimary) return;
  canvas.setPointerCapture(e.pointerId);
  drag = {x: e.clientX, y: e.clientY, left, topY, id: e.target.closest('.node')?.dataset.id};
};
canvas.onpointermove = e => {
  if (!drag || !e.isPrimary) return;
  const dx = e.clientX - drag.x, dy = e.clientY - drag.y;
  if (!drag.moved && Math.hypot(dx, dy) < 4) return;
  drag.moved = true;
  autoFit = false;
  canvas.classList.add('dragging');
  left = drag.left + dx;
  topY = drag.topY + dy;
  transform();
};
canvas.onpointerup = e => {
  if (e.isPrimary && drag && !drag.moved) select(drag.id);
};
canvas.onlostpointercapture = () => {
  drag = null;
  canvas.classList.remove('dragging');
};
canvas.onclick = e => {
  if (e.detail === 0) select(e.target.closest('.node')?.dataset.id);
};
document.addEventListener('keydown', e => {
  if (e.key === 'Escape') {
    if ($('processors').open) $('processors').open = false;
    else if (!$('inspector').hidden) select(null);
  }
  if ($('workspace').hidden || e.target === $('query') || e.altKey || e.ctrlKey || e.metaKey) return;
  if (e.key === 'f' || e.key === 'F') fit();
  if (e.key === '/') {
    e.preventDefault();
    $('query').focus();
  }
});

const token = location.hash.slice(1);
window.addEventListener('hashchange', () => location.reload());
async function poll() {
  if (!token) return update({state: 'expired'});
  let response, next;
  try {
    response = await fetch('/api/status', {
      headers: {Authorization: 'Bearer ' + token}, cache: 'no-store', redirect: 'error',
      signal: AbortSignal.timeout(5000)
    });
    if (response.status === 403) return update({state: 'expired'});
    if (!response.ok) throw new Error('Monitor unavailable');
    next = await response.json();
  } catch {
    next = {state: 'offline'};
  }
  update(next);
  setTimeout(poll, next.state === 'offline' ? 5000 : 1000);
}
poll();
