(function () {
  var all = document.getElementById('select-all');
  var count = document.getElementById('selected-count');
  if (!all || !count) return;
  function boxes() {
    return Array.prototype.slice.call(document.querySelectorAll('input[name="item"]'));
  }
  function update() {
    var checked = boxes().filter(function (box) { return box.checked; }).length;
    count.textContent = count.dataset.text.replace('{0}', checked);
    all.checked = checked > 0 && checked === boxes().length;
  }
  all.hidden = false;
  all.addEventListener('change', function () {
    boxes().forEach(function (box) { box.checked = all.checked; });
    update();
  });
  boxes().forEach(function (box) { box.addEventListener('change', update); });
  update();
})();
