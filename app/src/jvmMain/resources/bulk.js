(function () {
  var all = document.getElementById('select-all');
  var count = document.getElementById('selected-count');
  if (!all || !count) return;
  function boxes() {
    return Array.prototype.slice.call(document.querySelectorAll('input[name="item"]'));
  }
  // What the closed panel hides: a field that asks for something (application-theme R28).
  var fields = Array.prototype.slice.call(document.querySelectorAll('#bulk-edit select, #bulk-edit input[type="text"]'));
  function update() {
    var checked = boxes().filter(function (box) { return box.checked; }).length;
    var pending = fields.some(function (field) { return field.value.trim() !== ''; });
    count.textContent = count.dataset.text.replace('{0}', checked) + (pending ? ' · ' + count.dataset.pending : '');
    all.checked = checked > 0 && checked === boxes().length;
  }
  all.hidden = false;
  all.addEventListener('change', function () {
    boxes().forEach(function (box) { box.checked = all.checked; });
    update();
  });
  boxes().forEach(function (box) { box.addEventListener('change', update); });
  fields.forEach(function (field) { field.addEventListener('input', update); });
  update();
})();
