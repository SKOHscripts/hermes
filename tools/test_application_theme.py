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


def SHEET_TEXT():
    """The application's stylesheet, without its comments."""
    return re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)


def THEME():
    """The components of the suite theme at the pin, without their comments."""
    return re.sub(r"/\*.*?\*/", "", (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8"), flags=re.DOTALL)


def TOKENS():
    """The values of the suite theme at the pin, by name."""
    return json.loads((ROOT / "wip" / "theme" / "tokens.json").read_text(encoding="utf-8"))["value"]


def _split(sheet):
    """The rules of a sheet outside its conditional blocks, as text, and the blocks by their condition."""
    blocks = {}

    def take(match):
        blocks.setdefault((match.group(1), match.group(2).strip()), []).append(match.group(3))
        return ""

    plain = re.sub(r"@(media|container) ([^{]+)\{((?:[^{}]*\{[^{}]*\})+)\s*\}", take, sheet)
    return plain, blocks


def _rules(text):
    rules = {}
    for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", text):
        rules.setdefault(" ".join(selector.split()), {}).update(re.findall(r"([a-z-]+):\s*([^;]+);", body))
    return rules


def RULES():
    """The rules of the application's stylesheet that hold at every width, by selector."""
    return _rules(_split(SHEET_TEXT())[0])


def MEDIA():
    """The text of each media block of the application's stylesheet, by its condition."""
    return {condition: "".join(bodies) for (kind, condition), bodies in _split(SHEET_TEXT())[1].items() if kind == "media"}


def CONTAINERS():
    """The rules of each container block of the application's stylesheet, by its condition."""
    return {condition: _rules("".join(bodies)) for (kind, condition), bodies in _split(SHEET_TEXT())[1].items() if kind == "container"}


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
        """application-theme R5: the two rows of the navigation are components of the suite theme at the pin, and the application's stylesheet only draws the line under the second and the colours of the first on the band."""
        theme = (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8")
        for selector in (".tabs ul, .subtabs ul", ".tabs a[aria-current]", ".subtabs a[aria-current]", '.tabs [aria-disabled="true"]'):
            self.assertIn(selector, theme)
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = [(selector.strip(), body) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet) if re.search(r"\.(?:sub)?tabs\b", selector)]
        self.assertEqual(
            [".app-bar > .subtabs", ".app-band .tabs li > *", ".app-band .tabs a:hover", ".app-band .tabs a[aria-current]"], [selector for selector, _ in rules],
        )
        self.assertEqual(["border-bottom"], re.findall(r"([a-z-]+)\s*:", rules[0][1]))
        # On the band (R24) a heading takes a colour, and the current one its line: nothing of their layout.
        for _, body in rules[1:]:
            self.assertEqual(set(), set(re.findall(r"([a-z-]+)\s*:", body)) - {"color", "box-shadow"})

    def test_cards_have_an_edge(self):
        """application-theme R5: the card of a table is the theme's, with its hairline edge, a group of fields has the same edge, and a table the header and the rules of the theme's."""
        theme = THEME()
        edge = re.search(r"\.card \{[^}]*box-shadow: ([^;]+);", theme).group(1)
        self.assertEqual("0 0 0 var(--line-width) var(--hairline)", edge)
        # The card of a table comes from the theme, which gives it its colour, its corners, its edge and its scroll.
        card = dict(re.findall(r"([a-z-]+):\s*([^;]+);", re.search(r"\.table-card \{([^}]*)\}", theme).group(1)))
        self.assertEqual((edge, "var(--card)", "auto"), (card["box-shadow"], card["background"], card["overflow"]))
        rules = RULES()
        self.assertNotIn("box-shadow", rules[".table-card"])
        self.assertEqual(edge, rules["fieldset"]["box-shadow"])
        self.assertEqual("var(--card)", rules["fieldset"]["background"])
        # The header and the rules between rows are those of the theme's data table.
        header = dict(re.findall(r"([a-z-]+):\s*([^;]+);", re.search(r"\.data thead th \{([^}]*)\}", theme).group(1)))
        ours = rules[".table-card thead th"]
        for name in ("background", "font-weight", "color", "font-size", "border-bottom"):
            self.assertEqual(header[name], ours[name], name)
        self.assertEqual(re.search(r"\.data tbody tr \+ tr > \* \{([^}]*)\}", theme).group(1).strip(), "border-top: " + rules[".table-card tbody tr + tr > *"]["border-top"] + ";")
        # No rule is left for a table outside a card: a table of data is always in one (R17).
        self.assertEqual([], [selector for selector in rules if selector.startswith("table")])

    def test_table_scrolls_in_its_card(self):
        """application-theme R17: a table too wide scrolls in its card, which keeps the header and the first column in view, is no taller than the window and shows that more follows; a card that fits leaves the scroll to the page, and a block that a copy takes scrolls as a whole."""
        rules = RULES()
        card = rules[".table-card"]
        # The scroll is the theme's (overflow: auto); the card is the positioned container that the widths of R16 read.
        self.assertEqual(("relative", "table / inline-size", "var(--table-max-height-app)"), (card["position"], card["container"], card["max-height"]))
        self.assertNotIn("overflow", card)
        self.assertEqual("100dvh", TOKENS()["table-max-height-app"])
        # The shade on the right edge stays while the card scrolls; the patch that hides it moves with the table.
        self.assertRegex(card["background"], r"var\(--scroll-cue-patch\) 100% no-repeat local,\s+linear-gradient\(to left, var\(--scroll-cue\), transparent\) right / var\(--scroll-cue-width\) 100% no-repeat scroll,\s+var\(--card\)$")
        # A card whose table fits, which the script marks, does not scroll: its header sticks to the window.
        self.assertEqual({"overflow": "visible", "max-height": "none", "background": "var(--card)"}, rules[".table-card[data-fits]"])
        header = rules[".table-card thead th"]
        self.assertEqual(("sticky", "0", "2"), (header["position"], header["top"], header["z-index"]))
        # The first column, and the number that follows a box, stay in view while the card scrolls sideways.
        first = ".table-card:not([data-fits]) tr > :first-child, .table-card:not([data-fits]) tr > .col-check + .col-key"
        self.assertEqual({"position": "sticky", "left": "0", "z-index": "1", "background": "var(--card)"}, rules[first])
        self.assertEqual({"left": "var(--col-check)"}, rules[".table-card:not([data-fits]) tr > .col-check + .col-key"])
        corner = ".table-card:not([data-fits]) thead tr > :first-child, .table-card:not([data-fits]) thead tr > .col-check + .col-key"
        self.assertEqual({"z-index": "3", "background": "var(--sunken)"}, rules[corner])
        # The page itself never takes the scroll of a copy, at any width.
        self.assertEqual("auto", rules["#plan-copy, #release-copy"]["overflow-x"])
        self.assertNotIn("#plan-copy", "".join(MEDIA().values()))
        self.assertRegex(SHEET_TEXT(), r"label \{[^}]*max-width: 100%;")
        # The script marks a card whose table fits, when it loads and when the card or the table changes size.
        script = (SHEET.parent / "app.js").read_text(encoding="utf-8")
        for part in ('querySelectorAll(".table-card")', "new ResizeObserver(", "table.offsetWidth <= card.clientWidth + 1", '"data-fits"'):
            self.assertIn(part, script)

    def test_columns_by_kind(self):
        """application-theme R15: each kind of column has its rule and its least width from the tokens, a header wraps on the last line of its row, a cell has the padding of the token, and a long chip is cut."""
        rules, tokens = RULES(), TOKENS()
        self.assertEqual({"min-width": "var(--col-main-min)", "overflow-wrap": "anywhere"}, rules[":is(th, td).col-main"])
        self.assertEqual({"width": "1%", "white-space": "nowrap"}, rules[".col-check, .col-key, .col-state, .col-number, .col-actions"])
        self.assertEqual({"width": "var(--col-check)"}, rules[".col-check"])
        self.assertEqual({"text-align": "right", "font-variant-numeric": "tabular-nums"}, rules[".table-card :is(th, td).col-number"])
        for kind, token in (("date", "col-date"), ("text", "col-text"), ("labels", "col-labels-min"), ("progress", "col-progress")):
            self.assertEqual({"min-width": f"var(--{token})"}, rules[f".col-{kind}"], kind)
        self.assertEqual({"min-width": "min(var(--col-controls), var(--col-controls-share))"}, rules[".col-controls"])
        expected = {"col-main-min": "16rem", "col-date": "6rem", "col-text": "9rem", "col-labels-min": "12rem", "col-progress": "9rem", "col-controls": "20rem",
                    "col-controls-share": "48cqi", "chip-max": "16rem", "bar-min": "3rem", "cell-pad-x": "var(--space-2)"}
        self.assertEqual(expected, {name: tokens[name] for name in expected})
        self.assertEqual("8px", tokens["space-2"])
        # Every kind that the pages write has a rule.
        kinds = re.findall(r"^    ([A-Z]+)[,;]$", (ROOT / "app" / "src" / "jvmMain" / "kotlin" / "com" / "skohscripts" / "hermes" / "app" / "Tables.kt").read_text(encoding="utf-8"), flags=re.MULTILINE)
        self.assertEqual(11, len(kinds))
        for kind in kinds:
            self.assertTrue(any(re.search(rf"\.col-{kind.lower()}\b", selector) for selector in rules), kind)
        # A header wraps and stands on the last line; a cell has the padding of the token on each side.
        header = rules[".table-card thead th"]
        self.assertEqual(("normal", "bottom"), (header["white-space"], header["vertical-align"]))
        self.assertEqual("var(--space-2) var(--cell-pad-x)", rules[".table-card :is(th, td)"]["padding"])
        # A chip is cut at its limit, or at the width of its cell, and the chips never widen their column.
        chip = rules[":is(.col-labels, .folded-labels, .control) .chip"]
        self.assertEqual(("min(100%, var(--chip-max))", "hidden", "ellipsis"), (chip["max-width"], chip["overflow"], chip["text-overflow"]))
        self.assertEqual({"display": "flex", "width": "0", "min-width": "100%"}, rules[":is(.col-labels, .folded-labels) > .chips"])
        # The bar takes the room, its percentage keeps its own; the fields of a row wrap, each under its name.
        self.assertEqual("1 1 var(--bar-min)", rules[".bar > progress"]["flex"])
        self.assertEqual("nowrap", rules[".bar-value"]["white-space"])
        self.assertEqual("wrap", rules[".controls"]["flex-wrap"])
        self.assertEqual(("grid", "var(--control-max)"), (rules[".control"]["display"], rules[".control"]["max-width"]))
        # The forms of a row, closed, take no room in the width of their column.
        self.assertEqual({"display": "none"}, rules["td details:not([open]) > :not(summary)"])

    def test_columns_fold_under_the_widths_of_the_tokens(self):
        """application-theme R16: under the width of each token a rank is hidden and its line shown, never both; the main column and the comfort widths give way as the card narrows, and a row with fields becomes a block."""
        rules, tokens = RULES(), TOKENS()
        # Outside a query no line is drawn: the value is in its column.
        self.assertEqual("none", rules[".folded > span"]["display"])
        blocks = CONTAINERS()
        self.assertEqual({f"table (width < {tokens[f'fold-{rank}']})" for rank in (5, 4, 3, 2)}, set(blocks))
        self.assertEqual(["96rem", "76rem", "56rem", "36rem"], [tokens[f"fold-{rank}"] for rank in (5, 4, 3, 2)])
        for rank in (5, 4, 3, 2):
            block = blocks[f"table (width < {tokens[f'fold-{rank}']})"]
            self.assertEqual({"display": "none"}, block[f".fold-{rank}"], rank)
            self.assertEqual({"display": "inline-block"}, block[f".folded > .folded-{rank}"], rank)
            self.assertEqual({"display": "block"}, block[f".folded > .folded-labels.folded-{rank}"], rank)
            # A query touches its own rank alone.
            self.assertEqual([], [selector for selector in block for other in (5, 4, 3, 2) if other != rank and re.search(rf"fold(?:ed)?-{other}\b", selector)], rank)
        narrow, narrowest = blocks["table (width < 56rem)"], blocks["table (width < 36rem)"]
        self.assertEqual({"min-width": "var(--col-main-min-3)"}, narrow[":is(th, td).col-main"])
        self.assertEqual({"min-width": "0"}, narrow[".col-text, .col-progress"])
        self.assertEqual({"min-width": "var(--col-main-min-2)"}, narrowest[":is(th, td).col-main"])
        self.assertEqual(("12rem", "8rem"), (tokens["col-main-min-3"], tokens["col-main-min-2"]))
        # Under the last width the percentage alone tells the progress, and a row with fields is a block without a header.
        self.assertEqual({"display": "none"}, narrowest[".bar > progress"])
        self.assertEqual({"display": "block"}, narrowest['.table-card:has(.col-controls) :is(table, caption, tbody, tr, td:not([class*="fold-"]))'])
        self.assertEqual({"display": "none"}, narrowest[".table-card:has(.col-controls) thead"])
        # The chips of the labels come last, on a line of their own, and what stood under a value follows it.
        self.assertIn("margin", rules[".folded > .folded-labels"])
        self.assertEqual({"display": "none"}, rules[".folded br"])

    def test_wide_pages(self):
        """application-theme R18: a page marked wide takes the wide maximum, and past the width of the other pages its figures stay together."""
        rules, tokens = RULES(), TOKENS()
        self.assertEqual({"max-width": "var(--page-max-data)"}, rules["body.page-data"])
        self.assertEqual(("76rem", "100rem"), (tokens["page-max"], tokens["page-max-data"]))
        wide = MEDIA()[f"(min-width: {tokens['page-max']})"]
        figures = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", wide)}
        self.assertEqual({"display": "flex", "flex-wrap": "wrap"}, figures[".page-data .figures"])
        self.assertEqual({"flex": "1 1 var(--figure-min)", "max-width": "var(--figure-max)"}, figures[".page-data .figures > div"])
        self.assertEqual(("7rem", "14rem"), (tokens["figure-min"], tokens["figure-max"]))

    def test_forms_on_a_grid(self):
        """application-theme R19: the names of a form stand in one column and its fields in the next, a field is as wide as what it holds, the name goes over its field on a narrow screen, the fields of a change of several rows stand side by side, a field in a cell takes its column, and the search takes the room of its line with "Filter" beside it."""
        rules, tokens = RULES(), TOKENS()
        field = ':is(input:not([type="checkbox"], [type="radio"]), select, textarea)'
        row = f"form p > label:has(> {field}):not(.filters *, td *)"
        # The names in a column of the token, the fields in the next; the filters and the forms of a row keep their layout.
        self.assertEqual(("grid", "var(--label-col) minmax(0, 1fr)", "start"), (rules[row]["display"], rules[row]["grid-template-columns"], rules[row]["justify-items"]))
        self.assertEqual("14rem", tokens["label-col"])
        # A box that follows a field starts where the fields do.
        self.assertEqual({"margin-left": "calc(var(--label-col) + var(--space-4))"}, rules[f'{row} + label:has(> [type="checkbox"])'])
        # A field is as wide as what it holds, and never wider than its line.
        self.assertEqual({"width": "var(--field-m)"}, rules['input:is([type="text"], [type="password"], [type="search"])'])
        self.assertEqual({"width": "var(--field-s)"}, rules['input:is([type="date"], [type="number"])'])
        self.assertEqual({"width": "var(--field-l)"}, rules["input[size], select[multiple], textarea"])
        self.assertEqual({"min-width": "min(100%, var(--field-list-min))"}, rules["form p > label:has(> select:not([multiple])):not(.filters *, td *) > select"])
        self.assertEqual("100%", rules['input:not([type="checkbox"], [type="radio"], [type="hidden"], [type="file"]), select, textarea']["max-width"])
        self.assertEqual(("6rem", "10rem", "24rem", "40rem", "8rem"), tuple(tokens[name] for name in ("field-xs", "field-s", "field-m", "field-l", "field-list-min")))
        # Under 40rem the name stands over its field, and the box under them.
        narrow = _rules(MEDIA()["(max-width: 40rem)"])
        self.assertEqual({"grid-template-columns": "minmax(0, 1fr)"}, narrow[row])
        self.assertEqual({"margin-left": "0"}, narrow[f'{row} + label:has(> [type="checkbox"])'])
        # The fields of a change of several rows: columns of the token at least, each field under its name and as wide as its column.
        several = "fieldset p:has(> label + label)"
        self.assertEqual(("grid", "repeat(auto-fill, minmax(min(100%, var(--field-col-min)), 1fr))"), (rules[f"{several}:not(td *)"]["display"], rules[f"{several}:not(td *)"]["grid-template-columns"]))
        self.assertEqual({"grid-template-columns": "minmax(0, 1fr)"}, rules[f"{several} > label:has(> {field}):not(.filters *, td *)"])
        self.assertEqual({"width": "100%"}, rules[f'{several}:not(td *) > label > :is(input:not([type="checkbox"], [type="radio"]), select)'])
        self.assertEqual("18rem", tokens["field-col-min"])
        # A field in a cell is as wide as its column, a rank or a weight asks for little, and the fields of a form opened in a cell stand under their names.
        self.assertEqual({"width": "100%", "min-width": "var(--field-cell-min)"}, rules[f"td > {field}"])
        self.assertEqual({"width": "var(--field-xs)"}, rules['td:has(> input[type="number"])'])
        self.assertEqual("minmax(min-content, 1fr)", rules[f"td form label:has(> {field})"]["grid-template-columns"])
        self.assertEqual({"width": "100%", "min-width": "min(var(--control-max), var(--col-controls-share))"}, rules[f"td form label > {field}"])
        # The search takes what the line has left, from the token up to the width of a name, and its button never leaves it.
        send = rules[".filters-send"]
        self.assertEqual(("inline-flex", "1 1 var(--search-min)", "var(--field-m)"), (send["display"], send["flex"], send["max-width"]))
        self.assertEqual("14rem", tokens["search-min"])
        self.assertEqual("1 1 auto", rules[".filters-send > input"]["flex"])
        page = (ROOT / "app" / "src" / "jvmMain" / "kotlin" / "com" / "skohscripts" / "hermes" / "app" / "BacklogPage.kt").read_text(encoding="utf-8")
        self.assertRegex(page, r'span\("filters-send"\) \{\s+input\(InputType\.search, name = "search"\)')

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
        """application-theme R12: the filters share a line that wraps, as the segments of a row do, the forms of a line of several forms are its pieces, the labels of a row wrap in their cell, and a day stays on one line."""
        sheet = re.sub(r"/\*.*?\*/", "", SHEET.read_text(encoding="utf-8"), flags=re.DOTALL)
        rules = {selector.strip(): dict(re.findall(r"([a-z-]+):\s*([^;]+);", body)) for selector, body in re.findall(r"([^{}]+)\{([^{}]*)\}", sheet)}
        self.assertEqual("flex", rules[".filters"]["display"])
        self.assertEqual("wrap", rules[".filters"]["flex-wrap"])
        self.assertEqual("wrap", rules[".chips"]["flex-wrap"])
        self.assertEqual({"white-space": "nowrap"}, rules["td .mono"])
        # The profile gives the segments of "Categorise": five of them are wider than a page of 360 px.
        self.assertEqual({"flex-wrap": "wrap"}, rules[".segmented"])
        # The segments of a row touch: the margin between two buttons of the application is not theirs.
        self.assertEqual({"margin-left": "0"}, rules[".segmented button + button"])
        # A hidden button stays hidden, whatever the rule of the buttons says of their display.
        self.assertEqual({"display": "none"}, rules["button[hidden]"])
        # A line made of several forms: each form is one piece of it, without a margin of its own.
        self.assertEqual({"margin": "0"}, rules[".filters > form, .filters > form > p"])

    def test_menu_opens_over_what_follows(self):
        """application-theme R13: the panel of a menu is drawn over what follows, above the header of a table, at the end of the line for the menu of a row, inside its cell in a card that scrolls, and on a phone under a name that has its own line."""
        sheet, rules = SHEET_TEXT(), RULES()
        self.assertEqual("relative", rules[".menu"]["position"])
        panel = rules[".menu > div"]
        self.assertEqual(("absolute", "100%", "0"), (panel["position"], panel["top"], panel["left"]))
        self.assertEqual("auto", panel["overflow-y"])
        # Above the header of a table, which is sticky with an order of its own, here and in the theme.
        headers = [int(order) for order in re.findall(r"position: sticky;[^}]*?z-index: (\d+);", sheet + (ROOT / "wip" / "tools" / "suite" / "theme.css").read_text(encoding="utf-8"))]
        self.assertTrue(headers)
        self.assertGreater(int(panel["z-index"]), max(headers))
        self.assertEqual({"left": "auto", "right": "0", "max-height": "none"}, rules[".menu-end > div"])
        self.assertEqual({"max-width": "min(var(--card-min), 100%)"}, rules["li .menu > div"])
        # The name of the menu of a row is a word in the colour of a link, without the mark of a folded part.
        self.assertEqual({"list-style": "none", "color": "var(--accent)"}, rules["td .menu > summary"])
        self.assertEqual({"display": "none"}, rules["td .menu > summary::-webkit-details-marker"])
        # The name of a filter is drawn as a field, with the mark that a flex box takes from a summary.
        self.assertEqual("flex", rules[".filters .menu > summary"]["display"])
        self.assertIn("content", rules[".filters .menu > summary::after"])
        # In a card that scrolls the panel would be cut: it opens in its cell there, and over the page in a card that fits.
        self.assertEqual("static", RULES()[".table-card:not([data-fits]) td .menu > div"]["position"])
        # On a phone, a panel under a name that ends a line of the filters would widen the page.
        phone = _rules(MEDIA()["(max-width: 40rem)"])
        self.assertEqual({"flex": "1 0 100%"}, phone[".filters .menu"])
        self.assertEqual({"max-width": "100%"}, phone[".filters .menu > div"])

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

    def test_type_by_role(self):
        """application-theme R20: each role of a text has its size, its line, its weight and its colour from the tokens, the monospace its figures of one width and the size of a note around it, and a phone its title and its fields."""
        rules, media, tokens = RULES(), MEDIA(), TOKENS()

        def look(selector):
            rule = next(body for name, body in rules.items() if selector in [part.strip() for part in name.split(",")] and "font-size" in body)
            size, line = rule["font-size"], rule["line-height"]
            return (tokens[size[6:-1]], tokens[line[6:-1]], tokens[rule["font-weight"][6:-1]], rule["color"])

        roles = {
            ".table-card caption": ("14px", "20px", 600, "var(--text)"),
            ".table-card thead th": ("12px", "16px", 600, "var(--text-2)"),
            ".table-card td": ("14px", "20px", 400, "var(--text)"),
            ".sub": ("12px", "18px", 400, "var(--text-2)"),
            ".folded": ("12px", "18px", 400, "var(--text-2)"),
            ".note": ("12px", "18px", 400, "var(--text-2)"),
            ".method p": ("12px", "18px", 400, "var(--text-2)"),
            ".setting > small": ("12px", "18px", 400, "var(--text-2)"),
            ".empty": ("14px", "20px", 400, "var(--text-2)"),
            "label": ("14px", "20px", 500, "var(--text)"),
            ".qualifier": ("12px", "16px", 400, "var(--text-2)"),
            ".setting code": ("14px", "20px", 700, "var(--text)"),
        }
        for selector, expected in roles.items():
            self.assertEqual(expected, tuple(str(part) if isinstance(expected[i], str) else int(part) for i, part in enumerate(look(selector))), selector)
        # The cell that names its row is a half step stronger, and the name of a choice beside its box is not.
        self.assertEqual({"font-weight": "var(--weight-medium)"}, rules[".table-card td.col-main"])
        self.assertEqual("tabular-nums", rules[".table-card td"]["font-variant-numeric"])
        self.assertEqual(
            {"font-weight": "var(--weight-regular)"},
            rules['label:has(> input:is([type="checkbox"], [type="radio"])), label :is(input, select, textarea)'],
        )
        # A line under a value is a block with its own line; the break written before it is not drawn.
        self.assertEqual({"display": "block"}, rules[".sub"])
        self.assertEqual({"display": "none"}, rules["br:has(+ .sub)"])
        # The monospace: figures of one width, and the size of the text around it wherever that text is at 12 px.
        self.assertEqual({"font-variant-numeric": "tabular-nums"}, rules[".mono, code, kbd"])
        inside = next(name for name, body in rules.items() if body == {"font-size": "var(--type-mono-in-note)"})
        for role in [".sub", ".folded", ".note", ".method", "small", "thead", ".chip", ".qualifier"]:
            self.assertIn(role, re.match(r":is\((.*?)\) :is\(\.mono, code, kbd\)$", inside).group(1).split(", "))
        self.assertEqual("1em", tokens["type-mono-in-note"])
        # Under 40rem: the title one step down, and a field at 16 px.
        phone = _rules(media["(max-width: 40rem)"])
        self.assertEqual(
            {"font-size": "var(--type-headline-s)", "line-height": "var(--line-headline-s)", "font-weight": "var(--weight-bold)"}, phone["h1"],
        )
        self.assertEqual(("24px", "32px"), (tokens["type-headline-s"], tokens["line-headline-s"]))
        field = phone['input:not([type="checkbox"], [type="radio"], [type="hidden"], [type="file"]), select, textarea']
        self.assertEqual({"font-size": "var(--type-body-l)", "line-height": "var(--line-body-l)"}, field)
        self.assertEqual(("16px", "24px"), (tokens["type-body-l"], tokens["line-body-l"]))
        # No size under 12 px, no upper case and no italic of the page's own.
        sizes = {value[6:-1] for value in re.findall(r"font-size:\s*([^;]+);", SHEET_TEXT())}
        self.assertEqual(set(), {name for name in sizes if tokens[name].endswith("px") and int(tokens[name][:-2]) < 12})
        self.assertNotRegex(SHEET_TEXT(), r"text-transform|font-style|font-variant-caps")
        # The check in a browser lists a text drawn under 12 px.
        check = (ROOT / "tools" / "layout_check.mjs").read_text(encoding="utf-8")
        self.assertIn("size < 12", check)
        self.assertIn('closest("#plan-copy, #release-copy, table[style], svg', check)

    def test_quiet_values_and_label_tags(self):
        """application-theme R21: a value that says nothing is in the secondary colour, a label is a tag on the set-in ground with a hairline ring, its scope quiet, and no chip but the three states has a hue."""
        rules = RULES()
        self.assertEqual({"color": "var(--text-2)"}, rules[".zero, .figure.zero, .table-card td.zero"])
        self.assertEqual(
            {"background": "var(--sunken)", "color": "var(--text)", "box-shadow": "inset 0 0 0 var(--line-width) var(--hairline)"},
            rules[".chip-label"],
        )
        self.assertEqual({"color": "var(--text-2)"}, rules[".chip-label .scope"])
        self.assertEqual({"background": "var(--card)"}, rules["tr:hover .chip-label"])
        # The application's stylesheet gives a chip no colour but the neutral ones of the tag.
        neutral = {"sunken", "card", "text", "text-2", "hairline", "line-width"}
        # On the band an outlined chip has the two whites of the band, which are no hue either (R24).
        on_band = {"on-brand", "on-brand-2", "line-width"}
        for selector, body in rules.items():
            # The sentence of a state (R31) is a panel that floats beside its chip, not its colour.
            if ".chip" in selector and not selector.endswith("::after"):
                read = set(re.findall(r"var\(--([a-z0-9-]+)", " ".join(value for name, value in body.items() if name in ("background", "color", "box-shadow"))))
                self.assertEqual(set(), read - (on_band if selector == ".app-band .chip-short" else neutral), selector)
        # The pages write the three states, a value that falls short and the tag: never a chip of another hue of the theme.
        sources = "".join(path.read_text(encoding="utf-8") for path in (ROOT / "app" / "src" / "jvmMain" / "kotlin").rglob("*.kt"))
        self.assertEqual(set(), set(re.findall(r"chip-([a-z]+)", sources)) - {"label", "watch", "error", "done", "short"})
        tones = set(re.findall(r'\bchip\((?:[^()]|\([^()]*\))*, "([a-z]+)"\)', sources)) | set(re.findall(r'tone = "([a-z]+)"', sources))
        self.assertEqual(set(), tones - {"watch", "error", "done", "short"})
        self.assertGreaterEqual(tones, {"watch", "error", "done"})

    def test_dots_never_fill_a_chip(self):
        """application-theme R22: the dot of a theme is a mark of 8 px before its name, in one of five tokens or the secondary colour, and never the ground of what it marks."""
        rules, tokens = RULES(), TOKENS()
        dot = rules[".kind::before"]
        self.assertEqual(("var(--dot)", "var(--dot)", "var(--text-2)", '""'), (dot["width"], dot["height"], dot["background"], dot["content"]))
        self.assertEqual("8px", tokens["dot"])
        self.assertEqual("var(--radius-pill)", dot["border-radius"])
        for place in range(1, 6):
            self.assertEqual({"background": f"var(--kind-{place})"}, rules[f".kind-{place}::before"])
        self.assertNotIn(".kind-6::before", rules)
        # Nothing but the dot takes a colour of a theme: no ground, no text, no edge.
        for selector, body in rules.items():
            if "var(--kind-" in " ".join(body.values()):
                self.assertRegex(selector, r"^\.kind-[1-5]::before$")
        self.assertEqual([], [selector for selector in rules if ".kind" in selector and "::before" not in selector])
        colours = json.loads((ROOT / "wip" / "theme" / "tokens.json").read_text(encoding="utf-8"))["color"]
        self.assertEqual(5, len({colours[f"kind-{place}"]["light"] for place in range(1, 6)}))

    def test_bars_are_drawn_by_the_stylesheet(self):
        """application-theme R23: a bar is 6 px high and rounded, its track in the fill colour and its value neutral, for both engines, and only done, late and at risk give it a colour."""
        rules, tokens = RULES(), TOKENS()
        bar = rules["progress"]
        self.assertEqual(("none", "var(--bar-height)", "var(--radius-pill)", "var(--fill)", "0"), (bar["appearance"], bar["height"], bar["border-radius"], bar["background"], bar["border"]))
        self.assertEqual("6px", tokens["bar-height"])
        self.assertEqual({"background": "var(--fill)"}, rules["progress::-webkit-progress-bar"])
        value = {"background": "var(--text-2)", "border-radius": "var(--radius-pill)"}
        self.assertEqual(value, rules["progress::-webkit-progress-value"])
        self.assertEqual(value, rules["progress::-moz-progress-bar"])
        states = {"done": "green", "late": "red", "watch": "amber"}
        for state, colour in states.items():
            for engine in ("-webkit-progress-value", "-moz-progress-bar"):
                self.assertEqual({"background": f"var(--{colour})"}, rules[f"progress.{state}::{engine}"])
        # No other state, and an engine is never grouped with the other: an unknown one would void the rule.
        drawn = [selector for selector in rules if selector.startswith("progress")]
        self.assertEqual(4 + 2 * len(states), len(drawn), drawn)
        self.assertEqual([], [selector for selector in drawn if "," in selector])
        # With forced colours the bar of the browser comes back; the bar is still the element that says its value.
        self.assertEqual({"progress": {"appearance": "auto"}}, _rules(MEDIA()["(forced-colors: active)"]))
        tables = (ROOT / "app" / "src" / "jvmMain" / "kotlin" / "com" / "skohscripts" / "hermes" / "app" / "Tables.kt").read_text(encoding="utf-8")
        self.assertIn("progress(state?.css)", tables)
        self.assertEqual(["done", "late", "watch"], re.findall(r'[A-Z]+\("([a-z]+)"\)', tables.split("enum class BarState")[1].split("}")[0]))

    def test_band_of_the_header(self):
        """application-theme R24: the band has the deep blue of the suite to the edges of the window, the logo the size of the token, the name and the current heading in on-brand, the other headings and the session in on-brand-2, the button raised, the focus ring in on-brand, and the second row is left alone."""
        rules, tokens = RULES(), TOKENS()
        band = rules[".app-band"]
        self.assertEqual(("var(--brand)", "var(--on-brand-2)"), (band["background"], band["color"]))
        # The ground reaches the edges of the window by a shadow cut above and below: nothing is laid out wider than the page.
        # It is that of a layer under the band: the cut leaves out what the band shows over the page (R31).
        ground = rules[".app-band::before"]
        self.assertEqual(("0 0 0 100vmax var(--brand)", "inset(0 -100vmax)"), (ground["box-shadow"], ground["clip-path"]))
        self.assertEqual(("absolute", "0", "-1"), (ground["position"], ground["inset"], ground["z-index"]))
        self.assertFalse({"width", "margin", "margin-left", "margin-right", "clip-path", "box-shadow"} & set(band))
        self.assertEqual({"color": "var(--on-brand)"}, rules[".app-band .app-name"])
        self.assertEqual({"width": "var(--logo)", "height": "var(--logo)"}, rules[".app-name > img"])
        self.assertEqual({"color": "var(--on-brand-2)"}, rules[".app-band .tabs li > *"])
        self.assertEqual({"color": "var(--on-brand)"}, rules[".app-band .tabs a:hover"])
        self.assertEqual(
            {"color": "var(--on-brand)", "box-shadow": "inset 0 calc(-1 * var(--critical-bar)) 0 var(--on-brand)"},
            rules[".app-band .tabs a[aria-current]"],
        )
        self.assertEqual("3px", tokens["critical-bar"])
        self.assertEqual({"outline-color": "var(--on-brand)"}, rules[".app-band :focus-visible"])
        self.assertEqual({"color": "var(--on-brand-2)"}, rules[".app-band form, .app-band form > p"])
        self.assertEqual({"background": "var(--brand-raised)", "color": "var(--on-brand)"}, rules[".app-band button, .app-band button:hover"])
        # A greyed heading keeps the opacity of the theme: the sheet says nothing of it on the band.
        self.assertEqual([], [selector for selector in rules if "aria-disabled" in selector])
        self.assertIn('.tabs [aria-disabled="true"], .subtabs [aria-disabled="true"] { opacity: var(--press-opacity);', THEME())
        # A chip with an outline takes the colours of the band (R4): dark on dark would not be read; a tinted chip keeps its tint.
        self.assertEqual(
            {"color": "var(--on-brand)", "box-shadow": "inset 0 0 0 var(--line-width) var(--on-brand-2)"},
            rules[".app-band .chip-short"],
        )
        self.assertEqual([".app-band .chip-short"], [selector for selector in rules if selector.startswith(".app-band") and "chip" in selector])
        # The states of the header are in its first row; the sheet writes no note under the navigation any more.
        self.assertEqual("0", rules[".app-state"]["margin"])
        self.assertEqual([], [selector for selector in rules if ".app-bar > p" in selector or ".dry-run" in selector])
        # The second row and the page: no colour of the band, and no rule of the band reaches them.
        for selector, body in rules.items():
            if "brand" in " ".join(body.values()):
                self.assertTrue(selector.startswith(".app-band"), selector)
            if selector.startswith(".app-band"):
                self.assertNotIn("subtabs", selector)
        self.assertEqual({"border-bottom": "var(--line-width) solid var(--separator)"}, rules[".app-bar > .subtabs"])
        # The band is the same in both themes.
        colours = json.loads((ROOT / "wip" / "theme" / "tokens.json").read_text(encoding="utf-8"))["color"]
        for name in ("brand", "on-brand", "on-brand-2", "brand-raised"):
            self.assertEqual(colours[name]["light"], colours[name]["dark"], name)

    def test_header_on_a_phone(self):
        """application-theme R29: under 40rem the navigation comes after the states, each of its rows is one line that scrolls and fades at its end, which its last entry can leave, and the ring of an entry is drawn inside it."""
        phone = _rules(MEDIA()["(max-width: 40rem)"])
        self.assertEqual({"order": "1", "flex-basis": "100%"}, phone[".app-row > nav"])
        row, entries = phone[".app-bar nav"], phone[".app-bar nav > ul"]
        self.assertEqual("auto", row["overflow-x"])
        self.assertEqual("linear-gradient(to left, transparent, var(--text) var(--space-6))", row["mask-image"])
        self.assertEqual({"flex-wrap": "nowrap", "width": "max-content", "padding-right": "var(--space-6)"}, entries)
        self.assertEqual({"outline-offset": "calc(-1 * var(--focus-width))"}, phone[".app-bar nav :focus-visible"])

    def test_filters_fold_on_a_phone(self):
        """application-theme R30: the box and the name of the filters are drawn under 40rem only, where the fields are hidden until the box is ticked; the ring of the box is drawn around its name."""
        self.assertEqual({"display": "none"}, RULES()[".filters-box, .filters-name"])
        phone = _rules(MEDIA()["(max-width: 40rem)"])
        self.assertEqual({"display": "none"}, phone[".filters-box:not(:checked) ~ :is(label:not(.filters-name), .menu, .filters-send)"])
        self.assertEqual("inset(50%)", phone[".filters-box"]["clip-path"])
        self.assertIn("outline", phone[".filters-box:focus-visible + .filters-name"])

    def test_sentence_of_a_state_on_focus(self):
        """application-theme R31: a state of the header that has the focus of the keyboard draws its title under it, over the page, never wider than the window."""
        sentence = RULES()[".app-state > .chip:focus-visible::after"]
        self.assertEqual(("attr(title)", "absolute"), (sentence["content"], sentence["position"]))
        self.assertIn("100vw", sentence["max-width"])

    def test_skip_link_shows_with_the_focus(self):
        """application-theme R26: the link "Skip to the content" is laid over the page, on the raised ground, and is drawn only while it has the focus."""
        rules = RULES()
        link, hidden = rules[".skip"], rules[".skip:not(:focus)"]
        self.assertEqual("absolute", link["position"])
        self.assertEqual(("var(--raised)", "var(--text)", "var(--shadow)"), (link["background"], link["color"], link["box-shadow"]))
        # Without the focus: one line of the theme wide and high, cut, so that it takes no room and is still reached by the keyboard.
        self.assertEqual(("var(--line-width)", "var(--line-width)", "hidden", "inset(50%)"), (hidden["width"], hidden["height"], hidden["overflow"], hidden["clip-path"]))
        self.assertNotIn("display", hidden)
        self.assertNotIn("visibility", hidden)
        # Above the header of a table, the menus and the bar of a form.
        layers = [int(body["z-index"]) for selector, body in rules.items() if "z-index" in body and selector != ".skip"]
        self.assertGreater(int(link["z-index"]), max(layers))
        # A paragraph of the content keeps the measure of a text, now that the content is in `main`.
        self.assertIn("main > p, section > p, form > p, li", rules)

    def test_bar_stays_at_the_bottom(self):
        """application-theme R28: the bar of a long form sticks to the bottom of the window on the raised ground with the shadow, above a table header and under an open menu, and a focused field is scrolled clear of it."""
        rules = RULES()
        bar = rules[".stay"]
        self.assertEqual(("sticky", "0", "var(--raised)", "var(--shadow)"), (bar["position"], bar["bottom"], bar["background"], bar["box-shadow"]))
        headers = [int(body["z-index"]) for selector, body in rules.items() if "z-index" in body and ("thead" in selector or "th:" in selector or "td:" in selector)]
        self.assertTrue(headers)
        self.assertGreater(int(bar["z-index"]), max(headers))
        self.assertLess(int(bar["z-index"]), int(rules[".menu > div"]["z-index"]))
        # An open panel in the bar never hides the rows it changes: it takes half the window at most, then scrolls,
        # and a row that takes the focus is scrolled clear of it.
        self.assertEqual(("min(var(--table-max-height), 50vh)", "auto"), (rules[".stay[open]"]["max-height"], rules[".stay[open]"]["overflow-y"]))
        self.assertEqual("50vh", rules["html:has(.stay[open])"]["scroll-padding-bottom"])
        self.assertEqual("calc(var(--target) + var(--space-5))", rules["html:has(.stay)"]["scroll-padding-bottom"])
        # The button that ends a form: the bar is as wide as the form, not as a text.
        self.assertEqual(("flex", "none"), (rules["p.stay"]["display"], rules["p.stay"]["max-width"]))

    def test_panels_side_by_side(self):
        """application-theme R11: the panels above a list stand on one row, each as wide as the others and never narrower than a panel; an open one takes the row, and the line of a closed one is cut."""
        rules = RULES()
        row = rules[".insights"]
        self.assertEqual(("grid", "repeat(auto-fit, minmax(min(100%, var(--panel-min)), 1fr))", "start"), (row["display"], row["grid-template-columns"], row["align-items"]))
        self.assertEqual("1 / -1", rules[".insights > .fold[open]"]["grid-column"])
        self.assertEqual("0", rules[".insights > .fold"]["min-width"])
        # The title of a closed panel stays on its line, and what follows it is what gets cut.
        closed = rules[".insights > .fold:not([open]) > summary"]
        self.assertEqual(("nowrap", "nowrap"), (closed["flex-wrap"], closed["white-space"]))
        cut = rules[".insights > .fold:not([open]) > summary > .muted"]
        self.assertEqual(("0", "hidden", "ellipsis", "nowrap"), (cut["min-width"], cut["overflow"], cut["text-overflow"], cut["white-space"]))

    def test_contrast_of_the_pairs_of_the_application(self):
        """application-theme R21, R22, R23, R24: every text the application sets on a ground has 4.5:1 against it and every mark 3:1, in the light and in the dark theme, from the tokens of the pin."""
        colours = json.loads((ROOT / "wip" / "theme" / "tokens.json").read_text(encoding="utf-8"))["color"]

        def luminance(colour):
            channels = [int(colour[i:i + 2], 16) / 255 for i in (1, 3, 5)]
            r, g, b = (c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in channels)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b

        def contrast(a, b):
            high, low = sorted((luminance(a), luminance(b)), reverse=True)
            return (high + 0.05) / (low + 0.05)

        self.assertAlmostEqual(21, contrast("#000000", "#FFFFFF"), places=6)
        texts = [
            # The band: the name and the current heading, the other headings and the session, the word of the button.
            ("on-brand", "brand"), ("on-brand-2", "brand"), ("on-brand", "brand-raised"),
            # The tag of a label: its value and its scope, at rest and on a row under the pointer.
            ("text", "sunken"), ("text-2", "sunken"), ("text", "card"), ("text-2", "card"),
            # A value that recedes: on a card, on the head of a table, on a row under the pointer, on the page.
            ("text-2", "veil-hover"), ("text-2", "page"),
        ]
        marks = [(value, "fill") for value in ("text-2", "green", "red", "amber")]
        # A dot: in a row, in a tag or on the head of a table, on a row under the pointer, before the title of a page.
        marks += [(f"kind-{place}", ground) for place in range(1, 6) for ground in ("card", "sunken", "veil-hover", "page")]
        rules = RULES()
        # Each colour of the list is one the pages use, in this sheet or in the components of the theme (the ground of the page).
        read = set(re.findall(r"var\(--([a-z0-9-]+)", SHEET_TEXT() + THEME()))
        for pairs, least in ((texts, 4.5), (marks, 3)):
            for foreground, ground in pairs:
                self.assertIn(foreground, read)
                self.assertIn(ground, read)
                for theme in ("light", "dark"):
                    ratio = contrast(colours[foreground][theme], colours[ground][theme])
                    self.assertGreaterEqual(ratio, least, f"{foreground} on {ground}, {theme}: {ratio:.2f}")
        # The sheet pairs them as the list says: the track and the values of a bar, the ground and the texts of a tag.
        self.assertEqual("var(--fill)", rules["progress::-webkit-progress-bar"]["background"])
        self.assertEqual(("var(--sunken)", "var(--text)"), (rules[".chip-label"]["background"], rules[".chip-label"]["color"]))


if __name__ == "__main__":
    unittest.main()
