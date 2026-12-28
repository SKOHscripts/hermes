// Shows a page again where it was left, after one of its forms was sent or a link to the same page was followed
// (docs/spec/application-theme.md R6). Without session storage the page is shown from its top.
(() => {
  const KEY = "hermes-scroll";
  const keep = (y) => {
    try { sessionStorage.setItem(KEY, JSON.stringify([location.pathname, y])); } catch (e) { /* no storage */ }
  };
  try {
    const [path, y] = JSON.parse(sessionStorage.getItem(KEY) || "[]");
    sessionStorage.removeItem(KEY);
    if (path === location.pathname && !location.hash) scrollTo(0, y);
  } catch (e) { /* no storage, or a value that is not ours */ }
  // A page marked "data-top" says at its top what its forms did.
  addEventListener("submit", () => keep(document.querySelector("main[data-top]") ? 0 : scrollY));
  // Opens the folded panel that the address names, or that holds what it names (docs/spec/feature-guide.md R2).
  const reveal = () => {
    const place = location.hash && document.getElementById(location.hash.slice(1));
    if (!place) return;
    for (let panel = place.closest("details"); panel; panel = panel.parentElement.closest("details")) panel.open = true;
    place.scrollIntoView();
  };
  addEventListener("hashchange", reveal);
  reveal();
  // On a phone a row of the navigation is one line that scrolls (docs/spec/application-theme.md R29): the entry of the page shown starts in sight.
  for (const here of document.querySelectorAll(".app-bar nav [aria-current]")) {
    const row = here.closest("nav");
    const [entry, line] = [here.getBoundingClientRect(), row.getBoundingClientRect()];
    row.scrollLeft += entry.left - line.left - (line.width - entry.width) / 2;
  }
  // Shows what is typed in a passphrase field, and hides it again (docs/spec/encryption.md, § Non-functional requirements).
  for (const button of document.querySelectorAll("button[data-shows]")) {
    const field = document.getElementById(button.dataset.shows);
    const [show, hide] = [button.textContent, button.dataset.hide];
    button.hidden = false;
    button.addEventListener("click", () => {
      const shown = field.type === "password";
      field.type = shown ? "text" : "password";
      button.textContent = shown ? hide : show;
      button.setAttribute("aria-pressed", String(shown));
    });
  }
  // Marks the card of a table that fits it, when the page opens and when the card or the table changes size
  // (docs/spec/application-theme.md R17): the stylesheet then leaves the scroll to the page, so that the header of
  // the table stays against the window. Without this script a card keeps its own scroll, and its header.
  if (typeof ResizeObserver === "function") {
    const fits = (card) => {
      const table = card.querySelector(":scope > table");
      if (table) card.toggleAttribute("data-fits", table.offsetWidth <= card.clientWidth + 1);
    };
    const observer = new ResizeObserver((entries) => {
      for (const entry of entries) fits(entry.target.closest(".table-card"));
    });
    for (const card of document.querySelectorAll(".table-card")) {
      fits(card);
      observer.observe(card);
      const table = card.querySelector(":scope > table");
      if (table) observer.observe(table);
    }
  }
  addEventListener("click", (event) => {
    const link = event.target.closest && event.target.closest("a[href]");
    if (link && link.origin === location.origin && link.pathname === location.pathname) keep(scrollY);
  });
})();
