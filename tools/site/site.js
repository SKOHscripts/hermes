// HERMES documentation site (docs/spec/docs-site.md): search (R12, R13), "On this page" highlight, sidebar menu at
// phone width, copy of heading links (R8), table filters (R9) and the code map graph (R7). No dependency, no request
// outside the site: the search index is a file of the site, fetched on the first focus of the search field.
(() => {
  "use strict";
  const root = document.currentScript.dataset.root || "";
  const SECTIONS = ["Overview", "Plan", "Inventory", "Specifications", "Decisions", "Traceability", "Code map",
    "Contributor guide"];
  const PER_SECTION = 6, MAX_RESULTS = 40;

  const ready = (fn) => document.readyState === "loading" ? document.addEventListener("DOMContentLoaded", fn) : fn();
  const fold = (s) => s.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();
  const escapeHtml = (s) => s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);

  // ---- Search ------------------------------------------------------------------------------------------------------
  function setupSearch() {
    const input = document.getElementById("search");
    const list = document.getElementById("search-results");
    const status = document.getElementById("search-status");
    if (!input) return;
    let index = null, loading = null, options = [], active = -1;

    function load() {
      if (!loading) {
        loading = fetch(root + "search-index.json").then((r) => r.json()).then((entries) => {
          index = entries.map((e) => ({ ...e, hay: fold([e.p, e.h, e.x, e.i.join(" ")].join(" ")),
            head: fold(e.h + " " + e.p), ids: e.i.map(fold) }));
          if (input.value.trim()) run();
        }).catch(() => { status.textContent = "The search index could not be loaded."; });
      }
      return loading;
    }

    function snippet(text, terms) {
      const folded = fold(text);
      let at = -1;
      for (const t of terms) { const i = folded.indexOf(t); if (i >= 0 && (at < 0 || i < at)) at = i; }
      const start = Math.max(0, at - 60), end = Math.min(text.length, (at < 0 ? 0 : at) + 140);
      let out = (start > 0 ? "…" : "") + text.slice(start, end) + (end < text.length ? "…" : "");
      out = escapeHtml(out);
      const pattern = terms.map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, "\\$&")).join("|");
      if (!pattern) return out;
      // Highlight on the folded text, so that accents do not hide a match.
      const raw = out, f = fold(raw), re = new RegExp(pattern, "g");
      let html = "", last = 0, m;
      while ((m = re.exec(f)) !== null) {
        if (!m[0]) { re.lastIndex++; continue; }
        html += raw.slice(last, m.index) + "<mark>" + raw.slice(m.index, m.index + m[0].length) + "</mark>";
        last = m.index + m[0].length;
      }
      return html + raw.slice(last);
    }

    function search(query) {
      const q = fold(query.trim());
      const terms = q.split(/\s+/).filter(Boolean);
      if (!terms.length) return [];
      const hits = [];
      index.forEach((e, n) => {
        if (!terms.every((t) => e.hay.includes(t))) return;
        let score = 0;
        if (e.ids.includes(q)) score += 1000;  // exact ID or file name first
        else if (e.ids.some((id) => terms.includes(id))) score += 400;
        for (const t of terms) {
          if (e.head.includes(t)) score += 20;
          score += Math.min(5, e.hay.split(t).length - 1);
        }
        hits.push({ e, score, n });
      });
      hits.sort((a, b) => b.score - a.score || a.n - b.n);
      return hits;
    }

    function close() {
      list.hidden = true; input.setAttribute("aria-expanded", "false"); input.removeAttribute("aria-activedescendant");
      active = -1;
    }

    function move(to) {
      if (!options.length) return;
      if (active >= 0) options[active].setAttribute("aria-selected", "false");
      active = (to + options.length) % options.length;
      const option = options[active];
      option.setAttribute("aria-selected", "true");
      input.setAttribute("aria-activedescendant", option.id);
      option.scrollIntoView({ block: "nearest" });
    }

    function run() {
      const query = input.value;
      if (!query.trim()) { close(); list.innerHTML = ""; status.textContent = ""; return; }
      if (!index) { load(); return; }
      const terms = fold(query.trim()).split(/\s+/).filter(Boolean);
      const hits = search(query);
      const groups = new Map(SECTIONS.map((s) => [s, []]));
      let shown = 0;
      for (const h of hits) {
        const group = groups.get(h.e.s) || [];
        if (group.length < PER_SECTION && shown < MAX_RESULTS) { group.push(h); shown++; }
        groups.set(h.e.s, group);
      }
      // A section holding an exact match comes first.
      const order = [...groups.keys()].sort((a, b) =>
        (groups.get(b)[0]?.score >= 1000) - (groups.get(a)[0]?.score >= 1000) || SECTIONS.indexOf(a) - SECTIONS.indexOf(b));
      let html = "", id = 0;
      for (const section of order) {
        const group = groups.get(section);
        if (!group.length) continue;
        html += `<div role="group" aria-label="${escapeHtml(section)}"><p class="group" aria-hidden="true">${escapeHtml(section)}</p>`;
        for (const { e } of group) {
          const where = e.h === e.p ? escapeHtml(e.p) : `${escapeHtml(e.h)} <span>· ${escapeHtml(e.p)}</span>`;
          html += `<a role="option" id="result-${id++}" aria-selected="false" href="${root}${e.u}">` +
            `<span class="where">${where}</span><span class="snippet">${snippet(e.x, terms)}</span></a>`;
        }
        html += "</div>";
      }
      if (!shown) html = `<p class="empty">No result for "${escapeHtml(query.trim())}"</p>`;
      list.innerHTML = html;
      options = [...list.querySelectorAll("[role=option]")];
      active = -1;
      list.hidden = false;
      input.setAttribute("aria-expanded", "true");
      status.textContent = shown ? `${hits.length} result${hits.length > 1 ? "s" : ""}` : `No result for "${query.trim()}"`;
    }

    input.addEventListener("focus", load, { once: true });
    input.addEventListener("input", run);
    input.addEventListener("keydown", (e) => {
      if (e.key === "ArrowDown") { e.preventDefault(); if (list.hidden) run(); move(active + 1); }
      else if (e.key === "ArrowUp") { e.preventDefault(); move(active - 1); }
      else if (e.key === "Enter") {
        const target = options[active >= 0 ? active : 0];
        if (target && !list.hidden) { e.preventDefault(); window.location.href = target.href; close(); }
      } else if (e.key === "Escape") { if (!list.hidden) { e.preventDefault(); close(); } else input.blur(); }
    });
    list.addEventListener("mousedown", (e) => e.preventDefault());  // keep the focus in the field while clicking
    list.addEventListener("click", () => close());
    input.addEventListener("blur", () => setTimeout(close, 100));
    document.addEventListener("keydown", (e) => {
      const typing = /^(INPUT|TEXTAREA|SELECT)$/.test(document.activeElement.tagName) || document.activeElement.isContentEditable;
      if (e.key === "/" && !typing && !e.ctrlKey && !e.metaKey && !e.altKey) { e.preventDefault(); input.focus(); }
    });
  }

  // ---- "On this page": the heading being read ----------------------------------------------------------------------
  function setupToc() {
    // At phone and tablet width, the table of contents starts folded above the page.
    const box = document.querySelector("details.toc");
    if (box && window.matchMedia("(max-width: 1100px)").matches) box.open = false;
    const links = [...document.querySelectorAll(".toc a")];
    if (!links.length || !("IntersectionObserver" in window)) return;
    const targets = links.map((a) => document.getElementById(decodeURIComponent(a.hash.slice(1)))).filter(Boolean);
    const visible = new Set();
    const update = () => {
      let current = targets.find((t) => visible.has(t));
      if (!current) current = [...targets].reverse().find((t) => t.getBoundingClientRect().top < 120) || targets[0];
      links.forEach((a) => {
        const on = a.hash.slice(1) === current.id;
        a.classList.toggle("active", on);
        if (on) a.setAttribute("aria-current", "location"); else a.removeAttribute("aria-current");
      });
    };
    const observer = new IntersectionObserver((entries) => {
      entries.forEach((e) => e.isIntersecting ? visible.add(e.target) : visible.delete(e.target));
      update();
    }, { rootMargin: "-60px 0px -60% 0px" });
    targets.forEach((t) => observer.observe(t));
  }

  // ---- Sidebar menu at phone width -----------------------------------------------------------------------------------
  function setupMenu() {
    const button = document.querySelector(".menu");
    const sidebar = document.getElementById("sidebar");
    if (!button || !sidebar) return;
    const set = (open) => {
      document.body.classList.toggle("menu-open", open);
      button.setAttribute("aria-expanded", String(open));
      if (open) (sidebar.querySelector("[aria-current=page]") || sidebar.querySelector("a, summary")).focus();
    };
    button.addEventListener("click", () => set(!document.body.classList.contains("menu-open")));
    document.addEventListener("keydown", (e) => {
      if (e.key === "Escape" && document.body.classList.contains("menu-open")) { set(false); button.focus(); }
    });
    document.addEventListener("click", (e) => {
      if (document.body.classList.contains("menu-open") && !sidebar.contains(e.target) && !button.contains(e.target)) set(false);
    });
  }

  // ---- Copy a heading's link -----------------------------------------------------------------------------------------
  function setupAnchors() {
    document.addEventListener("click", (e) => {
      const anchor = e.target.closest("a.anchor");
      if (!anchor || !navigator.clipboard) return;
      const url = new URL(anchor.getAttribute("href"), window.location.href).href;
      navigator.clipboard.writeText(url).then(() => {
        anchor.classList.add("copied");
        setTimeout(() => anchor.classList.remove("copied"), 1500);
      }).catch(() => {});
    });
  }

  // ---- Filters: decision register, code map list ---------------------------------------------------------------------
  function setupFilters() {
    document.querySelectorAll("input[data-filter]").forEach((input) => {
      const name = input.dataset.filter;
      const empty = document.querySelector(`[data-filter-empty="${name}"]`);
      input.addEventListener("input", () => {
        const q = fold(input.value.trim());
        let shown = 0;
        if (name === "register") {
          document.querySelectorAll("table.register tbody tr").forEach((tr) => {
            const hit = !q || fold(tr.dataset.text).includes(q);
            tr.hidden = !hit; shown += hit;
          });
        } else if (name === "modules") {
          const graph = document.getElementById("graph");
          document.querySelectorAll(".mod").forEach((d) => {
            const hit = !q || d.dataset.text.includes(q);
            d.hidden = !hit; shown += hit;
            const node = graph && graph.querySelector(`.node[data-id="${CSS.escape(d.dataset.id)}"]`);
            if (node) node.classList.toggle("hidden", !hit);
          });
        }
        if (empty) empty.hidden = shown > 0;
      });
    });
  }

  // ---- Code map graph ------------------------------------------------------------------------------------------------
  function setupGraph() {
    const graph = document.getElementById("graph");
    const data = document.getElementById("code-data");
    if (!graph || !data) return;
    const model = JSON.parse(data.textContent);
    const deps = new Map(model.modules.map((m) => [m.id, new Set(m.imports)]));
    const users = new Map(model.modules.map((m) => [m.id, new Set()]));
    model.modules.forEach((m) => m.imports.forEach((d) => users.get(d).add(m.id)));
    let current = null;
    function select(id) {
      current = current === id ? null : id;
      graph.classList.toggle("active", current !== null);
      graph.querySelectorAll(".node").forEach((n) => {
        const nid = n.dataset.id;
        n.classList.toggle("self", nid === current);
        n.classList.toggle("on", current !== null && (nid === current || deps.get(current).has(nid) || users.get(current).has(nid)));
        n.setAttribute("aria-pressed", String(nid === current));
      });
      graph.querySelectorAll(".edge").forEach((e) => {
        e.classList.toggle("on", current !== null && (e.dataset.from === current || e.dataset.to === current));
      });
      document.querySelectorAll(".mod").forEach((d) => d.classList.toggle("target", d.dataset.id === current));
      if (current) document.getElementById(current).open = true;
    }
    graph.querySelectorAll(".node").forEach((n) => {
      n.addEventListener("click", () => select(n.dataset.id));
      n.addEventListener("keydown", (e) => {
        if (e.key === "Enter" || e.key === " ") { e.preventDefault(); select(n.dataset.id); }
      });
    });
    const target = decodeURIComponent(window.location.hash.slice(1));
    if (target && deps.has(target)) { select(target); document.getElementById(target).scrollIntoView(); }
  }

  ready(() => { setupSearch(); setupToc(); setupMenu(); setupAnchors(); setupFilters(); setupGraph(); });
})();
