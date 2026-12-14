'use strict';

const $ = id => document.getElementById(id);
const svgNS = 'http://www.w3.org/2000/svg';
const phases = {
  CRAFTING: 'In machine', QUEUED: 'Queued', SCHEDULED: 'To do',
  AVAILABLE: 'Ready in CPU', STALLED: 'Machine problem', DONE: 'Done'
};
const machineStates = {
  WORKING: 'Working', WAITING: 'Waiting', IDLE: 'Idle', SUSPENDED: 'Switched off',
  NO_FUEL: 'No fuel', OUTPUT_FULL: 'Output full', INPUT_FULL: 'Input full',
  UNLOADED: 'Unloaded', UNKNOWN: 'Status unknown'
};
const messages = {
  closed: ['Open Crafting Status', 'Open an AE2 crafting CPU or the Crafting Status screen in Minecraft. Keep it open to see live updates here.'],
  waiting: ['Waiting for crafting data', 'Keep Crafting Status open and Minecraft running. Check that the game is unpaused.'],
  idle: ['CPU idle', 'This crafting CPU has no active job.'],
  unselected: ['No CPU selected', 'Select a crafting CPU to start monitoring it.'],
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
function sprite(data, img = element('img', null, 'sprite')) {
  img.alt = '';
  const png = page.sprites?.[data?.icon];
  if (png) {
    const src = 'data:image/png;base64,' + png;
    if (img.getAttribute('src') !== src) img.src = src;
  } else img.removeAttribute('src');
  return img;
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

const themes = ['CLASSIC', 'DRACULA', 'NORD'];
let theme, gameTheme;
function setTheme(name) {
  theme = name;
  document.documentElement.dataset.theme = name;
  $('theme').textContent = name[0] + name.slice(1).toLowerCase();
}
$('theme').onclick = () => setTheme(themes[(themes.indexOf(theme) + 1) % themes.length]);

function showCpus(open) {
  $('processors').classList.toggle('open', open);
  $('toggle-cpus').setAttribute('aria-expanded', open);
}
$('toggle-cpus').onclick = () => showCpus(!$('processors').classList.contains('open'));
document.addEventListener('click', e => {
  if (!e.target.closest('#processors, #toggle-cpus')) showCpus(false);
});
let switching;
async function selectCpu(serial) {
  if (!page.session || (serial === page.cpu && !switching)) return;
  const request = {session: page.session, serial, until: Date.now() + 8000};
  switching = request;
  updateCpus(page.cpus);
  showCpus(false);
  try {
    const response = await fetch('/api/cpu/' + request.session + '/' + serial, {
      method: 'POST', headers: {Authorization: 'Bearer ' + token}, redirect: 'error',
      signal: AbortSignal.timeout(5000)
    });
    if (!response.ok) throw new Error();
  } catch {
    if (switching === request) request.until = 0;
  }
}
function updateCpus(cpus) {
  $('processors').hidden = $('toggle-cpus').hidden = !cpus?.length;
  const list = $('cpu-list');
  if (switching && (switching.session !== page.session || switching.serial === page.cpu)) switching = null;
  if (!cpus?.length) {
    showCpus(false);
    list.replaceChildren();
    return;
  }
  const selectable = !!page.session;
  const hint = page.mirror ? 'Switches CPU in Minecraft too. Keep Crafting Status open.' :
    selectable ? 'Select a CPU to monitor it here.' : 'Select a CPU in Minecraft. Keep Crafting Status open.';
  $('cpu-help').textContent = !switching ? (selectable && !page.mirror && cpus.length === 1 ? 'Background monitoring on' : hint)
    : Date.now() < switching.until ? 'Switching CPU…' : 'Could not switch CPU. Try again.';
  // Keep the same buttons between polls so refreshes preserve keyboard focus and clicks.
  cpus.forEach((cpu, index) => {
    const tag = selectable ? 'button' : 'div';
    let row = list.children[index];
    if (!row || row.localName !== tag || row.dataset.serial !== String(cpu.serial)) {
      const replacement = element(tag, null, 'processor');
      replacement.dataset.serial = cpu.serial;
      if (selectable) replacement.onclick = () => selectCpu(cpu.serial);
      if (row) row.replaceWith(replacement);
      else list.append(replacement);
      row = replacement;
    }
    row.classList.toggle('selected', cpu.selected);
    if (selectable) {
      row.setAttribute('aria-pressed', cpu.selected);
      row.setAttribute('aria-busy', switching?.serial === cpu.serial && Date.now() < switching.until);
    }
    const info = element('div');
    row.replaceChildren(element('strong', cpu.name), info);
    const storage = (cpu.storage || 'Idle') + (cpu.coProcessors ? ' · ' + cpu.coProcessors + ' co-processors' : '');
    row.title = cpu.name + '\n' + storage + (cpu.output ? '\n' + label(cpu.output) : '') +
      '\n' + hint;
    if (cpu.output) {
      info.append(sprite(cpu.output), cpu.output.amount + '×');
      if (cpu.progress != null) {
        info.append(element('b', percent(cpu.progress)));
        const bar = element('progress');
        bar.value = cpu.progress;
        bar.setAttribute('aria-label', cpu.name);
        row.append(bar);
      }
    } else {
      info.append(element('i'), cpu.storage || 'Idle');
      if (cpu.coProcessors) info.append(element('b', '+' + cpu.coProcessors));
    }
  });
  while (list.children.length > cpus.length) list.lastElementChild.remove();
}

function update(next) {
  const graph = next.state === 'tree';
  const active = graph || next.state === 'grid';
  const key = [next.session, next.state, next.cpu, next.job].join('/');
  const changed = jobKey !== key;
  const rebuild = changed || next.structure !== page?.structure ||
    (graph && (next.nodes.length !== items.size || next.nodes.some(n => !items.has(n.id))));
  if (themes.includes(next.theme) && next.theme !== gameTheme) {
    gameTheme = next.theme;
    setTheme(gameTheme);
  }
  else if (!theme) setTheme('CLASSIC');
  page = next;
  jobKey = key;
  updateCpus(next.cpus);
  $('empty').hidden = active;
  $('workspace').hidden = document.querySelector('footer').hidden = document.querySelector('.search').hidden = !active;
  $('source').hidden = next.state !== 'grid';
  $('machine-heading').hidden = !graph;
  if (changed) {
    selected = detailKey = null;
    $('query').value = filter = '';
    matchIndex = -1;
    $('list').scrollTop = 0;
    view = graph ? 'tree' : 'list';
    $('detail').replaceChildren();
    $('selected-name').textContent = '';
    sprite(null, document.querySelector('#inspector .sprite'));
  }
  if (rebuild) {
    if (selected?.startsWith('i')) selected = null;
    clearViews();
    autoFit = true;
  }
  items = new Map((next.nodes || []).map(node => [node.id, node]));
  $('state').textContent = active ? ' · ' + (next.suspended ? 'suspended ' : 'running ') + duration(next.elapsed) : '';
  $('output').hidden = !active || (!next.output && next.progress == null);
  $('output').title = active && next.output ? label(next.output) : '';
  sprite(active && next.output, $('output').querySelector('img'));
  $('quantity').textContent = active && next.output ? next.output.amount + '×' : '';
  $('output-name').textContent = active ? next.output?.name || '' : '';
  $('percent').textContent = active && next.progress != null ? percent(next.progress) : '';
  if (!active) {
    for (const id of ['zoom', 'fit-view', 'show-tree', 'show-list']) $(id).hidden = true;
    const finished = next.state === 'complete' || next.state === 'cancelled';
    const [title, hint] = finished
      ? [next.state === 'complete' ? 'Job complete' : 'Job cancelled',
         label(next.output) + (next.state === 'cancelled' ? ' · ' + next.remaining + ' remaining' : '') +
         ' · ' + duration(next.elapsed) + ' · ' + next.steps + ' steps · ' + next.machines + ' machines']
      : messages[next.state];
    $('message').textContent = title;
    $('hint').textContent = hint;
    if (next.state === 'idle' || next.state === 'unselected') {
      if (!next.session) $('hint').textContent += ' Choose a CPU in Minecraft.';
      else if (next.cpus.length > 1) $('hint').textContent += ' Choose another CPU in the CPU panel.';
    }
    return;
  }
  $('message').textContent = $('hint').textContent = '';
  if (!items.has(selected)) selected = null;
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
  $('show-tree').hidden = graph || page.state !== 'tree';
  $('show-list').hidden = $('fit-view').hidden = !graph;
  $('help').textContent = graph ? 'Click recipe · Drag · Scroll' : 'Click an item for details';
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


const W = 256, H = 64, extraH = 51, spacingX = 366, spacingY = 120;
const parents = new Map();
const x = node => Math.round(node.x * spacingX);
const y = node => Math.round(node.y * spacingY);
const height = node => H + (node.byproducts?.length || 0) * extraH;
let bounds, zoom = 1, left = 0, topY = 0, autoFit = true;
function buildGraph() {
  bounds = { left: Infinity, right: -Infinity, top: Infinity, bottom: -Infinity };
  const fragment = document.createDocumentFragment();
  const columns = new Map(), exits = new Map();
  for (const node of items.values()) {
    if (!columns.has(node.x)) columns.set(node.x, []);
    columns.get(node.x).push(node);
    const card = $('card').content.firstElementChild.cloneNode(true);
    card.dataset.id = node.id;
    card.dataset.root = !!node.root;
    card.style.left = x(node) + 'px';
    card.style.top = y(node) + 'px';
    for (let i = 0; i < (node.byproducts?.length || 0); i++) {
      card.querySelector('.destination').before(card.firstElementChild.cloneNode(true));
    }
    fragment.append(card);
    cards.set(node.id, card);
    parents.set(node.id, []);
    bounds.left = Math.min(bounds.left, x(node));
    bounds.right = Math.max(bounds.right, x(node) + W);
    bounds.top = Math.min(bounds.top, y(node));
    bounds.bottom = Math.max(bounds.bottom, y(node) + height(node) + 28);
  }
  $('cards').append(fragment);
  for (const edge of page.edges) {
    parents.get(edge.to).push(edge);
    const port = edge.from + '/' + (edge.row || 0);
    if (!exits.has(port)) exits.set(port, []);
    exits.get(port).push(edge);
  }
  for (const group of parents.values()) group.sort((a, b) => items.get(a.from).y - items.get(b.from).y);
  for (const group of exits.values()) group.sort((a, b) => items.get(a.to).y - items.get(b.to).y);
  for (const edge of page.edges) {
    const from = items.get(edge.from), to = items.get(edge.to);
    const row = edge.row || 0;
    const outputs = exits.get(edge.from + '/' + row), inputs = parents.get(edge.to);
    const startY = y(from) + (row ? H + (row - 1) * extraH : 0);
    const y1 = startY + Math.round((row ? extraH : H) * (outputs.indexOf(edge) + 1) / (outputs.length + 1));
    const y2 = y(to) + Math.round(height(to) * (inputs.indexOf(edge) + 1) / (inputs.length + 1));
    const x1 = x(from) + W, x2 = x(to);
    const lane = 16 + (inputs.indexOf(edge) % 7) * 6;
    let d = 'M' + x1 + ' ' + y1;
    // Route long connections through free rows, keeping the right-angled turns in the gutters.
    let lineY = y1;
    for (let column = from.x + 1; column < to.x; column++) {
      const obstacle = columns.get(column)?.find(n => lineY > y(n) - 10 && lineY < y(n) + height(n) + 38);
      if (!obstacle) continue;
      lineY = lineY < y(obstacle) + height(obstacle) / 2 ? y(obstacle) - 10 : y(obstacle) + height(obstacle) + 38;
      d += ' H' + (column * spacingX - lane) + ' V' + lineY;
    }
    d += from.x === to.x ? ' H' + (x1 + lane) + ' V' + y2 + ' H' + x1
      : ' H' + (x2 - lane) + ' V' + y2 + ' H' + x2;
    const path = document.createElementNS(svgNS, 'path');
    path.append(document.createElementNS(svgNS, 'title'));
    path.setAttribute('d', d);
    const caption = document.createElementNS(svgNS, 'text');
    caption.setAttribute('x', x1 + 6);
    caption.setAttribute('y', y1 - 5);
    caption.dataset.room = from.x === to.x || outputs.length > 3 ? 0 : spacingX - W - lane - 9;
    const group = document.createElementNS(svgNS, 'g');
    group.append(path, caption);
    $('edges').append(group);
  }
}

function machineSummary(node) {
  const machines = node.machines || [];
  // TreeModel puts the primary first, even when it has no timer or a secondary has a fault.
  const machine = machines[0];
  if (machine) {
    const status = machine.progress != null ? percent(machine.progress) :
      machine.chipStatus ?? machineStates[machine.state].toLowerCase();
    return {name: machine.name, machine, status, more: machines.length > 1 ? '+' + (machines.length - 1) : ''};
  }
  if (!node.inputs || !node.pending || node.active) return {};
  const n = node.missing?.length;
  return {name: n ? 'Waiting on ' + n + (n === 1 ? ' ingredient' : ' ingredients') : 'Machine not reported'};
}
function updateCard(node) {
  const card = cards.get(node.id);
  card.dataset.status = node.status;
  card.title = node.name;
  const outputs = [node, ...(node.byproducts || [])];
  card.querySelectorAll('.node-body').forEach((body, i) => {
    const output = outputs[i];
    sprite(output, body.querySelector('img'));
    body.querySelector('strong').textContent = output.name;
    const counts = [];
    if (node.root && (node.outputRow || 0) === i && page.completed != null) {
      counts.push('Done ' + page.completed + '/' + page.output.amount);
    } else if (i) counts.push(output.amount + ' per craft');
    else if (node.stored) counts.push(node.stored + ' ready');
    if (!i) {
      if (node.status === 'STALLED') {
        const primary = node.machines[0];
        counts.push(primary.reason || machineStates[primary.state]);
      }
      else if (node.active) counts.push(node.active + (node.status === 'QUEUED' ? ' queued' : ' in machine'));
      if (node.pending) counts.push(node.pending + ' to do');
    }
    body.querySelector('.counts').textContent = counts.join(' · ') ||
      (node.status === 'DONE' ? (node.inputs ? '✓ Done' : '✓ All used') : 'Waiting for more');
  });
  const {name, machine, status, more} = machineSummary(node);
  const chip = card.querySelector('.destination');
  chip.hidden = !name;
  if (!name) return;
  chip.classList.toggle('waiting', !machine);
  chip.title = name + (status ? ' · ' + status : '');
  sprite(machine, chip.querySelector('img'));
  chip.querySelector('.machine-name').textContent = name;
  chip.querySelector('.machine-state').textContent = status || '';
  chip.querySelector('.extra').textContent = more || '';
  const bar = chip.querySelector('progress');
  bar.hidden = machine?.progress == null;
  if (!bar.hidden) bar.value = machine.progress;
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
      button.append(sprite(node), element('span', node.name));
      row.insertCell().append(button);
      row.insertCell().append(element('span', null, 'phase'));
      for (let i = 0; i < 3; i++) row.insertCell();
      if (page.state === 'tree') row.insertCell();
      rows.set(node.id, row);
    }
    if (row !== position) table.insertBefore(row, position);
    position = row.nextElementSibling;
    row.dataset.status = node.status;
    sprite(node, row.querySelector('img'));
    row.querySelector('button span').textContent = node.name;
    row.querySelector('.phase').textContent = phases[node.status];
    row.cells[2].textContent = node.stored || '—';
    row.cells[3].textContent = node.active || '—';
    row.cells[4].textContent = node.pending || '—';
    if (row.cells[5]) row.cells[5].textContent = machineSummary(node).name || '—';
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
  sprite(node, document.querySelector('#inspector .sprite'));
  $('selected-name').textContent = node.name;
  body.append(element('span', phases[node.status], 'phase'));
  function section(title) {
    const group = element('section');
    group.append(element('h3', title));
    body.append(group);
    return group;
  }
  function metric(group, name, amount, stack) {
    const row = element('div', null, 'metric');
    if (stack) row.append(sprite(stack));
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
      const other = m.busy ? ' · ' + m.busy : '';
      box.append(sprite(m), element('b', m.name), element('p', machineStates[m.state] + other +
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
      for (const stack of stacks) metric(group, stack.name, stack.amount, stack);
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
      || node.byproducts?.some(o => o.name.toLowerCase().includes(query))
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
      const group = paths[i];
      group.classList.toggle('highlight', branch.has(edge.to));
      group.classList.toggle('dim', branch.size > 0 && !branch.has(edge.to));
      group.firstChild.firstChild.textContent = edge.name + ' · ' + edge.amount + ' per craft · ' + edge.needed + ' still needed';
      const caption = group.lastChild;
      const room = Number(caption.dataset.room);
      const short = edge.label ? edge.label + '×' : '';
      const full = edge.label + ' needed';
      caption.textContent = !short || short.length * 8 > room ? '' : full.length * 8 <= room ? full : short;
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
  canvas.classList.toggle('far', zoom < .68);
  $('scale').textContent = Math.round(zoom * 100) + '%';
  canvas.style.backgroundPosition = left + 'px ' + topY + 'px';
}
function fit() {
  if (!canvas.clientWidth || !cards.size) return;
  autoFit = true;
  const width = bounds.right - bounds.left, height = bounds.bottom - bounds.top;
  zoom = Math.min(1, Math.max(20, canvas.clientWidth - 52) / width,
      Math.max(20, canvas.clientHeight - 42) / height);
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
    if ($('processors').classList.contains('open')) showCpus(false);
    else if (!$('inspector').hidden) select(null);
  }
  if ($('workspace').hidden || e.target === $('query') || e.altKey || e.ctrlKey || e.metaKey) return;
  if (e.key === 'f' || e.key === 'F') fit();
  if (e.key === 't' || e.key === 'T') $('theme').click();
  if ((e.key === 'g' || e.key === 'G') && page.state === 'tree') {
    view = view === 'tree' ? 'list' : 'tree';
    render();
  }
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
