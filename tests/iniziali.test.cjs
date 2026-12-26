// L'app costruita con «dati-iniziali»: conti e portafogli entrano la prima volta e poi non toccano più niente
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const MOTORE = fs.readFileSync(path.join(__dirname, "../app-android/motore.js"), "utf8");
const pf = (nome, n, quote = 1) => ({ nome, versione: "V" + n, valore: 100, titoli: [{ isin: "IE00B5SSQT16" }], transazioni: [{ isin: "IE00B5SSQT16", data: "2026-01-07", tipo: "acquisto", quote, prezzo: 10 }] });
const anno = (a, x = 0) => ({ anno: a, movimenti: [], estratti: [], x });

/* tel: la memoria del telefono, che resta tra un'apertura e l'altra; seme: quello che c'è dentro l'app installata */
function apri(tel, seme) {
  const LS = tel.LS, conti = tel.conti;
  const P = {
    anni: async () => ({ anni: { ...conti } }), elenco: async ({ anno: a }) => ({ json: conti[a] ?? null, anni: Object.keys(conti), pdf: [], collegata: false }),
    salva: async ({ anno: a, testo }) => { if (tel.rotto === a) throw new Error("spazio finito"); tel.salvati.push(a); if (testo == null) delete conti[a]; else conti[a] = testo; }
  };
  const w = {
    localStorage: LS, SEED_APP: { portafogli: {}, titoli: {}, tab: { EURO: [], EUROPA_NO_EURO: [], EMERGENTI: [], ALTRI_SVILUPPATI: [] }, schema: "{}", ...(seme.pf ? { iniziali: seme.pf } : {}), ...(seme.conti ? { conti: true } : {}) },
    Capacitor: { Plugins: { MyMoneyConti: P } }, location: new URL("https://localhost/conti.html"), document: { addEventListener() {}, hidden: false }, addEventListener() {},
    fetch: async (u) => { if (u === "conti-iniziali.json" && seme.conti) return new Response(JSON.stringify(seme.conti)); throw new Error("rete"); },
    setTimeout: () => 0, setInterval: () => 0, clearTimeout, console: { error() {}, log() {} }, URL, URLSearchParams, Response, TextEncoder, ReadableStream, Event
  };
  w.window = w; w.parent = w; vm.runInNewContext(MOTORE, w);
  return async (p, corpo) => (await w.fetch(p, corpo ? { method: "POST", body: JSON.stringify(corpo) } : {})).json();
}
function telefono() {
  const LS = {};
  Object.defineProperties(LS, Object.fromEntries(Object.entries({
    getItem: (k) => (Object.hasOwn(LS, k) ? LS[k] : null), setItem: (k, v) => { LS[k] = String(v); }, removeItem: (k) => { delete LS[k]; }
  }).map(([k, value]) => [k, { value }])));
  return { LS, conti: {}, salvati: [], rotto: "" };
}
const SEME = { pf: { "Prova_V3.json": pf("Prova", 3) }, conti: { 2025: anno(2025), 2026: anno(2026) } };
const pagina = (api) => Promise.all([api("/api/conti?anno=2026"), api("/api/conti/anni")]);  // come fa conti.html: due richieste insieme

test("prima apertura: conti e portafoglio ci sono già, una volta sola", async () => {
  const t = telefono(), api = apri(t, SEME), [c, a] = await pagina(api);
  assert.deepEqual([JSON.parse(c.json).anno, Object.keys(a.anni)], [2026, ["2025", "2026"]]);
  assert.equal((await api("/api/portafogli")).ultimo, "Prova_V3.json");
  assert.deepEqual(t.salvati, ["2025", "2026"]);
});

test("aggiornando l'app restano i dati caricati e modificati", async () => {
  const t = telefono(); let api = apri(t, SEME); await pagina(api);
  await api("/api/conti/salva", { anno: 2026, testo: JSON.stringify(anno(2026, 7)) }); await api("/api/conti/salva", { anno: 2025, testo: null });
  t.LS.setItem("mm:pf:Prova_V3.json", JSON.stringify(pf("Prova", 3, 9)));
  api = apri(t, { pf: { "Prova_V3.json": pf("Prova", 3) }, conti: { 2025: anno(2025), 2026: anno(2026, 1), 2027: anno(2027) } });
  const [, a] = await pagina(api); assert.deepEqual(Object.keys(a.anni), ["2026"]); assert.equal(JSON.parse(a.anni[2026]).x, 7);
  assert.equal(JSON.parse(t.LS.getItem("mm:pf:Prova_V3.json")).transazioni[0].quote, 9);
  await api("/api/conti/salva", { anno: 2026, testo: null }); assert.deepEqual((await pagina(apri(t, SEME)))[1].anni, {});  // svuotata da te: resta vuota
  t.LS.removeItem("mm:pf:Prova_V3.json"); assert.equal((await apri(t, SEME)("/api/portafogli")).ultimo, null);  // eliminato: non torna
});

test("chi aveva già caricato dei conti non riceve quelli iniziali", async () => {
  const t = telefono(); t.conti[2024] = JSON.stringify(anno(2024)); t.LS.setItem("mm:init", "1");
  assert.deepEqual(Object.keys((await pagina(apri(t, SEME)))[1].anni), ["2024"]);
});

test("interrotta a metà, riprende dagli anni che mancano", async () => {
  const t = telefono(); t.rotto = "2026"; assert.match((await apri(t, SEME)("/api/conti/anni")).errore, /spazio finito/);
  t.rotto = ""; await pagina(apri(t, SEME)); assert.deepEqual([Object.keys(t.conti), t.salvati], [["2025", "2026"], ["2025", "2026"]]);
});

test("la versione nuova prende il posto di quella aperta; con una cartella collegata vale la cartella", async () => {
  const t = telefono(); t.LS.setItem("mm:init", "1"); t.LS.setItem("mm:pf:Prova_V1.json", JSON.stringify(pf("Prova", 1))); t.LS.setItem("mm:ultimo", "Prova_V1.json"); t.LS.setItem("mm:cartella", '{"label":"Cassetto"}');
  assert.equal((await apri(t, SEME)("/api/portafogli")).ultimo, "Prova_V1.json");
  t.LS.removeItem("mm:cartella"); const r = await apri(t, SEME)("/api/portafogli"); assert.equal(r.ultimo, "Prova_V3.json"); assert.equal(r.lista.length, 2);
});

test("un'app costruita senza dati iniziali parte vuota", async () => {
  const t = telefono(), api = apri(t, {}); assert.deepEqual((await pagina(api))[1].anni, {}); assert.equal((await api("/api/portafogli")).ultimo, null); assert.equal(t.LS.getItem("mm:conti-iniziali"), null);
});
