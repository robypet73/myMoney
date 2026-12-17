const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const html = fs.readFileSync(path.join(__dirname, "..", "portafoglio.html"), "utf8");

test("periodi brevi in tutte le viste, anche a cavallo del fine settimana", () => {
  const c = vm.createContext({
    DATES: ["2026-03-20", "2026-03-23", "2026-03-25", "2026-03-27", "2026-03-30"],
    ST: {}
  });
  vm.runInContext(html.slice(html.indexOf("const PER_OPT ="), html.indexOf("function costruisciPer(")), c);
  assert.equal(c.iniPer("1d"), 3);
  assert.equal(c.iniPer("1w"), 1);
  assert.match(c.pulsantiPeriodo(), /data-p="1w".*1 settimana/);
  assert.match(c.pulsantiPeriodo(), /data-p="1d".*1 giorno/);
  c.DATES = ["2026-01-01"];
  assert.equal(c.iniPer("1d"), 0);
  assert.equal(c.iniPer("1w"), 0);
});

function ribilanciamento(tot, vendite = true) {
  const c = vm.createContext({
    VAL: 1000, POS: [{ q: 5, valore: 500 }, { q: 5, valore: 500 }],
    F: [{ s: "A" }, { s: "B" }], PX: [[100], [100]], DATES: ["2026-03-30"],
    ST: { rib: { a: true, v: vendite } }, FRONT: { pts: [] },
    pesiObiettivo: () => [0.5, 0.5], totaleRib: () => tot,
    sum: a => a.reduce((x, y) => x + y, 0)
  });
  vm.runInContext(html.slice(html.indexOf("function riempi("), html.indexOf("/* ripartizione per classe di attivo")), c);
  return c;
}

test("le quote intere rispettano il budget e i prelievi", () => {
  assert.equal(ribilanciamento(1100, false).calcolaRib().dopoV, 1100);
  assert.equal(ribilanciamento(900).calcolaRib().dopoV, 900);
  assert.ok(ribilanciamento(900, false).calcolaRib().vuoto);
  for (const totale of [1, 150, 501, 999, 1000, 1001, 1050, 1250]) {
    const r = ribilanciamento(totale).calcolaRib();
    assert.ok(r.dopoV <= totale);
    assert.ok(r.ops.every(o => o.n >= -5 && Number.isInteger(o.n)));
  }
});

test("nessun ordine mentre si ricalcola la frontiera o i vincoli sono incompatibili", () => {
  const c = ribilanciamento(1100);
  for (const frontiera of [null, { err: "Vincoli incompatibili" }]) {
    c.FRONT = frontiera;
    assert.ok(c.calcolaRib().vuoto);
    assert.equal(c.calcolaRib().ops, undefined);
  }
});


function analisi(lots, prezzi = [100, 110], dividendi = []) {
  const c = vm.createContext({
    DATES: ["2026-03-02", "2026-03-03"], PX: [prezzi], F: [{s:"A", w:1, q0:0, dividendi}],
    ST: {lots:{A:lots}}, META: {}, BOZZA: null, sum: xs => xs.reduce((a,b) => a+b, 0)
  });
  const blocco = (da, a) => html.slice(html.indexOf(da), html.indexOf(a, html.indexOf(da)));
  vm.runInContext([
    blocco("function indiceTotale(", "const accumula ="),
    blocco("function lastIdx(", "let WPROP ="),
    blocco("let WPROP =", "const VAL_SPEC"),
    blocco("function serieUtente()", "/* ---------- ottimizzazione"),
    blocco("function metricheAl(", "function tendenze("),
    blocco("function rendPeriodo(", "function primoAcquisto("),
    "const TR=[indiceTotale(DATES,PX[0],F[0].dividendi)]; calcolaPos();"
  ].join("\n"), c);
  return c;
}

const acquisto = {q:10, p:100, d:"2026-03-02", t:"a"};

test("rendimento sull’investito: guadagno sul costo medio delle quote", () => {
  const c = analisi([acquisto, {...acquisto, q:5, p:110, d:"2026-03-03"}], [100, 120]);
  const m = c.metricheAl(1);
  assert.equal(m.inv, 1550);
  assert.equal(m.pl, 1800 - 1550);
  assert.ok(Math.abs(m.ren - 250 / 1550) < 1e-12);
  const v = analisi([acquisto, {q:5, p:110, d:"2026-03-03", t:"v"}], [100, 120]).metricheAl(1);
  // dal 16/12/2026 investito = costo delle quote rimaste al prezzo medio (5 × 100), senza il realizzato
  assert.equal(v.inv, 500);
  assert.equal(v.pl, 600 - 500);
  assert.ok(Math.abs(v.ren - 100 / 500) < 1e-12);
});

test("vendita parziale e totale: il rendimento guarda solo le quote rimaste", () => {
  for (const q of [9,10]) {
    const c = analisi([acquisto, {q, p:110, d:"2026-03-03", t:"v"}]);
    const m = c.metricheAl(1);
    assert.equal(m.inv, (10 - q) * 100);  // costo medio delle quote rimaste
    assert.ok(Math.abs(m.pl - (10 - q) * 10) < 1e-9);
    if (q === 10) { assert.equal(m.ren, null); assert.equal(m.chiuso, true); } else assert.ok(Math.abs(m.ren - 0.1) < 1e-12);
    assert.equal(m.val, (10-q)*110);
    assert.equal(c.variazioneOggi(c.serieUtente()).utile, 100);
  }
});

test("primo acquisto alla chiusura e flussi successivi", () => {
  const c = analisi([{...acquisto, p:110, d:"2026-03-03"}]);
  assert.equal(c.variazioneOggi(c.serieUtente()).utile, 0);
  assert.ok(Math.abs(c.rendPeriodo([1000,2000,1100],[1000,2000,1000])-0.05)<1e-12);
});

test("prezzo ex dividendo distinto dal rendimento, accredito solo sulle quote precedenti", () => {
  const c = analisi([acquisto, {...acquisto, d:"2026-03-03", p:98}], [100,98], [["2026-03-03",2]]);
  assert.equal(c.metricheAl(1).val, 1960);
  assert.equal(c.metricheAl(1).pl, 1960 - 1980);  // il provento non entra nel guadagno: resta in PROVENTI
  assert.equal(c.variazioneOggi(c.serieUtente()).utile, 0);
  assert.equal(vm.runInContext("TR[0][1]",c), 100);
  assert.equal(vm.runInContext("PROVENTI",c), 20);
});

test("le quote esplicite del piano prevalgono su quelle ricavate dal budget", () => {
  const c = analisi([]);
  c.META.pianificate = [{s:"A",q:7,t:"a"}];
  c.calcolaPos();
  assert.equal(c.F[0].q0, 7);
  assert.equal(c.serieUtente(), null);
  assert.equal(c.metricheAl(1).val,0);
});
