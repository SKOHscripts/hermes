"""Tests of the script that saves a release note draft as it is typed (docs/spec/release-notes.md R17).

The script runs in Node, in a page made of the few objects it reads; without Node the tests are skipped.
Run: python3 -m unittest discover -s tools -p 'test_*.py'.
"""
import json
import pathlib
import shutil
import subprocess
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "app" / "src" / "jvmMain" / "resources" / "release-note.js"
NODE = shutil.which("node")
needs_node = unittest.skipUnless(NODE, "node is not installed")

# The page of a draft, as the script sees it: the form with two sections, the second left out and without text, the
# elements it shows and hides, the requests it sends and the timers it sets, which the test runs by hand.
PAGE = r"""
const listeners = {};
const listen = (who) => (type, fn) => { ((listeners[who] ||= {})[type] ||= []).push(fn); };
const fire = (who, type, event = {}) => { for (const fn of (listeners[who] || {})[type] || []) fn(event); return event; };
const elements = {};
for (const [id, hidden] of [["draft-line", false], ["draft-saved", true], ["draft-failed", true], ["draft-autosave", true],
  ["left-out-12", true], ["no-text-12", true], ["left-out-13", false], ["no-text-13", true]]) {
  elements[id] = { id, hidden, outerHTML: "<span id=\"draft-line\">old</span>" };
}
const control = (name, value, checked) => ({ name, value, checked });
const controls = [control("title", "Spring"), control("included-12", "on", true), control("body-12", "One"),
  control("included-13", "on", false), control("body-13", ""), control("parents", "")];
for (const one of controls) controls[one.name] = one;
const submitted = [];
const makeForm = (name) => ({
  name,
  requestSubmit(by) {
    const event = { target: this, submitter: by, prevented: false, preventDefault() { this.prevented = true; } };
    fire("document", "submit", event);
    submitted.push([name, event.prevented]);
  },
});
const form = Object.assign(makeForm("draft"), { action: "/release-notes/1", dataset: { autosave: "draft-line" },
  elements: controls, addEventListener: listen("form") });
const other = makeForm("resync");
// A box that is not ticked is not sent, as in a browser.
globalThis.FormData = class {
  constructor(sent) { this.pairs = sent.elements.filter((one) => one.checked !== false).map((one) => [one.name, one.value]); }
  [Symbol.iterator]() { return this.pairs[Symbol.iterator](); }
};
const sent = [];
let answer = () => ({ ok: true, status: 200, text: async () => "<span id=\"draft-line\">fresh</span>" });
globalThis.window = globalThis;
globalThis.fetch = async (url, options) => {
  sent.push({ url, method: options.method, type: options.headers["Content-Type"], keepalive: options.keepalive, body: options.body });
  return answer();
};
let timers = [];
globalThis.setTimeout = (fn, delay) => { timers.push({ fn, delay }); return timers.length; };
globalThis.clearTimeout = (id) => { if (id) timers[id - 1] = null; };
const waiting = () => timers.filter(Boolean).map((timer) => timer.delay);
const elapse = () => { const due = timers.filter(Boolean); timers = []; for (const timer of due) timer.fn(); };
const went = [];
globalThis.location = { assign: (href) => went.push(href) };
globalThis.document = { querySelector: (query) => (query === "form[data-autosave]" ? form : null),
  getElementById: (id) => elements[id] || null, addEventListener: listen("document"), visibilityState: "visible" };
globalThis.addEventListener = listen("window");
const settle = async () => { for (let turn = 0; turn < 5; turn++) await new Promise((done) => setImmediate(done)); };
const type = (name, value) => { controls[name].value = value; fire("form", "input", { target: controls[name] }); };
const leaveField = (name) => fire("form", "change", { target: controls[name] });
const hidden = (...ids) => ids.map((id) => elements[id].hidden);
const out = {};
"""


def run(scenario):
    """What [scenario] wrote in `out`, once the script is loaded in the page."""
    program = (PAGE + f"(0, eval)({json.dumps(SCRIPT.read_text(encoding='utf-8'))});\n"
               + "(async () => {\n" + scenario + "\nconsole.log(JSON.stringify(out));\n})();")
    done = subprocess.run([NODE, "-e", program], capture_output=True, text=True, timeout=30)
    if done.returncode != 0:
        raise AssertionError(done.stderr)
    return json.loads(done.stdout)


class ReleaseNoteScriptTest(unittest.TestCase):
    @needs_node
    def test_saves_what_is_typed(self):
        """release-notes R17: the form is sent two seconds after the last change and at once when a field is left, without the numbers to add; the line is replaced, and the chips of a section follow its box and its text."""
        got = run(r"""
            out.started = hidden("draft-autosave");
            type("body-12", "One and more");
            type("parents", "12");
            controls["included-13"].checked = true;
            type("body-13", " ");
            out.chips = hidden("left-out-12", "no-text-12", "left-out-13", "no-text-13");
            out.waiting = waiting();
            out.before = sent.length;
            elapse();
            await settle();
            out.sent = sent.slice();
            out.line = elements["draft-line"].outerHTML;
            out.said = hidden("draft-saved", "draft-failed");
            // Nothing changed: leaving a field and the time that passes send nothing.
            leaveField("body-12");
            elapse();
            await settle();
            out.idle = sent.length;
            // A field that changed and is left is sent at once, and the timer it had set sends nothing more.
            type("body-13", "Two");
            leaveField("body-13");
            await settle();
            elapse();
            await settle();
            out.atOnce = sent.length;
            out.last = sent[sent.length - 1].body;
            out.chipsAfter = hidden("left-out-13", "no-text-13");
            // The numbers to add are no change to save.
            type("parents", "12 13");
            leaveField("parents");
            out.parents = [waiting(), sent.length];
        """)
        self.assertEqual([False], got["started"])
        self.assertEqual([True, True, True, False], got["chips"])
        self.assertEqual([2000], got["waiting"])
        self.assertEqual(0, got["before"])
        self.assertEqual(
            [{"url": "/release-notes/1", "method": "POST", "type": "application/x-www-form-urlencoded", "keepalive": False,
              "body": "title=Spring&included-12=on&body-12=One+and+more&included-13=on&body-13=+&background=1"}],
            got["sent"])
        self.assertEqual('<span id="draft-line">fresh</span>', got["line"])
        self.assertEqual([False, True], got["said"])
        self.assertEqual(1, got["idle"])
        self.assertEqual(2, got["atOnce"])
        self.assertIn("body-13=Two", got["last"])
        self.assertEqual([True, True], got["chipsAfter"])
        self.assertEqual([[], 2], got["parents"])

    @needs_node
    def test_says_a_failed_save(self):
        """release-notes R17: a save that HERMES refuses or does not answer is said in the alert, the line stays, and the next change sends the form again."""
        got = run(r"""
            answer = () => ({ ok: false, status: 404, text: async () => "" });
            type("body-12", "Typed");
            elapse();
            await settle();
            out.refused = [hidden("draft-saved", "draft-failed"), elements["draft-line"].outerHTML, sent.length];
            answer = () => { throw new Error("no answer"); };
            type("body-12", "Typed again");
            elapse();
            await settle();
            out.silent = [hidden("draft-saved", "draft-failed"), sent.length];
            // Leaving the field tries again without a new change: what was typed is still to save.
            answer = () => ({ ok: true, status: 200, text: async () => "<span id=\"draft-line\">fresh</span>" });
            leaveField("body-12");
            await settle();
            out.again = [hidden("draft-saved", "draft-failed"), elements["draft-line"].outerHTML, sent.length, sent[2].body];
        """)
        self.assertEqual([[True, False], '<span id="draft-line">old</span>', 1], got["refused"])
        self.assertEqual([[True, False], 2], got["silent"])
        self.assertEqual([[False, True], '<span id="draft-line">fresh</span>', 3], got["again"][:3])
        self.assertIn("body-12=Typed+again", got["again"][3])

    @needs_node
    def test_makes_the_page_wait(self):
        """release-notes R17: while a change is not saved, another form and a link wait for the save, the form of the draft carries it itself, and a page that is hidden sends it at once, kept alive under 64 KiB."""
        got = run(r"""
            const submit = (target) => fire("document", "submit", { target, submitter: null, prevented: false, preventDefault() { this.prevented = true; } }).prevented;
            const click = (href, more = {}) => fire("document", "click", Object.assign({ target: { closest: () => ({ href }) }, button: 0, prevented: false,
              preventDefault() { this.prevented = true; } }, more)).prevented;
            // Nothing to save: forms and links go on their way.
            out.clean = [submit(other), click("/release-notes"), sent.length];
            // A change, then "Resync": it waits for the save, then is sent again, and goes through.
            type("body-12", "Typed");
            out.held = submit(other);
            await settle();
            out.afterForm = [sent.length, submitted.slice(), waiting()];
            // A change, then the export: the save, then the address.
            type("body-12", "Typed more");
            out.link = [click("/release-notes/1/export.pdf"), went.slice()];
            await settle();
            out.afterLink = [sent.length, went.slice()];
            // A link opened elsewhere leaves the page as it is.
            type("body-12", "Typed still");
            out.elsewhere = [click("/release-notes", { ctrlKey: true }), sent.length];
            // The form of the draft carries what was typed: no save in the background, and none after it.
            out.own = submit(form);
            elapse();
            await settle();
            out.afterOwn = sent.length;
            // A page that is hidden sends what changed at once, and only once.
            type("body-12", "Before leaving");
            document.visibilityState = "hidden";
            fire("document", "visibilitychange");
            fire("window", "pagehide");
            await settle();
            out.hidden = [sent.length, sent[sent.length - 1].keepalive, waiting()];
            // A draft too large for a request kept alive is sent without that.
            type("body-12", "x".repeat(70000));
            fire("window", "pagehide");
            await settle();
            out.large = [sent.length, sent[sent.length - 1].keepalive];
        """)
        self.assertEqual([False, False, 0], got["clean"])
        self.assertTrue(got["held"])
        self.assertEqual([1, [["resync", False]], []], got["afterForm"])
        self.assertEqual([True, []], got["link"])
        self.assertEqual([2, ["/release-notes/1/export.pdf"]], got["afterLink"])
        self.assertEqual([False, 2], got["elsewhere"])
        self.assertFalse(got["own"])
        self.assertEqual(2, got["afterOwn"])
        self.assertEqual([3, True, []], got["hidden"])
        self.assertEqual([4, False], got["large"])

    def test_a_hidden_chip_is_not_drawn(self):
        """release-notes R17: the stylesheet of the application does not draw a chip that is hidden, whatever display the theme gives the chips."""
        sheet = (ROOT / "app" / "src" / "jvmMain" / "resources" / "assets" / "app.css").read_text(encoding="utf-8")
        self.assertRegex(sheet, r"(?m)^\.chip\[hidden\] \{ display: none; \}$")
        # The reason of the rule: the theme of the pin gives a chip a display, which the attribute alone would not beat.
        theme = (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8")
        self.assertRegex(theme, r"(?m)^\.chip \{[^}]*display:")


if __name__ == "__main__":
    unittest.main()
