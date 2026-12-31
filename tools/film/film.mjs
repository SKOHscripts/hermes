// Makes the film of HERMES from the pages of its demo (docs/spec/film.md), at the times and with the sentences of
// script.json:
//
//   app/build/jpackage/hermes/bin/hermes --demo --port 8000
//   node tools/film/film.mjs http://127.0.0.1:8000            # writes docs/about/film.mp4 and its pictures
//   node tools/film/film.mjs http://127.0.0.1:8000 --check    # only looks for what the film shows
//
// Three steps: it takes a picture of each page and the place of each text that the film marks; stage.js draws each
// image of the film from them, on every core; ffmpeg joins the images and the music.
// Exit status 1 when it cannot make the film, which it then leaves as it was, 2 on a wrong use.
// It needs `npm ci --prefix tools`, a browser (tools/browser.mjs) and, without --check, ffmpeg.
import { spawn } from "node:child_process";
import { createHash } from "node:crypto";
import { copyFileSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import { cpus, tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { launch } from "../browser.mjs";

const HERE = fileURLToPath(new URL(".", import.meta.url)), ROOT = join(HERE, "../..");
const MUSIC = join(HERE, "spring-on-the-horizon.mp3"), ABOUT = join(ROOT, "docs/about");
const FPS = 30, WIDTH = 1920, HEIGHT = 1080;
// The width of the pages filmed, and the density at which they are taken: more than the closest shot needs.
const PAGE = 900, DENSITY = 2.5;
// The film weighs 9 MB at most (R1), its picture 200 kB.
const HEAVIEST = 9e6, HEAVIEST_PICTURE = 2e5;
// What a person reads in a second, and the time they need when the view moves (R3).
const PACE = 17, MOVE = 1;
const FADE = 2.6, JOIN = .03; // seconds: the end of the music, and where a part of it is joined to the next
const PATIENCE = 60_000, COMPUTING = /HERMES is (reading the past releases again|computing this prediction)/; // ms
const NUMBERS = ["no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten"];

const base = (process.argv[2] ?? "").replace(/\/$/, ""), checkOnly = process.argv[3] === "--check";
if (!/^https?:\/\//.test(base) || process.argv.length > (checkOnly ? 4 : 3)) {
  console.error("usage: node tools/film/film.mjs <address of a HERMES started on its demo> [--check]");
  process.exit(2);
}

const script = JSON.parse(readFileSync(join(HERE, "script.json"), "utf8"));
const { first, beats, again } = script.music, bar = 60 / beats * 4, time = (n) => first + n * bar;
const end = time(script.end);
const started = Date.now(), since = (start) => `${((Date.now() - start) / 1000).toFixed(1)} s`;
let browser, folder;

try {
  if (!checkOnly) await ready();
  browser = await launch("film");
  const views = await take();
  if (checkOnly) console.log(`film: everything it shows is on the pages (${since(started)})`);
  else await make(views);
} catch (error) {
  console.error(`film: ${error.message}`);
  process.exitCode = 1;
} finally {
  await browser?.close();
  if (folder) rmSync(folder, { recursive: true, force: true });
}

/** What the film needs beside the pages: its music, the one that MUSIC.md describes (R8), and ffmpeg. */
async function ready() {
  const written = /`([0-9a-f]{64})`/.exec(readFileSync(join(HERE, "MUSIC.md"), "utf8"))[1];
  let music;
  try {
    music = readFileSync(MUSIC);
  } catch {
    throw new Error(`${MUSIC} is absent`);
  }
  if (createHash("sha256").update(music).digest("hex") !== written) throw new Error(`${MUSIC} is not the file of MUSIC.md`);
  await run("ffmpeg", ["-version"], "ignore");
}

function run(command, args, output = "inherit") {
  return new Promise((done, fail) => {
    const program = spawn(command, args, { stdio: ["ignore", output, "inherit"] });
    program.on("error", () => fail(new Error(`${command} is not installed`)));
    program.on("exit", (code) => code ? fail(new Error(`${command} ended with ${code}`)) : done());
  });
}

/** The pages of the film: their pictures, and the places of what it marks. */
async function take() {
  const context = await browser.newContext({ viewport: { width: PAGE, height: 900 }, deviceScaleFactor: DENSITY, locale: "en-US" });
  let last = Promise.resolve(); // one picture at a time: Chrome mixes up those it takes together
  const view = async (path, texts, { height = 2600, width = PAGE, act } = {}) => {
    const page = await context.newPage();
    await page.setViewportSize({ width, height });
    const answer = await page.goto(base + path).catch(() => { throw new Error(`${base} does not answer`); });
    if (answer.status() !== 200) throw new Error(`${path} answers ${answer.status()}`);
    if (!await page.locator('[role="note"]', { hasText: /^Demo$/ }).count()) throw new Error(`${base} is not a HERMES started on its demo`);
    // A HERMES that has just started still computes what these pages say.
    for (const until = Date.now() + PATIENCE; await page.getByText(COMPUTING).count(); await page.reload()) {
      if (Date.now() > until) throw new Error(`${path} still computes after ${PATIENCE / 1000} s`);
      await page.waitForTimeout(500);
    }
    if (act) await act(page);
    // A table laid out before the fonts came keeps columns one pixel wider: the page is laid out again.
    await page.evaluate(async () => {
      await document.fonts.ready;
      const { style } = document.body;
      style.display = "none";
      document.body.offsetHeight;
      style.display = "";
      document.activeElement?.blur();
      scrollTo(0, 0);
    });
    const places = {};
    for (const [name, [selector, pattern, whole = false]] of Object.entries(texts)) {
      places[name] = await page.evaluate(locate, [selector, pattern.source, whole]);
      if (!places[name]) throw new Error(`${path} lacks what the film shows as "${name}": ${pattern} in ${selector}`);
    }
    let picture = "";
    if (!checkOnly) {
      const taken = last = last.then(() => page.screenshot({ type: "png", clip: { x: 0, y: 0, width, height } }));
      picture = (await taken).toString("base64");
    }
    await page.close();
    return { places, picture, width, height };
  };
  const release = "/milestones/website/2.1", whatIf = "#what-if", figures = ".note + dl.figures";
  const opened = (page) => page.locator(whatIf).evaluate((panel) => { panel.open = true; });
  const [list, today, sees, todo, one, links] = await Promise.all([
    view("/work-items?tracker=website", { rows: ["#work-items tbody tr:nth-child(3)", /#\d+/, true] }, { height: 1700 }),
    view("/", { moved: ["main .card, main section", /What moved since/, true], late: ["li", /\d+ working days later/] }, { height: 1000 }),
    view("/insights", {
      release: ["h2, h3", /a chance of \d+ %/, true], chance: ["h2, h3", /a chance of \d+ %/],
      twice: ["h2, h3", /the same work is done in/, true], same: ["h2, h3", /the same work is done in \S+\d/],
    }, { height: 3000 }),
    view("/to-do", { start: ["main h3, main h4, main p, main strong, main caption", /Next to start \(\d+\)/], next: ["td", /unblocks .+#\d+, .+#\d+/] }, { height: 2200 }),
    view(release, {
      said: ["main p, main h2", /\d+ % chance to be done by its due date/, true], chance: ["main p, main h2", /\d+ % chance to be done by its due date/],
      out: ["main p, main li, main div", /Take ((\S+#\d+(, )?)+)/],
      pace: ["main .note", /at the pace of the team/], plain: [`${figures} div:last-child .figure`, /\d+ %/],
      past: ["main .note", /With what past releases really took/], corrected: [`${figures} ~ ${figures} div:last-child .figure`, /\d+ %/],
    }, { height: 1200 }),
    view("/links", { row: ["tr", /The request is resolved, the work is open\./, true], drift: ["td", /The request is resolved, the work is open\./] }, { height: 1700, width: 1280 }),
  ]);
  // What the machine learning changes (R5): without a chance that it lowers, its part would say nothing.
  const [plain, corrected] = [one.places.plain, one.places.corrected].map((it) => parseInt(it.text));
  if (plain <= corrected) throw new Error(`${release}: the past releases do not lower its chance (${plain} %, then ${corrected} %)`);
  // The work items that HERMES itself says to take out of the release, ticked from the top of its table (R5).
  const out = [...one.places.out.text.matchAll(/#(\d+)/g)].map((it) => it[1]);
  const rows = Object.fromEntries(out.map((n) => [`out${n}`, [`${whatIf} tbody tr`, new RegExp(`#${n}\\b`), true]]));
  const [form, ticked, answer] = await Promise.all([
    view(release, { ...rows, rows: [`${whatIf} table`, /Tick the work items/, true] }, { act: opened }),
    view(release, rows, { act: async (page) => {
      await opened(page);
      for (const n of out) await page.locator(`${whatIf} input[value="${n}"]`).check();
    } }),
    view(`${release}?${out.map((n) => `without=${n}`).join("&")}`, {
      all: [`${whatIf} p, ${whatIf} div`, /Without these .* instead of \d+ %\./], result: [`${whatIf} td:last-child`, /\d+ %/],
    }, { act: opened }),
  ]);
  const boxes = out.map((n) => form.places[`out${n}`].box), table = form.places.rows.box;
  out.sort((a, b) => form.places[`out${a}`].box.y - form.places[`out${b}`].box.y);
  table.y = (Math.min(...boxes.map((box) => box.y)) + Math.max(...boxes.map((box) => box.y + box.h))) / 2;
  table.h = 0;
  for (const shot of script.shots) if (shot.say) shot.say = shot.say.replace("{count}", NUMBERS[out.length] ?? out.length);
  const all = { out, list, today, sees, todo, release: one, form, ticked, answer, links };
  readable(all);
  return all;
}

/** Runs in the page: the place of a text, line by line, or of the whole element that holds it; null when absent. */
function locate([selector, source, whole]) {
  const pattern = new RegExp(source);
  const box = (r) => ({ x: r.x, y: r.y + scrollY, w: r.width, h: r.height });
  for (const root of document.querySelectorAll(selector)) {
    const nodes = [], walk = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
    let text = "";
    while (walk.nextNode()) {
      nodes.push([walk.currentNode, text.length]);
      text += walk.currentNode.data;
    }
    const found = pattern.exec(text);
    if (!found) continue;
    if (whole) return { text: found[0], box: box(root.getBoundingClientRect()), lines: [] };
    const at = (index) => {
      const [node, start] = nodes.findLast(([, start]) => start <= index);
      return [node, index - start];
    };
    const range = document.createRange(), [last, offset] = at(found.index + found[0].length - 1);
    range.setStart(...at(found.index));
    range.setEnd(last, offset + 1);
    const lines = []; // one rectangle a line, whatever the elements the text is made of
    for (const r of range.getClientRects()) {
      const line = lines.at(-1), here = box(r);
      if (r.width < 1) continue;
      if (line && Math.abs(line.y + line.h / 2 - here.y - here.h / 2) < 8) {
        const right = Math.max(line.x + line.w, here.x + here.w), low = Math.max(line.y + line.h, here.y + here.h);
        line.x = Math.min(line.x, here.x);
        line.y = Math.min(line.y, here.y);
        line.w = right - line.x;
        line.h = low - line.y;
      } else lines.push(here);
    }
    return { text: found[0], box: box(range.getBoundingClientRect()), lines };
  }
  return null;
}

/** R3: each shot lasts long enough for its sentence and what it marks. */
function readable(views) {
  script.shots.forEach((shot, i) => {
    const lasts = ((script.shots[i + 1] ?? script.closing).at - shot.at) * bar;
    const texts = [shot.say ?? "", ...(shot.marks ?? []).map((it) => views[shot.view].places[it.on].text)];
    const needs = texts.join("").length / PACE + shot.camera.filter((it) => it.at > shot.at).length * MOVE;
    if (needs > lasts) throw new Error(`"${shot.view}" lasts ${lasts.toFixed(1)} s, and takes ${needs.toFixed(1)} s to read`);
  });
}

/** Draws the images, joins them to the music, and puts the film in the place of the former one. */
async function make({ out, ...views }) {
  folder = mkdtempSync(join(tmpdir(), "hermes-film-"));
  const file = (...names) => readFileSync(join(ROOT, ...names));
  const font = (name) => file("wip/tools/suite/fonts", name).toString("base64");
  const film = { ...script, first, bar, out, views, density: DENSITY, width: WIDTH, height: HEIGHT, colours: JSON.parse(file("wip/theme/tokens.json")).color };
  const html = `<!DOCTYPE html><style>
    @font-face { font-family: Inter; src: url(data:font/woff2;base64,${font("Inter-Variable.woff2")}); font-weight: 100 900; }
    @font-face { font-family: Mono; src: url(data:font/woff2;base64,${font("JetBrainsMono-Bold.woff2")}); font-weight: 700; }
    </style><canvas width="${WIDTH}" height="${HEIGHT}"></canvas>`;
  const stage = file("tools/film/stage.js").toString(), logo = file("assets/logo.svg").toString("base64");
  const count = Math.round(end * FPS), workers = Math.max(1, cpus().length), drawing = Date.now();
  const save = (name, data) => writeFileSync(join(folder, name), Buffer.from(data, "base64"));
  await Promise.all(Array.from({ length: workers }, async (_, worker) => {
    const page = await (await browser.newContext()).newPage();
    await page.setContent(html);
    await page.addScriptTag({ content: stage });
    await page.evaluate(([film, logo]) => prepare(film, logo), [film, logo]);
    for (let n = worker; n < count; n += workers) save(`${String(n).padStart(5, "0")}.jpg`, await page.evaluate((t) => frame(t), n / FPS));
    if (worker > 0) return;
    save("film.jpg", await page.evaluate((t) => frame(t, { quality: .8 }), script.poster));
    save("film-play.jpg", await page.evaluate((t) => frame(t, { quality: .8, player: true }), script.poster));
  }));
  console.log(`film: ${count} images in ${since(drawing)}`);
  await encode(count / FPS);
  const weight = statSync(join(folder, "film.mp4")).size, picture = statSync(join(folder, "film.jpg")).size;
  const kept = join(tmpdir(), "hermes-film-too-heavy.mp4");
  if (weight > HEAVIEST) {
    copyFileSync(join(folder, "film.mp4"), kept);
    throw new Error(`it weighs ${(weight / 1e6).toFixed(1)} MB, over ${HEAVIEST / 1e6} MB: it is in ${kept}`);
  }
  if (picture > HEAVIEST_PICTURE) throw new Error(`its picture weighs ${Math.round(picture / 1e3)} kB, over ${HEAVIEST_PICTURE / 1e3} kB`);
  for (const name of ["film.mp4", "film.jpg", "film-play.jpg"]) copyFileSync(join(folder, name), join(ABOUT, name));
  console.log(`film: ${end.toFixed(1)} s, ${(weight / 1e6).toFixed(1)} MB, made in ${since(started)}: ${join(ABOUT, "film.mp4")}`);
}

function encode(seconds) {
  // Each part of the music that is played again starts at a bar, and is joined to the one before over JOIN seconds.
  const parts = [[0, end]];
  for (const [until, from] of again) {
    parts.at(-1)[1] = time(until) + JOIN / 2;
    parts.push([time(from) - JOIN / 2, end]);
  }
  const cut = parts.map(([from, to], i) => `[1:a]atrim=${from}:${to},asetpts=PTS-STARTPTS[part${i}]`);
  const joined = parts.slice(1).map((_, i) => `[${i ? `sound${i}` : "part0"}][part${i + 1}]acrossfade=d=${JOIN}:c1=tri:c2=tri[sound${i + 1}]`);
  return run("ffmpeg", ["-y", "-v", "error", "-framerate", `${FPS}`, "-i", join(folder, "%05d.jpg"), "-i", MUSIC,
    "-filter_complex", ["[0:v]scale=in_color_matrix=bt601:in_range=full:out_color_matrix=bt709:out_range=tv,format=yuv420p[image]",
      ...cut, ...joined, `[sound${again.length}]volume=-4dB,afade=in:d=0.05,afade=out:st=${seconds - FADE}:d=${FADE}[sound]`].join(";"),
    "-map", "[image]", "-map", "[sound]", "-t", `${seconds}`,
    "-c:v", "libx264", "-profile:v", "high", "-crf", "22", "-preset", "slow",
    "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
    // Neither the date nor the tags of the music, and the index first, so that it plays before it is loaded (R1).
    "-c:a", "aac", "-b:a", "160k", "-map_metadata", "-1", "-movflags", "+faststart", join(folder, "film.mp4")]);
}
