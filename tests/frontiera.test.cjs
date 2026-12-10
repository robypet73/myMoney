// Eseguire con node --test tests/frontiera.test.cjs
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "..", "portafoglio.html"), "utf8");
const motore = html.slice(html.indexOf("function massimoLineare("), html.indexOf("let FRONT ="));
function modello(cov, mu) {
  const contesto = vm.createContext({
    NF: mu.length, COVW: cov, MUW: mu, RF: 0.02, ST: { prud: false },
    sum: valori => valori.reduce((a, b) => a + b, 0)
  });
  vm.runInContext(motore, contesto);
  return contesto;
}
const limiti = { lo: [0, 0], hi: [1, 1], G: [[0], [1]], GL: [0, 0], GU: [1, 1], gruppo: [0, 1] };
const vicino = (x, y) => assert.ok(Math.abs(x - y) < 1e-8, `${x} diverso da ${y}`);

test("ottimo analitico, rischio minimo e tetto di classe", () => {
  const mu = [0.02, 0.08];
  const m = modello([[0.04, 0], [0, 0.01]], mu);
  vicino(m.risolvi(0.1, [0.5, 0.5], limiti, mu)[0], 0.08);
  vicino(m.risolvi(0, [0.5, 0.5], limiti, mu)[0], 0.2);
  const tetto = { ...limiti, GU: [0.4, 1] };
  const w = m.risolvi(1 / 0.03, [0, 1], tetto, [0.5, -0.5]);
  vicino(w[0], 0.4);
  assert.ok(m.pesiAmmessi(w, tetto));
  assert.ok(!m.pesiAmmessi([1, 0], tetto));
});

test("massimo rendimento con minimi e massimi di classe e di fondo", () => {
  const mu = [0.1, 0.08, 0.05, 0.03];
  const m = modello([], mu);
  const v = { lo: [0, 0, 0.1, 0], hi: [0.3, 0.9, 0.4, 0.9],
    G: [[0, 1], [2, 3]], GL: [0.1, 0.45], GU: [0.6, 0.9], gruppo: [0, 0, 1, 1] };
  const w = m.massimoLineare(v, mu);
  [0.3, 0.25, 0.4, 0.05].forEach((atteso, i) => vicino(w[i], atteso));
  assert.ok(m.pesiAmmessi(w, v));
});

test("punto singolo, confronto fuori intervallo e Sharpe aritmetico", () => {
  const m = modello([[0.04, 0], [0, 0.01]], [0.02, 0.08]);
  const p = m.metricheFrontiera([0, 1]);
  vicino(p.sharpe, 0.6);
  vicino(m.rendimentoPariRischio([p], 0.1), 0.08);
  assert.equal(m.rendimentoPariRischio([p], 0.2), null);
  m.ST.prud = true;
  vicino(m.metricheFrontiera([0, 1]).ret, 0.065);
});
