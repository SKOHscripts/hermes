// Checks in a browser that no page of the application scrolls sideways (docs/spec/application-theme.md R17).
//
//   node tools/layout_check.mjs http://127.0.0.1:8000
//
// The address is that of an application started on the demo. The script opens every page of its navigation at
// five widths, as the demo gives them, then with long contents written into their tables (a title of 150
// characters, five scoped labels, full names, a label of 60 characters without a space, every folded panel open),
// then with every menu and every form of a row opened, and lists each page that is wider than its window, and each
// card of a table whose columns fold (R16) that still scrolls sideways; the card of a row whose form is opened may
// scroll. On each page as the demo gives it, it also lists a text smaller than 12 px (R20): what a copy takes
// (#plan-copy, #release-copy, a table with styles of its own) and the words of a drawing are apart.
// Exit status 1 when it lists one, 2 when it cannot run.
//
// It needs `playwright-core`, which `npm ci --prefix tools` installs at the version and the checksum of
// tools/package-lock.json (or `playwright` where Node finds it, NODE_PATH included), and a browser: the one
// CHROME_PATH names, else the Chrome of the machine, else the browser that the library installed.
import { createRequire } from "node:module";

const WIDTHS = [360, 683, 960, 1280, 1920];
const HEIGHT = 900;
// The pages whose tables fold their columns: their card must not scroll either.
const FOLDING = ["/work-items", "/milestones", "/themes", "/categorisation"];

const base = (process.argv[2] || "").replace(/\/$/, "");
if (!/^https?:\/\//.test(base)) {
  console.error("usage: node tools/layout_check.mjs <address of an application started on the demo>");
  process.exit(2);
}

function library() {
  const require = createRequire(import.meta.url);
  for (const name of ["playwright-core", "playwright"]) {
    try {
      return require(name).chromium;
    } catch (error) {
      if (error.code !== "MODULE_NOT_FOUND") throw error;
    }
  }
  console.error("layout check: playwright-core is not installed (npm ci --prefix tools)");
  process.exit(2);
}

async function launch(chromium) {
  const args = ["--no-proxy-server"]; // the application is on this machine
  const ways = process.env.CHROME_PATH ? [{ executablePath: process.env.CHROME_PATH }] : [{ channel: "chrome" }, {}];
  let last;
  for (const way of ways) {
    try {
      return await chromium.launch({ args, ...way });
    } catch (error) {
      last = error;
    }
  }
  console.error(`layout check: no browser to start: ${last.message.split("\n")[0]}`);
  process.exit(2);
}

// Runs in the page: writes into its tables what a real project brings and the demo does not, and opens its panels.
function lengthen() {
  const title = " : rework of the synchronisation of the requests with the delivery tracker, second part, with the migration of the stored links and of their history";
  const labels = ["workflow::waiting-for-review", "component::synchronisation", "customer-request", "severity::major", "team::platform-integration", "x".repeat(60)];
  const names = "Alexandre Example-Sample, Bérénice Placeholder-Specimen";
  const chip = (text) => {
    const made = document.createElement("span");
    made.className = "chip";
    made.title = text;
    made.textContent = text;
    return made;
  };
  for (const table of document.querySelectorAll(".table-card > table")) {
    const heads = [...(table.tHead ? table.tHead.rows[0].cells : [])];
    const people = heads.findIndex((head) => /assign|attribu|author|auteur|owner|responsable/i.test(head.textContent));
    for (const row of table.tBodies[0] ? table.tBodies[0].rows : []) {
      const main = row.querySelector(".col-main") || row.cells[0];
      if (main) {
        const folded = main.querySelector(".folded");
        const text = document.createTextNode(title);
        if (folded) folded.before(text);
        else main.append(text);
      }
      for (const chips of row.querySelectorAll(".col-labels > .chips, .folded-labels > .chips")) for (const label of labels) chips.append(chip(label));
      if (people >= 0 && row.cells[people] && !row.cells[people].querySelector("input, select, a")) row.cells[people].textContent = names;
    }
  }
  for (const panel of document.querySelectorAll("details.fold")) panel.open = true;
}

// Runs in the page: opens the menus and the forms of a row, which must not widen the page either. The menus of a page
// share a name, so that a browser keeps one of them open at a time: without it every one stays open to be measured.
function open() {
  for (const panel of document.querySelectorAll("details")) {
    panel.removeAttribute("name");
    panel.open = true;
  }
}

// Runs in the page: how far the page, and each card whose table folds, scroll sideways.
function measure(folding) {
  const page = document.documentElement.scrollWidth - document.documentElement.clientWidth;
  const cards = folding ? [...document.querySelectorAll(".table-card")].filter((card) => card.querySelector('[class*="fold-"]')).map((card) => card.scrollWidth - card.clientWidth) : [];
  return { page, card: Math.max(0, ...cards) };
}

// Runs in the page: the texts drawn smaller than 12 px (R20), each once, as "<element>.<class> <size> px: <text>".
function small() {
  const found = new Set();
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const element = node.parentElement;
    if (!node.textContent.trim() || !element || element.closest("#plan-copy, #release-copy, table[style], svg, script, style, template")) continue;
    if (!element.checkVisibility || !element.checkVisibility({ visibilityProperty: true })) continue;
    const size = parseFloat(getComputedStyle(element).fontSize);
    if (size < 12) found.add(`${element.localName}${element.className ? "." + String(element.className).replace(/\s+/g, ".") : ""} ${size} px: ${node.textContent.trim().slice(0, 40)}`);
  }
  return [...found];
}

// Two frames: the script of the page has marked the cards that fit, and the layout has followed.
const settled = (page) => page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))));

// The pages of the navigation: the two rows of the header on every heading, and the tiles of the home page.
async function navigation(page) {
  const links = () => page.evaluate(() => [...document.querySelectorAll(".tabs a[href], .subtabs a[href], .tiles a[href]")].map((link) => new URL(link.href).pathname));
  await page.goto(`${base}/`, { waitUntil: "load" });
  // A first start asks how to protect the installation: without a passphrase here.
  if (new URL(page.url()).pathname === "/protect") {
    await page.locator('form:has(input[name="choice"][value="clear"]) button').click();
    for (let tries = 0; tries < 60 && new URL(page.url()).pathname !== "/"; tries++) {
      await page.waitForTimeout(500);
      await page.goto(`${base}/`, { waitUntil: "load" }).catch(() => {});
    }
  }
  const found = new Set(["/"]);
  for (const path of await links()) found.add(path);
  for (const path of [...found]) {
    await page.goto(base + path, { waitUntil: "load" });
    for (const more of await links()) found.add(more);
  }
  return [...found].sort();
}

const browser = await launch(library());
const failures = [];
let worst = 0;
let checks = 0;
try {
  const first = await browser.newPage({ viewport: { width: 1280, height: HEIGHT } });
  const paths = await navigation(first);
  await first.close();
  const lost = FOLDING.filter((path) => !paths.includes(path));
  if (paths.length < 8 || lost.length) {
    console.error(`layout check: ${paths.length} page(s) found at ${base}, without ${lost.join(", ") || "none of the tables that fold"}: is the application started on the demo?`);
    process.exit(2);
  }
  for (const width of WIDTHS) {
    const page = await browser.newPage({ viewport: { width, height: HEIGHT } });
    for (const path of paths) {
      const answer = await page.goto(base + path, { waitUntil: "load" });
      if (!answer || !answer.ok()) {
        failures.push(`${path} at ${width} px: answered ${answer ? answer.status() : "nothing"}`);
        continue;
      }
      // A page that sends elsewhere, to a sign-in or a first start, would be measured in place of the one asked for.
      const landed = new URL(page.url()).pathname;
      if (landed !== path) {
        failures.push(`${path} at ${width} px: the application answered with ${landed}`);
        continue;
      }
      // A table that folds and shows no row measures nothing: the demo fills the four of them.
      if (FOLDING.includes(path) && !(await page.evaluate(() => document.querySelector('.table-card tbody [class*="fold-"]') !== null))) {
        failures.push(`${path} at ${width} px: no row in a table whose columns fold`);
        continue;
      }
      for (const contents of ["demo", "long", "long and opened"]) {
        if (contents === "long") await page.evaluate(lengthen);
        if (contents === "long and opened") await page.evaluate(open);
        await settled(page);
        if (contents === "demo") for (const text of await page.evaluate(small)) failures.push(`${path} at ${width} px: a text under 12 px, ${text}`);
        // The form of a row, opened, may scroll its card: only the page is measured then.
        const { page: over, card } = await page.evaluate(measure, FOLDING.includes(path) && contents !== "long and opened");
        checks++;
        worst = Math.max(worst, over, card);
        if (over > 0) failures.push(`${path} at ${width} px, ${contents} contents: the page scrolls sideways by ${over} px`);
        if (card > 1) failures.push(`${path} at ${width} px, ${contents} contents: the card of its table scrolls sideways by ${card} px`);
      }
    }
    await page.close();
  }
  for (const failure of failures) console.error(failure);
  console.log(`layout check: ${paths.length} pages at ${WIDTHS.join(", ")} px, with the demo's contents, long ones, then every menu and form opened: ${checks} checks, ${failures.length} failure(s), widest overflow ${worst} px`);
} finally {
  await browser.close();
}
process.exit(failures.length ? 1 : 0);
