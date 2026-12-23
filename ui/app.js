const $ = id => document.getElementById(id);
const THEMES = ['arcade', 'gameboy', 'sunset', 'matrix', 'ice', 'cherry', 'vapor', 'cyber', 'lava', 'ocean', 'sakura', 'retro', 'darkmood'];
let timer, rows = [], theme = '';

function setText(el, text) { if (el.textContent !== text) el.textContent = text; }

function setTheme(name) {
  if (name === theme || !THEMES.includes(name)) return;
  theme = name;
  document.body.className = `theme-${name}`;
  $('theme').title = `Change theme (now: ${name})`;
  Tape.readColors();
}

function makeRow(song, i) {
  const el = (cls, text = '', tag = 'div') => { const e = document.createElement(tag); e.className = cls; e.textContent = text; return e; };
  const li = document.createElement('li'), info = document.createElement('div'), state = el('state'), bar = el('bar'), fill = document.createElement('i');
  info.append(el('title', song.title), el('artist', song.artist));
  bar.append(fill);
  li.append(el('num', String(i + 1).padStart(2, '0')), info, state, bar);
  return { id: song.id, li, state, fill };
}

function render(s) {
  const songs = s.songs, count = state => songs.filter(x => x.state === state).length;
  const done = count('done'), failed = count('failed');
  const percent = songs.length ? songs.reduce((n, x) => n + (x.state === 'failed' ? 100 : x.percent), 0) / songs.length : 0;

  $('go').disabled = s.running;
  $('stop').hidden = !s.running;
  setText($('name'), s.name || (s.running ? 'LOADING TAPE' : 'NO TAPE'));
  setText($('jobError'), s.error);
  let status = s.status || 'Ready';
  if (s.running && songs.length) status += ` ${done} of ${songs.length} saved`;
  if (failed) status += `, ${failed} failed`;
  setText($('status'), status);
  setText($('count'), songs.length ? `${done}/${songs.length}` : '');
  $('meter').classList.toggle('on', s.running && percent > 0);
  $('meter').firstElementChild.style.width = `${percent}%`;
  $('meter').setAttribute('aria-valuenow', Math.round(percent));

  $('empty').hidden = songs.length > 0;
  $('songs').hidden = !songs.length;
  setText($('emptyTitle'), s.running ? 'LOADING' : 'INSERT TAPE');
  setText($('emptyText'), s.running ? s.status : 'Paste a Spotify link and press DOWNLOAD');

  if (rows.length !== songs.length || rows.some((r, i) => r.id !== songs[i].id)) {
    rows = songs.map(makeRow);
    $('songs').replaceChildren(...rows.map(r => r.li));
  }
  songs.forEach((song, i) => {
    rows[i].li.className = song.state;
    rows[i].fill.style.width = `${song.percent}%`;
    setText(rows[i].state, song.text);
  });
  Tape.update(songs, percent, s.running);
  clearTimeout(timer);
  if (s.running) timer = setTimeout(poll, 700);
}

// The desktop app answers over HTTP; the Android app through MzikaAndroid.
async function request(path, body) {
  if (window.MzikaAndroid) {
    const data = JSON.parse(MzikaAndroid.request(path, JSON.stringify(body || {})));
    if (data.refused) throw new Error(data.error);
    return data;
  }
  const r = await fetch(path, body && { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  const data = await r.json();
  if (!r.ok) throw new Error(data.error || 'Request refused.');
  return data;
}

async function poll() {
  try { render(await request('/api/state')); }
  catch { $('jobError').textContent = 'Lost contact with the app. Is it still running?'; timer = setTimeout(poll, 3000); }
}

async function command(path, body) {
  $('formError').textContent = '';
  try { render(await request(path, body)); }
  catch (e) { $('formError').textContent = e instanceof TypeError ? 'Could not reach the app. Is it still running?' : e.message; }
}

$('form').addEventListener('submit', e => {
  e.preventDefault();
  command('/api/start', { url: $('url').value, folder: $('folder').value, format: $('format').value });
});
$('stop').addEventListener('click', () => command('/api/stop', {}));
$('theme').addEventListener('click', () => {
  setTheme(THEMES[(THEMES.indexOf(theme) + 1) % THEMES.length]);
  const background = getComputedStyle(document.body).getPropertyValue('--bg').trim();
  request('/api/theme', { theme, background }).catch(() => {});
});

// Only the desktop window can open a folder picker.
addEventListener('pywebviewready', () => {
  $('browse').hidden = false;
  $('browse').addEventListener('click', async () => {
    const folder = await pywebview.api.choose_folder($('folder').value);
    if (folder) $('folder').value = folder;
  });
});

// Android: a link shared from the Spotify app.
function useSharedLink() {
  const link = window.MzikaAndroid && MzikaAndroid.takeSharedLink();
  if (link) $('url').value = link;
}

setTheme('arcade');
useSharedLink();
request('/api/settings').then(s => {
  $('folder').value = s.folder;
  $('folder').readOnly = !!s.fixedFolder;
  if (s.formats) for (const o of [...$('format').options]) if (!s.formats.includes(o.value)) o.remove();
  $('format').value = s.format;
  setTheme(s.theme);
}).catch(() => {});
poll();
