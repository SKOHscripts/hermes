// Checks in a browser that no page of the application scrolls sideways (docs/spec/application-theme.md R17).
//
//   node tools/layout_check.mjs http://127.0.0.1:8000
//
// The address is that of an application started on the demo. The script opens every page of its navigation, and the
// form of a blocked work item, at five widths, as the demo gives them, then with long contents written into their
// tables (a title of 150 characters, five scoped labels, full names, a label of 60 characters without a space, every
// folded panel open),
// then with every menu and every form of a row opened, and lists each page that is wider than its window, and each
// card of a table whose columns fold (R16) that still scrolls sideways, in a closed panel too, opened for the measure;
// the card of a row whose form is opened may scroll. On each page as the demo gives it, it also lists a text smaller than 12 px (R20): what a copy takes
// (#plan-copy, #release-copy, a table with styles of its own) and the words of a drawing are apart.
//
// Then come three passes that the same specification asks for, and two for the feature guide. "First screen" (R28) opens
// the demo in a window of 1280 by 800 and of 960 by 1000 and lists what a page is there for when it is not wholly
// inside the window: the first row of "Work items", the explanation of the list of "To do", the main button of
// "Synchronise", of "Links", of the edit page of a work item and of "Settings" when it has one (the demo keeps no
// profile file, so it has none), and the bar of "Work items" and of the edit page once the page is scrolled to its
// middle. "Row menus" (R13) opens the menu of each row of "Releases", of "Themes" and of "Links" and lists a row that grows, a
// page that widens or a panel cut by the window.
// "Phone" (R29 to R31) opens each page at 360 px and lists a row of the navigation that takes several lines, the entry of the
// page shown when it is out of sight and the states when they are not beside the name; on "Work items", filters that
// are not folded, or that their name does not open with the keyboard, and a panel of the selection that does not say
// that a change waits (docs/spec/backlog.md R11); then, at 360 and 1280 px, a state whose sentence does not show inside
// the window when the keyboard reaches it.
// "Places" (docs/spec/feature-guide.md R2) follows each link of the page "Features" that names an element of a page, and
// lists an element that is missing, outside the window, in a closed panel or without an outline.
// "Tour" (docs/spec/feature-guide.md R12) takes the guided tour at 360 and 1280 px, from the page "Features" to its end, by the
// buttons of its cards, and lists a page that scrolls sideways or a step that does not come. It is the last pass: the
// others measure the pages without a card of the tour.
// Exit status 1 when it lists one, 2 when it cannot run.
//
// It needs `playwright-core`, which `npm ci --prefix tools` installs at the version and the checksum of
// tools/package-lock.json (or `playwright` where Node finds it, NODE_PATH included), and a browser: the one
// CHROME_PATH names, else the Chrome of the machine, else the browser that the library installed.
import { createRequire } from "node:module";

const WIDTHS = [360, 683, 960, 1280, 1920];
const HEIGHT = 900;
// The pages whose tables fold their columns: their card must not scroll either.
const FOLDING = ["/work-items", "/milestones", "/themes", "/categorisation", "/report"];
// The work items of the demo that others block: the form of the first one is measured, whose card "Blocked by" has a box (docs/spec/backlog.md R13).
const BLOCKED = "/work-items?label=state%3A%3Ablocked";
// "Work items" on one tracker, where no work item is blocked by a later release: these come first (R28).
const LIST = "/work-items?tracker=mobile";
// The windows of the first screen (R28): a laptop, and half of a wide screen.
const WINDOWS = [[1280, 800], [960, 1000]];
// The pages whose rows open their forms in a menu (R13); that of the themes on one tracker, as a theme of several is changed in each.
const ROW_MENUS = ["/milestones", "/themes?tracker=website", "/links"];
// The widths of the guided tour, its steps on the demo, which has them all, and its card (feature-guide R12).
const TOUR_WIDTHS = [360, 1280];
const TOUR = ["/work-items", "/to-do", "/milestones", "/links", "/sync", "/report", "/features"];
const CARD = 'main > section[aria-labelledby="tour"]:first-of-type';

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
  const cards = folding ? [...document.querySelectorAll(".table-card")].filter((card) => card.querySelector('[class*="fold-"]')).map((card) => {
    // A card in a closed panel is laid out at a width that nobody sees: its panels are opened for the measure.
    const closed = [...document.querySelectorAll("details:not([open])")].filter((panel) => panel.contains(card));
    for (const panel of closed) panel.open = true;
    const over = card.scrollWidth - card.clientWidth;
    for (const panel of closed) panel.open = false;
    return over;
  }) : [];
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

// Runs in the page: by how many px the first element that `selector` finds and that is drawn is outside the window,
// 0 when it is wholly inside, null when the page draws none. A bar that stays at the bottom of the window hides
// what is under it: with `above`, the element must end before that bar starts.
function outside([selector, above]) {
  const found = [...document.querySelectorAll(selector)].find((element) => element.getClientRects().length);
  if (!found) return null;
  const box = found.getBoundingClientRect();
  const bar = above ? [...document.querySelectorAll(above)].find((element) => element.getClientRects().length) : null;
  const bottom = bar ? Math.min(window.innerHeight, bar.getBoundingClientRect().top) : window.innerHeight;
  return Math.max(0, Math.ceil(box.bottom - bottom), Math.ceil(-box.top), Math.ceil(box.right - window.innerWidth), Math.ceil(-box.left));
}

// Runs in the page: the same distance for the main button of the page. A button in a folded panel is a press
// away: the line that opens the panel stands for it.
function mainButton() {
  const main = document.querySelector("main .button-primary");
  if (!main) return null;
  const folded = main.closest("details:not([open])");
  const shown = folded ? folded.querySelector("summary") : main;
  // A button that the page does not draw has no box: it is not in sight, whatever its distance says.
  if (shown.getClientRects().length === 0) return null;
  const box = shown.getBoundingClientRect();
  return Math.max(0, Math.ceil(box.bottom - window.innerHeight), Math.ceil(-box.top), Math.ceil(box.right - window.innerWidth), Math.ceil(-box.left));
}

// Runs in the page: opens the menu of each row of a table that fits its card, one at a time, and says how much the
// tallest row grew and how far the page scrolls sideways. In a card that scrolls, a menu opens inside its cell (R13).
function rowMenus() {
  const result = { measured: 0, taller: 0, wider: 0, cut: 0 };
  for (const menu of document.querySelectorAll(".table-card[data-fits] td .menu")) {
    const row = menu.closest("tr");
    const before = row.getBoundingClientRect().height;
    menu.open = true;
    result.taller = Math.max(result.taller, Math.ceil(row.getBoundingClientRect().height - before));
    result.wider = Math.max(result.wider, document.documentElement.scrollWidth - document.documentElement.clientWidth);
    // The panel opens towards the start of the line: what goes past the edge of the window there cannot be scrolled to.
    const panel = menu.querySelector(":scope > div").getBoundingClientRect();
    result.cut = Math.max(result.cut, Math.ceil(-panel.left), Math.ceil(panel.right - document.documentElement.clientWidth));
    menu.open = false;
    result.measured++;
  }
  return result;
}

// Runs in the page: what the header lacks on a phone (R29).
function phoneHeader() {
  const lacks = [];
  for (const row of document.querySelectorAll(".app-bar nav")) {
    const lines = new Set([...row.querySelectorAll("li")].map((entry) => Math.round(entry.getBoundingClientRect().top))).size;
    if (lines > 1) lacks.push(`a row of the navigation takes ${lines} lines`);
    const here = row.querySelector("[aria-current]")?.getBoundingClientRect();
    if (here && (here.left < 0 || here.right > innerWidth)) lacks.push("the entry of the page shown is out of sight");
  }
  const states = document.querySelector(".app-state");
  if (states && states.getBoundingClientRect().top >= document.querySelector(".app-name").getBoundingClientRect().bottom) lacks.push("the states are not beside the name");
  return lacks;
}

// Runs in the page: what the sentence of the state that has the focus lacks (R31); null when no state has it.
function stateSentence() {
  const chip = document.activeElement.closest(".app-state > .chip");
  if (!chip) return null;
  const drawn = getComputedStyle(chip, "::after");
  if (drawn.content !== JSON.stringify(chip.title)) return `"${chip.textContent}" does not show its sentence`;
  // The sentence ends with the line of the states: its width says where it starts.
  return chip.parentElement.getBoundingClientRect().right - parseFloat(drawn.width) < 0 ? `the sentence of "${chip.textContent}" starts outside the window` : "";
}

// What the element that the address names lacks to be the place of a feature (feature-guide R2); null when it lacks nothing.
function lacking() {
  const place = document.getElementById(location.hash.slice(1));
  if (!place) return "is not on the page";
  const panel = place.closest("details");
  if (panel && !panel.open) return "is in a closed panel";
  const { top, bottom } = place.getBoundingClientRect();
  if (bottom <= 0 || top >= innerHeight) return "is outside the window";
  return getComputedStyle(place).outlineStyle === "none" ? "has no outline" : null;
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
  await first.goto(base + BLOCKED, { waitUntil: "load" });
  const blocked = await first.evaluate(() => {
    const link = document.querySelector('.table-card a[href*="/edit"]');
    return link ? new URL(link.href).pathname : null;
  });
  if (blocked) paths.push(blocked);
  // The page of a release is under no menu: the first one that "Releases" names.
  await first.goto(`${base}/milestones`, { waitUntil: "load" });
  paths.push(await first.locator('a[href^="/milestones/"]').first().getAttribute("href"));
  if (blocked) await first.goto(base + blocked, { waitUntil: "load" });
  const boxes = await first.locator('input[name="blockedBy"]').count();
  await first.close();
  const lost = FOLDING.filter((path) => !paths.includes(path));
  if (paths.length < 8 || lost.length || !boxes) {
    console.error(`layout check: ${paths.length} page(s) found at ${base}, without ${[...lost, ...(boxes ? [] : [`a blocker in ${BLOCKED}`])].join(", ") || "none of the tables that fold"}: is the application started on the demo?`);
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
      // A table that folds and shows no row measures nothing: the demo fills all of them.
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
  // First screen (R28): what a page is there for is inside the window when the page opens.
  let screens = 0;
  for (const [width, height] of WINDOWS) {
    const page = await browser.newPage({ viewport: { width, height } });
    const window = `${width} by ${height}`;
    const seen = async (path, what, measured, optional = false) => {
      const distance = await measured();
      screens++;
      if (distance === null && !optional) failures.push(`first screen, ${path} at ${window}: ${what} is not on the page`);
      else if (distance > 0) failures.push(`first screen, ${path} at ${window}: ${what} is ${distance} px outside the window`);
    };
    await page.goto(base + LIST, { waitUntil: "load" });
    await settled(page);
    await seen(LIST, "the first row of the list", () => page.evaluate(outside, ['form[action^="/work-items/"] tbody tr', ".stay"]));
    const edit = await page.evaluate(() => {
      const link = document.querySelector('.table-card a[href*="/edit"]');
      return link ? new URL(link.href).pathname : null;
    });
    await page.goto(`${base}/to-do`, { waitUntil: "load" });
    await settled(page);
    // The first bulleted list of the copied block holds the rules, under the title of the explanation.
    await seen("/to-do", "how the list is built", () => page.evaluate(outside, ["#plan-copy > :has(+ ul)", null]));
    // The demo keeps its profile in no file: its "Settings" has no form to save, and no main button.
    for (const [path, optional] of [["/sync", false], ["/links", false], [edit, false], ["/settings", true]]) {
      if (path === null) {
        failures.push(`first screen at ${window}: no work item to edit in the list of /work-items`);
        continue;
      }
      await page.goto(base + path, { waitUntil: "load" });
      await settled(page);
      await seen(path, "the main button", () => page.evaluate(mainButton), optional);
    }
    // A bar that ends a long form stays at the bottom of the window while the page scrolls.
    for (const path of ["/work-items", edit].filter((path) => path !== null)) {
      await page.goto(base + path, { waitUntil: "load" });
      await page.evaluate(() => scrollTo(0, (document.documentElement.scrollHeight - innerHeight) / 2));
      await settled(page);
      await seen(path, "the bar, once the page is scrolled to its middle,", () => page.evaluate(outside, [".stay", null]));
    }
    await page.close();
  }
  // Row menus (R13): an open menu changes neither the height of its row nor the width of the page.
  let menus = 0;
  for (const width of WIDTHS) {
    const page = await browser.newPage({ viewport: { width, height: HEIGHT } });
    for (const path of ROW_MENUS) {
      await page.goto(base + path, { waitUntil: "load" });
      await settled(page);
      const { measured, taller, wider, cut } = await page.evaluate(rowMenus);
      menus += measured;
      // On a wide window the table fits its card: a page without a menu there measures nothing.
      if (width >= 1280 && measured === 0) failures.push(`row menus, ${path} at ${width} px: no menu in a row of its table`);
      if (taller > 1) failures.push(`row menus, ${path} at ${width} px: an open menu makes its row ${taller} px taller`);
      if (wider > 0) failures.push(`row menus, ${path} at ${width} px: an open menu makes the page scroll sideways by ${wider} px`);
      if (cut > 0) failures.push(`row menus, ${path} at ${width} px: the panel of a menu is ${cut} px outside the window`);
    }
    await page.close();
  }
  // Phone (R29 to R31): the header on its lines, the filters folded, the sentence of a state for the keyboard.
  let phones = 0;
  for (const width of [360, 1280]) {
    const page = await browser.newPage({ viewport: { width, height: HEIGHT } });
    for (const path of width === 360 ? paths : []) {
      await page.goto(base + path, { waitUntil: "load" });
      await settled(page);
      for (const lack of await page.evaluate(phoneHeader)) failures.push(`phone, ${path}: ${lack}`);
      phones++;
    }
    await page.goto(`${base}/work-items`, { waitUntil: "load" });
    const field = page.locator('.filters select[name="milestone"]');
    if ((await field.isVisible()) !== width > 360) failures.push(`phone, /work-items at ${width} px: the filters are ${width > 360 ? "" : "not "}folded`);
    if (width === 360) {
      await page.focus(".filters-box");
      await page.keyboard.press("Space");
      if (!(await field.isVisible())) failures.push("phone, /work-items: the name of the filters does not open them");
      await page.evaluate(() => {
        const select = document.querySelector('#bulk-edit select[name="milestone"]');
        select.selectedIndex = 1;
        select.dispatchEvent(new Event("input", { bubbles: true }));
      });
      if (!(await page.evaluate(() => { const line = document.getElementById("selected-count"); return line.textContent.endsWith(line.dataset.pending); }))) failures.push("phone, /work-items: the closed panel of the selection does not say that a change waits");
    }
    // The first keys of a page go through its header.
    await page.goto(`${base}/`, { waitUntil: "load" });
    let states = 0;
    for (let key = 0; key < 12; key++) {
      await page.keyboard.press("Tab");
      const lack = await page.evaluate(stateSentence);
      if (lack !== null) states++;
      if (lack) failures.push(`phone, a state at ${width} px: ${lack}`);
    }
    if (states === 0) failures.push(`phone, a state at ${width} px: the keyboard reaches none`);
    phones += states + 1;
    await page.close();
  }
  // Places (feature-guide R2): from one place of a page to the next, only the end of the address changes.
  const guide = await browser.newPage({ viewport: { width: 1280, height: HEIGHT } });
  await guide.goto(`${base}/features`, { waitUntil: "load" });
  const places = await guide.evaluate(() => [...new Set([...document.querySelectorAll('.features dt a[href*="#"]')].map((link) => link.getAttribute("href")))]);
  if (places.length === 0) failures.push("places: no feature leads to an element of a page");
  for (const place of places) {
    await guide.goto(base + place, { waitUntil: "load" });
    await settled(guide);
    const lacks = await guide.evaluate(lacking);
    if (lacks) failures.push(`places, ${place}: the element ${lacks}`);
  }
  await guide.close();
  // Tour (feature-guide R12): each button opens the page of its step, until "Finish", after which no card is left.
  let steps = 0;
  for (const width of TOUR_WIDTHS) {
    const page = await browser.newPage({ viewport: { width, height: HEIGHT } });
    const press = (button) => Promise.all([page.waitForEvent("load"), page.click(button)]);
    await page.goto(`${base}/features`, { waitUntil: "load" });
    await press('.title-row form[action="/features/tour"] button');
    const walked = [];
    while (walked.length <= TOUR.length && (await page.$(CARD))) {
      await settled(page);
      const path = new URL(page.url()).pathname;
      const { page: over } = await page.evaluate(measure, false);
      if (over > 0) failures.push(`tour, ${path} at ${width} px: the page scrolls sideways by ${over} px`);
      walked.push(path);
      // The last two buttons of a card are "Next", or "Finish", and "Quit the tour".
      await press(`${CARD} button:nth-last-of-type(2)`);
    }
    if (walked.join() !== TOUR.join()) failures.push(`tour at ${width} px: its steps were ${walked.join(", ") || "none"}`);
    steps += walked.length;
    await page.close();
  }
  for (const failure of failures) console.error(failure);
  console.log(
    `layout check: ${paths.length} pages at ${WIDTHS.join(", ")} px, with the demo's contents, long ones, then every menu and form opened: ${checks} checks; ` +
      `first screen at ${WINDOWS.map((size) => size.join(" by ")).join(" and ")}: ${screens} checks; row menus: ${menus} opened; phone: ${phones} checks; places: ${places.length} followed; tour: ${steps} steps; ` +
      `${failures.length} failure(s), widest overflow ${worst} px`,
  );
} finally {
  await browser.close();
}
process.exit(failures.length ? 1 : 0);
