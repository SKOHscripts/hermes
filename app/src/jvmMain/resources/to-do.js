// The copies of the "To do" page (docs/spec/work-queues.md R33, R39): rich text and plain text to the clipboard.
(function () {
  function prepared(source, brief) {
    var copy = document.getElementById(source).cloneNode(true);
    copy.removeAttribute('id');
    // The places where the figures of the page lead mean nothing in a mail (R40).
    copy.querySelectorAll('[id]').forEach(function (part) { part.removeAttribute('id'); });
    copy.querySelectorAll(brief ? '[data-full-only]' : '[data-brief-only]').forEach(function (part) { part.remove(); });
    // A link to a page of HERMES opens for nobody else: its words stay (docs/spec/forecast.md R36).
    copy.querySelectorAll('a[data-local]').forEach(function (link) { link.replaceWith.apply(link, link.childNodes); });
    copy.querySelectorAll('[hidden]').forEach(function (part) { part.hidden = false; });
    var html = copy.outerHTML;
    // In the document, off screen: the plain text of an element follows its layout, and a selection needs it there.
    copy.style.position = 'fixed';
    copy.style.left = '-10000px';
    document.body.appendChild(copy);
    return { node: copy, html: html };
  }

  function selected(copy) {
    var range = document.createRange();
    range.selectNodeContents(copy);
    var selection = window.getSelection();
    selection.removeAllRanges();
    selection.addRange(range);
    try {
      return document.execCommand('copy');
    } finally {
      selection.removeAllRanges();
    }
  }

  function wire(id, source, brief) {
    var button = document.getElementById(id);
    if (!button) return;
    var label = button.textContent;
    button.addEventListener('click', async function () {
      var copy = prepared(source, brief);
      var done = false;
      try {
        await navigator.clipboard.write([new ClipboardItem({
          'text/html': new Blob([copy.html], { type: 'text/html' }),
          'text/plain': new Blob([copy.node.innerText], { type: 'text/plain' })
        })]);
        done = true;
      } catch (refused) {
        try { done = selected(copy.node); } catch (failed) { done = false; }
      }
      copy.node.remove();
      button.textContent = done ? button.dataset.done : button.dataset.failed;
      if (done) setTimeout(function () { button.textContent = label; }, 2000);
    });
  }

  wire('copy-plan', 'plan-copy', false);
  wire('copy-brief', 'plan-copy', true);
  wire('copy-releases', 'release-copy', false);
})();
