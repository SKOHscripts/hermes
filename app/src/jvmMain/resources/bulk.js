(function () {
  var all = document.getElementById('select-all');
  var count = document.getElementById('selected-count');
  if (!all || !count) return;
  // In a list cut in pages, the box that takes the work items of every page (backlog R24).
  var listed = document.getElementById('select-list');
  function boxes() {
    return Array.prototype.slice.call(document.querySelectorAll('input[name="item"]'));
  }
  // What the closed panel hides: a field that asks for something (application-theme R28).
  var fields = Array.prototype.slice.call(document.querySelectorAll('#bulk-edit select, #bulk-edit input[type="text"]'));
  function update() {
    var checked = boxes().filter(function (box) { return box.checked; }).length;
    var pending = fields.some(function (field) { return field.value.trim() !== ''; });
    count.textContent = (listed && listed.checked ? listed.dataset.text : count.dataset.text.replace('{0}', checked)) + (pending ? ' · ' + count.dataset.pending : '');
    all.checked = checked > 0 && checked === boxes().length;
  }
  // A page of the list may have no row with a box (backlog R24).
  all.hidden = boxes().length === 0;
  all.addEventListener('change', function () {
    boxes().forEach(function (box) { box.checked = all.checked; });
    update();
  });
  boxes().forEach(function (box) { box.addEventListener('change', update); });
  fields.forEach(function (field) { field.addEventListener('input', update); });
  if (listed) listed.addEventListener('change', update);
  update();
})();
