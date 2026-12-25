"""Tests of the application's stylesheet (docs/spec/application-theme.md): python3 -m unittest discover -s tools -p 'test_*.py'."""
import json
import pathlib
import re
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "wip" / "tools"))
import make_theme  # noqa: E402

SHEET = ROOT / "app" / "src" / "jvmMain" / "resources" / "assets" / "app.css"


class ApplicationThemeTest(unittest.TestCase):
    def test_stylesheet_reads_only_tokens(self):
        """application-theme R5: the application's stylesheet writes no colour, length or font, and every token it reads is one of the suite."""
        text = SHEET.read_text(encoding="utf-8")
        self.assertEqual([], make_theme.literals(text))
        tokens = json.loads((ROOT / "wip" / "theme" / "tokens.json").read_text(encoding="utf-8"))
        known = set(tokens["color"]) | set(tokens["value"])
        read = set(re.findall(r"var\(--([a-z0-9-]+)", text))
        self.assertEqual(set(), read - known)
        self.assertGreater(len(read), 20)
        # A value written in the sheet is found, with its line.
        self.assertEqual([(1, "color: #123456")], make_theme.literals("p { color: #123456; }"))

    def test_pages_write_no_style_of_their_own(self):
        """application-theme R5: only what a copy takes writes inline styles, and the two drawings take their size from the stylesheet."""
        copies = {"LinkExports.kt", "ThemesPage.kt", "ToDoView.kt"}
        pages = (ROOT / "app" / "src" / "jvmMain" / "kotlin").rglob("*.kt")
        styled = {page.name for page in pages if re.search(r'\bstyle = "|\["style"\]', page.read_text(encoding="utf-8"))}
        self.assertEqual(set(), styled - copies)
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        for selector in (".dashboard svg", "td > svg"):
            sizes = [dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for found, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet) if found.strip() == selector]
            self.assertEqual(["100%"], [size["width"] for size in sizes if "width" in size], selector)
            self.assertTrue(any(size.get("height", "").startswith(("var(", "calc(var(")) for size in sizes), selector)

    def test_documents_type_no_colour(self):
        """application-theme R14: no source of the application types a colour in a style; the one colour written is the default of a theme label, which is data."""
        colour = re.compile(r"#[0-9A-Fa-f]{6}\b|(?:color|background|border[a-z-]*)\s*:[^;\"]*#[0-9A-Fa-f]{3}\b")
        typed = {}
        for module in ("app", "reports"):
            for source in (ROOT / module / "src" / "jvmMain" / "kotlin").rglob("*.kt"):
                found = [line.strip() for line in source.read_text(encoding="utf-8").splitlines() if colour.search(line) and "Regex(" not in line]
                if found:
                    typed[source.name] = found
        self.assertEqual({"ThemesPage.kt": ['private const val THEME_COLOR = "#6699cc"']}, typed)

    def test_navigation_rows_come_from_the_theme(self):
        """application-theme R5: the two rows of the navigation are components of the suite theme at the pin, and the application's stylesheet only draws the line under them."""
        theme = (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8")
        for selector in (".tabs ul, .subtabs ul", ".tabs a[aria-current]", ".subtabs a[aria-current]", '.tabs [aria-disabled="true"]'):
            self.assertIn(selector, theme)
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = [(selector.strip(), body) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet) if re.search(r"\.(?:sub)?tabs\b", selector)]
        self.assertEqual([".app-bar > .subtabs, .app-row:not(:has(+ .subtabs))"], [selector for selector, _ in rules])
        self.assertEqual(["border-bottom"], re.findall(r"([a-z-]+)\s*:", rules[0][1]))

    def test_cards_have_an_edge(self):
        """application-theme R5: the card of a table and a group of fields have the hairline edge of the theme's cards, and a table the header and the rules of the theme's."""
        theme = re.sub(r"/\*.*?\*/", "", (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8"), flags=re.DOTALL)
        edge = re.search(r"\.card \{[^}]*box-shadow: ([^;]+);", theme).group(1)
        self.assertEqual("0 0 0 var(--line-width) var(--hairline)", edge)
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = {}
        for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet):
            rules.setdefault(selector.strip(), {}).update(re.findall(r"([a-z-]+):\s*([^;]+);", body))
        for card in ("table:not([style])", "fieldset"):
            self.assertEqual(edge, rules[card]["box-shadow"], card)
            self.assertEqual("var(--card)", rules[card]["background"], card)
        # The header and the rules between rows are those of the theme's data table.
        header = dict(re.findall(r"([a-z-]+):\s*([^;]+);", re.search(r"\.data thead th \{([^}]*)\}", theme).group(1)))
        ours = rules["table:not([style]) thead th"]
        for name in ("background", "font-weight", "color"):
            self.assertEqual(header[name], ours[name], name)
        self.assertEqual(re.search(r"\.data tbody tr \+ tr > \* \{([^}]*)\}", theme).group(1).strip(), "border-top: " + rules["table:not([style]) tbody tr + tr > *"]["border-top"] + ";")

    def test_narrow_screen_keeps_a_table_in_its_card(self):
        """application-theme R5: under 40rem a table scrolls sideways inside its card, but for a table with inline styles, whose block scrolls as a whole."""
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        block = re.search(r"@media \(max-width: 40rem\) \{((?:[^{}]*\{[^{}]*\})+)\s*\}", sheet).group(1)
        narrow = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", block)}
        self.assertEqual({"display": "block", "max-width": "100%", "overflow-x": "auto"}, narrow["table:not([style])"])
        self.assertEqual({"overflow-x": "auto"}, narrow["#plan-copy, #release-copy"])
        self.assertEqual(2, len(narrow))
        self.assertRegex(sheet, r"label \{[^}]*max-width: 100%;")

    def test_title_and_buttons_wrap(self):
        """application-theme R10: the title and its buttons share a row that wraps, and the buttons wrap among themselves."""
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet)}
        for selector in (".title-row", ".actions"):
            self.assertEqual("flex", rules[selector]["display"], selector)
            self.assertEqual("wrap", rules[selector]["flex-wrap"], selector)
        self.assertEqual("space-between", rules[".title-row"]["justify-content"])
        # The form of "Refresh" brings no margin of its own among the buttons.
        self.assertEqual({"margin": "0"}, rules[".actions > form"])

    def test_filters_wrap(self):
        """application-theme R12: the filters share a line that wraps, the forms of a line of several forms are its pieces, the labels of a row wrap in their cell, and a day stays on one line."""
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet)}
        self.assertEqual("flex", rules[".filters"]["display"])
        self.assertEqual("wrap", rules[".filters"]["flex-wrap"])
        self.assertEqual("wrap", rules[".chips"]["flex-wrap"])
        self.assertEqual({"white-space": "nowrap"}, rules["td .mono"])
        # The segments of a row touch: the margin between two buttons of the application is not theirs.
        self.assertEqual({"margin-left": "0"}, rules[".segmented button + button"])
        # A hidden button stays hidden, whatever the rule of the buttons says of their display.
        self.assertEqual({"display": "none"}, rules["button[hidden]"])
        # A line made of several forms: each form is one piece of it, without a margin of its own.
        self.assertEqual({"margin": "0"}, rules[".filters > form, .filters > form > p"])

    def test_menu_opens_over_what_follows(self):
        """application-theme R13: the panel of a menu is drawn over what follows, above the header of a table, at the end of the line for the menu of a row, and inside its cell on a narrow screen."""
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet)}
        self.assertEqual("relative", rules[".menu"]["position"])
        panel = rules[".menu > div"]
        self.assertEqual(("absolute", "100%", "0"), (panel["position"], panel["top"], panel["left"]))
        self.assertEqual("auto", panel["overflow-y"])
        # Above the header of a table, which is sticky with an order of its own, here and in the theme.
        headers = [int(order) for order in re.findall(r"position: sticky;[^}]*?z-index: (\d+);", sheet + (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8"))]
        self.assertTrue(headers)
        self.assertGreater(int(panel["z-index"]), max(headers))
        self.assertEqual({"left": "auto", "right": "0", "max-height": "none"}, rules[".menu-end > div"])
        # The name of a filter is drawn as a field, with the mark that a flex box takes from a summary.
        self.assertEqual("flex", rules[".filters .menu > summary"]["display"])
        self.assertIn("content", rules[".filters .menu > summary::after"])
        narrow = re.search(r"@media \(max-width: 40rem\) \{ td \.menu > div \{([^}]*)\} \}", sheet).group(1)
        self.assertIn("position: static;", narrow)

    def test_method_under_the_figures(self):
        """application-theme R11: what the figures of a card rest on stands under them, after a separator; the numbers of a row stand on one line, and a card of state is as wide as a text."""
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet)}
        self.assertEqual("var(--line-width) solid var(--separator)", rules[".method"]["border-top"])
        self.assertEqual("var(--measure)", rules[".method p"]["max-width"])
        # A day shown as a figure is never cut in two, and takes two columns on a narrow screen.
        self.assertEqual("nowrap", rules[".figures .figure-day"]["white-space"])
        self.assertIn("@media (max-width: 40rem) { .figures > div:has(.figure-day) { grid-column: span 2; } }", sheet)
        # The theme stacks a figure from its end: packed the other way, the numbers of a row stand on one line.
        self.assertEqual({"justify-content": "flex-end"}, rules[".figures > div"])
        # A card that says a state in words is as wide as a text.
        self.assertEqual({"max-width": "var(--measure)"}, rules[".state"])


if __name__ == "__main__":
    unittest.main()
