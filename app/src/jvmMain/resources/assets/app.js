// Shows a page again where it was left, after one of its forms was sent or a link to the same page was followed
// (docs/spec/application-theme.md R6). Without session storage the page is shown from its top.
(() => {
  const KEY = "hermes-scroll";
  const keep = () => {
    try { sessionStorage.setItem(KEY, JSON.stringify([location.pathname, scrollY])); } catch (e) { /* no storage */ }
  };
  try {
    const [path, y] = JSON.parse(sessionStorage.getItem(KEY) || "[]");
    sessionStorage.removeItem(KEY);
    if (path === location.pathname) scrollTo(0, y);
  } catch (e) { /* no storage, or a value that is not ours */ }
  addEventListener("submit", keep);
  addEventListener("click", (event) => {
    const link = event.target.closest && event.target.closest("a[href]");
    if (link && link.origin === location.origin && link.pathname === location.pathname) keep();
  });
})();
