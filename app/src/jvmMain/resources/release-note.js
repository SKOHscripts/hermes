// Saves the draft of a release note as it is typed (docs/spec/release-notes.md R17): the form is sent in the
// background, the line of the draft follows, and what would read the draft waits for the save.
(() => {
  const form = document.querySelector("form[data-autosave]");
  if (!form || !window.fetch) return;
  const DELAY = 2000;  // after the last change of a field, in milliseconds
  const ALIVE = 60000; // a browser keeps the request of a closing page alive up to 64 KiB
  let timer = 0;
  let dirty = false;   // a change that no save carries yet
  let flight = null;   // the save in flight, if any
  let through = false; // a form sent again by this script, its save known

  const show = (id, shown) => {
    const element = document.getElementById(id);
    if (element && element.hidden === shown) element.hidden = !shown;
  };

  // The chips of each section say what the PDF would do of it, as the page does when it is shown (R15).
  const chips = () => {
    for (const box of form.elements) {
      if (!box.name || !box.name.startsWith("included-")) continue;
      const number = box.name.slice("included-".length);
      const text = form.elements["body-" + number];
      show("left-out-" + number, !box.checked);
      show("no-text-" + number, box.checked && Boolean(text) && text.value.trim() === "");
    }
  };

  const send = async (leaving) => {
    const fields = new URLSearchParams(new FormData(form));
    fields.delete("parents"); // a number half typed would be read as a parent
    fields.set("background", "1");
    const body = fields.toString();
    dirty = false;
    try {
      const answer = await fetch(form.action, {
        method: "POST",
        headers: { "Content-Type": "application/x-www-form-urlencoded" },
        body,
        keepalive: Boolean(leaving) && body.length < ALIVE,
      });
      if (!answer.ok) throw new Error("HTTP " + answer.status);
      const line = document.getElementById(form.dataset.autosave);
      const fresh = await answer.text();
      if (line) line.outerHTML = fresh;
      show("draft-failed", false);
      show("draft-saved", true);
    } catch (e) {
      dirty = true; // the next change, or "Save", tries again
      show("draft-saved", false);
      show("draft-failed", true);
    }
  };

  const track = (save) => {
    flight = save;
    save.then(() => { if (flight === save) flight = null; });
    return save;
  };

  // One save at a time, in the order asked: two that cross would leave the older text.
  const save = () => {
    clearTimeout(timer);
    if (dirty) track((flight || Promise.resolve()).then(() => (dirty ? send(false) : undefined)));
    return flight || Promise.resolve();
  };

  // A page that is hidden or left cannot wait for the save in flight: what changed is sent at once.
  const leave = () => {
    if (!dirty) return;
    clearTimeout(timer);
    track(send(true));
  };

  form.addEventListener("input", (event) => {
    if (event.target.name === "parents") return;
    dirty = true;
    chips();
    clearTimeout(timer);
    timer = setTimeout(save, DELAY);
  });
  form.addEventListener("change", (event) => {
    if (event.target.name !== "parents" && dirty) save();
  });
  document.addEventListener("visibilitychange", () => { if (document.visibilityState === "hidden") leave(); });
  addEventListener("pagehide", leave);

  // A form that reads the draft, "Resync" or "Delete", and the form itself while a save is in flight, wait for it.
  document.addEventListener("submit", (event) => {
    if (through) return;
    const sent = event.target;
    if (sent === form) {
      // The form carries everything itself: only a save in flight could still cross it.
      clearTimeout(timer);
      dirty = false;
    }
    if (!dirty && !flight) return;
    event.preventDefault();
    const submitter = event.submitter;
    save().then(() => {
      through = true;
      try {
        if (sent.requestSubmit) sent.requestSubmit(submitter || undefined); else sent.submit();
      } finally {
        through = false;
      }
    });
  }, true);

  // A link of the page, the export first, reads the draft as last saved: it waits too.
  document.addEventListener("click", (event) => {
    const link = event.target.closest && event.target.closest("a[href]");
    if (!link || (!dirty && !flight) || event.defaultPrevented) return;
    if (event.button || event.metaKey || event.ctrlKey || event.shiftKey || link.target) return;
    event.preventDefault();
    save().then(() => location.assign(link.href));
  });

  show("draft-autosave", true);
})();
