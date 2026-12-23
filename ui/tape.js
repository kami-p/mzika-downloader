// The tape deck screen: a pixel cassette whose tape winds across as songs finish.
// Like Mzika's visualizers, it is drawn on a 320px-wide canvas and scaled up.
const Tape = (() => {
  const W = 320;
  const canvas = document.getElementById('tape'), ctx = canvas.getContext('2d');
  const still = matchMedia('(prefers-reduced-motion: reduce)');
  let H = 180, songs = [], running = false, progress = 0, frame = 0, colors = {};

  const px = (x, y, w, h, c) => { ctx.fillStyle = c; ctx.fillRect(Math.round(x), Math.round(y), Math.round(w), Math.round(h)); };

  function disc(cx, cy, r, c) {
    for (let y = -r; y <= r; y += 2) {
      const half = Math.round(Math.sqrt(r * r - y * y) / 2) * 2;
      px(cx - half, cy + y, half * 2, 2, c);
    }
  }

  function reel(cx, cy, tape, angle) {
    disc(cx, cy, 10 + Math.round(tape * 5) * 2, '#2b2036');
    disc(cx, cy, 10, '#f4efe6');
    disc(cx, cy, 5, '#05050f');
    for (let i = 0; i < 3; i++) {
      const a = angle + i * Math.PI * 2 / 3;
      px(cx + Math.cos(a) * 7 - 1, cy + Math.sin(a) * 7 - 1, 3, 3, '#05050f');
    }
  }

  // One falling note per lane, only while downloading.
  function notes(bottom) {
    for (let i = 0; i < 7; i++) {
      const x = 70 + i * 28, y = (frame * (1 + i % 3 * .4) + i * 47) % (bottom + 14) - 14;
      const c = [colors.a, colors.b, colors.c][i % 3];
      px(x, y + 7, 5, 4, c); px(x + 4, y, 2, 9, c); px(x + 6, y, 3, 3, c);
    }
  }

  function draw() {
    const rect = canvas.getBoundingClientRect();
    if (!rect.width || !rect.height) return;
    const wanted = Math.max(120, Math.round(W * rect.height / rect.width));
    if (wanted !== H || canvas.height !== wanted) canvas.height = H = wanted;

    px(0, 0, W, H, '#05050f');
    for (let x = 0; x < W; x += 20) px(x, 0, 1, H, colors.grid);
    for (let y = 0; y < H; y += 20) px(0, y, W, 1, colors.grid);

    const x = 90, y = Math.round((H - 122) / 2);
    if (running) notes(y);

    // Cassette body, label and window
    px(x - 2, y, 144, 88, '#000'); px(x, y - 2, 140, 92, '#000');
    px(x, y, 140, 88, '#34365c'); px(x, y, 140, 2, '#62648f');
    for (const [sx, sy] of [[5, 5], [131, 5], [5, 79], [131, 79]]) px(x + sx, y + sy, 4, 4, '#d8d8e6');
    px(x + 12, y + 10, 116, 58, colors.b);
    px(x + 18, y + 14, 104, 8, '#fff');
    px(x + 24, y + 26, 92, 36, '#05050f');
    const angle = frame * .12;
    reel(x + 44, y + 44, 1 - progress, angle);
    reel(x + 96, y + 44, progress, angle);
    px(x + 28, y + 72, 84, 16, '#4a4c78');
    for (const hole of [38, 52, 84, 98]) px(x + hole, y + 78, 5, 5, '#05050f');

    // One block per song
    const n = songs.length, top = y + 104;
    if (n) {
      const step = Math.max(1, Math.min(14, Math.floor(280 / n))), gap = step > 3 ? 2 : 0;
      const left = Math.max(0, (W - step * n) / 2);
      songs.forEach((song, i) => {
        const c = { done: colors.c, failed: colors.b, active: frame % 16 < 8 ? colors.a : '#fff' }[song.state] || colors.line;
        px(left + i * step, top, step - gap, 10, c);
      });
    } else {
      for (let i = 0; i < 20; i++) px(20 + i * 14, top, 12, 10, colors.grid);
    }
    ctx.fillStyle = 'rgba(0,0,0,.18)';
    for (let line = 0; line < H; line += 2) ctx.fillRect(0, line, W, 1);
  }

  function readColors() {
    const css = getComputedStyle(document.body), v = name => css.getPropertyValue(name).trim();
    colors = { a: v('--a'), b: v('--b'), c: v('--c'), line: v('--line'), grid: v('--panel') };
    draw();
  }

  setInterval(() => {
    if (!running || document.hidden || still.matches) return;
    frame++; draw();
  }, 50);
  addEventListener('resize', draw);

  return {
    readColors,
    update(newSongs, newProgress, isRunning) { songs = newSongs; progress = newProgress / 100; running = isRunning; draw(); },
  };
})();
