// Draws one image of the film at a time given in seconds (docs/spec/film.md). Nothing here reads the clock, so the
// images can be drawn in any order, and the same pages give the same ones. film.mjs calls prepare, then frame.
let film, ctx, logo, cards, captions;
const FRAME = { x: 110, y: 236, w: 1700, h: 844, r: 22 }; // where a page is shown on the image
const SENTENCE = 62; // px, the smallest height of a sentence on the image of 1920 px (R4)
const clamp = (v, a, b) => Math.min(Math.max(v, a), b);
const inOut = (v) => (v = clamp(v, 0, 1)) < .5 ? 4 * v ** 3 : 1 - (-2 * v + 2) ** 3 / 2;
const outOnly = (v) => 1 - (1 - clamp(v, 0, 1)) ** 5;
const mix = (a, b, k) => a + (b - a) * k;
const colour = (name) => film.colours[name].light;
const time = (bar) => film.first + bar * film.bar;

async function picture(source, type) {
  const image = new Image();
  image.src = `data:${type};base64,${source}`;
  await image.decode();
  return type === "image/png" ? createImageBitmap(image) : image;
}

async function prepare(given, logoSource) {
  film = given;
  ctx = document.querySelector("canvas").getContext("2d");
  ctx.imageSmoothingQuality = "high";
  await Promise.all(["500 40px Inter", "650 60px Inter", "700 60px Mono"].map((font) => document.fonts.load(font)));
  logo = await picture(logoSource, "image/svg+xml");
  for (const view of Object.values(film.views)) view.image = await picture(view.picture, "image/png");
  cards = [];
  for (const shot of film.shots) {
    const page = film.views[shot.view], from = time(shot.at);
    // The camera on a text of the page, which starts at the left of the frame; without one, on the top of the page.
    const on = ({ on, zoom, up = 0 }) => {
      const { box } = page.places[on];
      return { x: box.x - 28 + FRAME.w / zoom / 2, y: box.y + box.h / 2 + up, z: zoom };
    };
    const path = shot.camera.map((it) => [time(it.at), on(it)]);
    const marks = (shot.marks ?? []).map((it) => [time(it.at), page.places[it.on].lines]);
    if (shot.stay) { // the page of the shot before, under another sentence
      cards.at(-1).path.push(...path);
      cards.at(-1).marks.push(...marks);
      continue;
    }
    if (shot.camera[0].at > shot.at) path.unshift([from, { x: page.width / 2, y: 0, z: FRAME.w / page.width }]);
    const ticks = shot.ticks ? film.out.map((n, i) => [time(shot.ticks.at + i * shot.ticks.every), page.places[`out${n}`].box]) : [];
    cards.push({ page, from, path, marks, ticks });
  }
  const said = film.shots.filter((shot) => shot.say);
  captions = said.map((shot, i) => [time(shot.at), time(said[i + 1]?.at ?? film.closing.at), shot.say]);
}

function camera(card, t) {
  let at = { ...card.path[0][1] };
  for (const [start, to] of card.path.slice(1)) {
    const k = inOut((t - start) / 1.15);
    at = { x: mix(at.x, to.x, k), y: mix(at.y, to.y, k), z: at.z * (to.z / at.z) ** k };
  }
  const w = FRAME.w / at.z / 2, h = FRAME.h / at.z / 2;
  return { z: at.z, x: clamp(at.x, w, card.page.width - w), y: clamp(at.y, h, card.page.height - h) };
}

function drawCard(card, t) {
  const y = FRAME.y + (1 - outOnly((t - card.from) / .7)) * (film.height - FRAME.y + 60);
  if (y >= film.height) return;
  const c = camera(card, t), D = film.density;
  const shade = ctx.createLinearGradient(0, y - 50, 0, y + 30);
  shade.addColorStop(0, "#00000000");
  shade.addColorStop(1, "#00000055");
  ctx.fillStyle = shade;
  ctx.fillRect(FRAME.x, y - 50, FRAME.w, 80);
  ctx.save();
  ctx.beginPath();
  ctx.roundRect(FRAME.x, y, FRAME.w, film.height - y + 60, FRAME.r);
  ctx.clip();
  const left = c.x - FRAME.w / c.z / 2, top = c.y - FRAME.h / c.z / 2;
  ctx.drawImage(card.page.image, left * D, top * D, FRAME.w / c.z * D, FRAME.h / c.z * D, FRAME.x, y, FRAME.w, FRAME.h);
  ctx.translate(FRAME.x - left * c.z, y - top * c.z);
  ctx.scale(c.z, c.z);
  // Multiplied, a mark colours the ground and leaves the text as it is.
  for (const [from, row] of card.ticks) {
    if (t < from) continue;
    ctx.drawImage(film.views.ticked.image, row.x * D, row.y * D, row.w * D, row.h * D, row.x, row.y, row.w, row.h);
    ctx.globalCompositeOperation = "multiply";
    ctx.globalAlpha = clamp((t - from) / .15, 0, 1);
    ctx.fillStyle = colour("select");
    ctx.fillRect(row.x, row.y, row.w, row.h);
    ctx.globalAlpha = 1;
    ctx.globalCompositeOperation = "source-over";
  }
  for (const [from, lines] of card.marks) {
    ctx.globalCompositeOperation = "multiply";
    ctx.fillStyle = colour("amber-container");
    const drawn = inOut((t - from) / .55) * lines.reduce((sum, line) => sum + line.w, 0);
    let passed = 0;
    for (const line of lines) {
      const w = clamp(drawn - passed, 0, line.w);
      passed += line.w;
      if (w === 0) continue;
      ctx.beginPath();
      ctx.roundRect(line.x - 3, line.y - 1, w + 6, line.h + 2, 4);
      ctx.fill();
    }
    ctx.globalCompositeOperation = "source-over";
  }
  ctx.restore();
}

function say(text, x, y, font, fill, align = "left", alpha = 1) {
  ctx.globalAlpha = alpha;
  ctx.font = font;
  ctx.fillStyle = fill;
  ctx.textAlign = align;
  ctx.fillText(text, x, y);
  ctx.globalAlpha = 1;
}

function draw(t) {
  const { width, height } = film, white = colour("on-brand"), soft = colour("on-brand-2");
  const opened = time(film.opening.until), closing = time(film.closing.at);
  ctx.fillStyle = colour("brand");
  ctx.fillRect(0, 0, width, height);
  if (t < opened + .8) {
    // The list that a tracker is, behind the first sentence.
    const { image, width: w, places } = film.views.list, D = film.density;
    ctx.globalAlpha = .15;
    ctx.drawImage(image, 0, (places.rows.box.y + 40 * t) * D, w * D, height * w / width * D, 0, 0, width, height);
    const k = inOut((t - opened + .25) / .5);
    say(film.opening.say, width / 2, height / 2 + 30 - 60 * k, "650 104px Inter", white, "center", 1 - k);
  }
  const shown = cards.filter((card) => t >= card.from), last = shown.at(-1);
  const leaving = inOut((t - closing + .1) / .7);
  ctx.save();
  ctx.translate(0, leaving * (height - FRAME.y + 80));
  if (leaving < 1) for (const card of shown.slice(-2)) if (card === last || t < last.from + .75) drawCard(card, t);
  ctx.restore();
  for (const [from, to, text] of captions) {
    const come = outOnly((t - from - .08) / .5), gone = clamp((t - to + .12) / .2, 0, 1);
    if (t < from || gone === 1) continue;
    say(text, FRAME.x, 152 + 22 * (1 - come), `650 ${SENTENCE}px Inter`, white, "left", clamp(come * 1.2, 0, 1) * (1 - gone));
  }
  if (t > closing + .3) {
    const [a, b, c] = [.35, .75, 1.1].map((delay) => outOnly((t - closing - delay) / .7));
    ctx.font = "700 150px Mono";
    const size = 150, x = (width - size - 44 - ctx.measureText("HERMES").width) / 2;
    ctx.globalAlpha = a;
    ctx.drawImage(logo, x, 330 + 24 * (1 - a), size, size);
    say("HERMES", x + size + 44, 460 + 24 * (1 - a), "700 150px Mono", white, "left", a);
    say(film.closing.say, width / 2, 620 + 24 * (1 - b), `650 ${SENTENCE}px Inter`, white, "center", b);
    say(film.closing.address, width / 2, 720 + 24 * (1 - c), "700 44px Mono", soft, "center", c);
    say(film.closing.note, width / 2, 990, "500 30px Inter", soft, "center", c);
  }
}

/** The sign of a player, beside the text, on the picture that leads to the film from a page that cannot show it (R10). */
function drawPlayer() {
  const x = 1500, y = 800;
  ctx.fillStyle = colour("brand");
  ctx.beginPath();
  ctx.arc(x, y, 120, 0, 2 * Math.PI);
  ctx.fill();
  ctx.fillStyle = colour("on-brand");
  ctx.beginPath();
  ctx.moveTo(x - 36, y - 58);
  ctx.lineTo(x + 66, y);
  ctx.lineTo(x - 36, y + 58);
  ctx.fill();
}

/** The image at [t] seconds, as a JPEG. */
function frame(t, { quality = .95, player = false } = {}) {
  draw(t);
  if (player) drawPlayer();
  return document.querySelector("canvas").toDataURL("image/jpeg", quality).split(",")[1];
}
