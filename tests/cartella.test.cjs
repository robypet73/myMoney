// La cartella dei portafogli (Google Drive) e la versione mostrata: motore.js con una cartella finta, daAprire di portafoglio.html
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const leggi = (f) => fs.readFileSync(path.join(__dirname, "..", f), "utf8");
const pf = (nome, n, quote = 1) => ({ nome, versione: "V" + n, valore: 100, titoli: [{ isin: "IE00B5SSQT16" }], transazioni: [{ isin: "IE00B5SSQT16", data: "2026-01-07", tipo: "acquisto", quote, prezzo: 10 }] });

function app(iniziali, opz = {}) {
  const LS = {};
  Object.defineProperties(LS, Object.fromEntries(Object.entries({
    getItem: (k) => (Object.hasOwn(LS, k) ? LS[k] : null), setItem: (k, v) => { LS[k] = String(v); }, removeItem: (k) => { delete LS[k]; }
  }).map(([k, value]) => [k, { value }])));
  LS.setItem("mm:init", "1");
  for (const [f, d] of Object.entries(iniziali)) LS.setItem("mm:pf:" + f, JSON.stringify(d));
  const D = { file: {}, completo: true, letti: [], scritti: [], ora: 1000, elenco: null };
  D.metti = (f, d, ora) => { D.file[f] = { text: JSON.stringify(d), mtime: ora || ++D.ora }; };
  const foto = () => Object.entries(D.file).map(([name, x]) => ({ name, mtime: x.mtime, firma: x.mtime + ":" + x.text.length, text: x.text }));
  const cartella = {
    info: async () => ({ uri: "content://drive", label: "Cassetto" }),
    list: async ({ noti }) => {
      const files = (D.vecchio || foto()).map((x) => { if (noti[x.name] === x.firma) return { ...x, text: undefined }; D.letti.push(x.name); return x; });
      if (D.durante) await D.durante();
      return { files, completo: D.completo };
    },
    apply: async (op) => {
      (op.write || []).forEach((w) => { D.scritti.push(w.name); D.file[w.name] = { text: w.text, mtime: Date.now() + 1 }; });
      [...(op.trash || []), ...(op.remove || [])].forEach((n) => { delete D.file[n]; });
    }
  };
  const w = {
    localStorage: LS, SEED_APP: { portafogli: {}, titoli: {}, tab: { EURO: [], EUROPA_NO_EURO: [], EMERGENTI: [], ALTRI_SVILUPPATI: [] }, schema: "{}" }, Capacitor: { Plugins: { MyMoneyFolder: cartella } },
    location: new URL("https://localhost/index.html"), document: { addEventListener() {}, hidden: false }, addEventListener() {},
    fetch: async () => { throw new Error("rete"); }, setTimeout: () => 0, setInterval: () => 0, clearTimeout, console: { error() {}, log() {} },
    URL, URLSearchParams, Response, TextEncoder, ReadableStream, Event
  };
  w.window = w; w.parent = w;
  vm.runInNewContext(leggi("app-android/motore.js"), w);
  const api = async (p, corpo) => (await w.fetch(p, corpo ? { method: "POST", body: JSON.stringify(corpo) } : {})).json();
  return { D, LS, api, sinc: (o) => w.MOTORE.sincronizza(o), nomi: async () => (await api("/api/portafogli")).lista.map((x) => x.file), ultimo: async () => (await api("/api/portafogli")).ultimo };
}

test("nella cartella V3 prende il posto di V1: l'app apre subito V3 e V1 esce", async () => {
  const a = app({ "Roberto_V1.json": pf("Roberto", 1), "Alessandra_V1.json": pf("Alessandra", 1) });
  a.D.metti("Roberto_V1.json", pf("Roberto", 1)); a.D.metti("Alessandra_V1.json", pf("Alessandra", 1));
  await a.sinc(); a.LS.setItem("mm:ultimo", "Roberto_V1.json");
  assert.equal(await a.ultimo(), "Roberto_V1.json");
  delete a.D.file["Roberto_V1.json"]; a.D.metti("Roberto_V3.json", pf("Roberto", 3));
  assert.equal(await a.sinc(), true);
  assert.equal(await a.ultimo(), "Roberto_V3.json");
  await a.sinc();
  assert.deepEqual(await a.nomi(), ["Alessandra_V1.json", "Roberto_V3.json"]);
  assert.deepEqual(a.D.scritti, []);
});

test("portafogli con nomi diversi restano distinti; V10 viene dopo V9", async () => {
  const a = app({});
  for (const f of ["Roberto_V9", "Roberto_V10", "RobertoBis_V20"]) a.D.metti(f + ".json", pf(...f.split("_V")));
  await a.sinc(); a.LS.setItem("mm:ultimo", "Roberto_V9.json");
  assert.equal(await a.ultimo(), "Roberto_V10.json");
});

test("si rileggono solo i file cambiati, anche se il nome è lo stesso", async () => {
  const a = app({});
  a.D.metti("Roberto_V3.json", pf("Roberto", 3, 5)); a.D.metti("Alessandra_V1.json", pf("Alessandra", 1));
  await a.sinc(); const prima = (await a.api("/api/portafogli")).lista.find((x) => x.nome === "Roberto").firma;
  a.D.letti = [];
  assert.equal(await a.sinc(), false); assert.deepEqual(a.D.letti, []);
  a.D.metti("Roberto_V3.json", pf("Roberto", 3, 7));
  assert.equal(await a.sinc(), true); assert.deepEqual(a.D.letti, ["Roberto_V3.json"]);
  assert.notEqual((await a.api("/api/portafogli")).lista.find((x) => x.nome === "Roberto").firma, prima);
  assert.equal(JSON.parse(a.LS.getItem("mm:pf:Roberto_V3.json")).transazioni[0].quote, 7);
});

test("un elenco ancora in caricamento, o vuoto per un momento, non cancella nulla", async () => {
  const a = app({}); a.D.metti("Roberto_V1.json", pf("Roberto", 1)); await a.sinc();
  a.D.vecchio = []; a.D.completo = false;
  await a.sinc(); await a.sinc(); assert.deepEqual(await a.nomi(), ["Roberto_V1.json"]);
  a.D.completo = true;
  await a.sinc(); assert.deepEqual(await a.nomi(), ["Roberto_V1.json"]);
  a.D.vecchio = null;
  await a.sinc(); assert.deepEqual(await a.nomi(), ["Roberto_V1.json"]);
  assert.deepEqual(a.D.scritti, []);
});

test("un portafoglio eliminato nell'app non torna se Google Drive lo elenca ancora", async () => {
  const a = app({}); a.D.metti("Roberto_V1.json", pf("Roberto", 1)); a.D.metti("Alessandra_V1.json", pf("Alessandra", 1)); await a.sinc();
  const vecchio = Object.entries(a.D.file).map(([name, x]) => ({ name, mtime: x.mtime, firma: x.mtime + ":" + x.text.length, text: x.text }));
  await a.api("/api/elimina", { file: "Roberto_V1.json" }); await new Promise((r) => setTimeout(r, 5));
  a.D.vecchio = vecchio; await a.sinc();
  assert.deepEqual(await a.nomi(), ["Alessandra_V1.json"]);
});

test("ciò che si salva nell'app non viene perso né annullato da un elenco vecchio", async () => {
  const a = app({}); a.D.metti("Roberto_V1.json", pf("Roberto", 1)); await a.sinc();
  const vecchio = Object.entries(a.D.file).map(([name, x]) => ({ name, mtime: x.mtime, firma: x.mtime + ":" + x.text.length, text: x.text }));
  await a.api("/api/modifica", { file: "Roberto_V1.json", nome: "Roberto", versione: "V1", descrizione: "nuova" });
  a.D.vecchio = vecchio; await a.sinc(); await a.sinc();
  assert.equal(JSON.parse(a.LS.getItem("mm:pf:Roberto_V1.json")).descrizione, "nuova");
  await a.api("/api/modifica", { file: "Roberto_V1.json", nome: "Roberto", versione: "V2", descrizione: "nuova" });
  await a.sinc(); await a.sinc();
  assert.deepEqual(await a.nomi(), ["Roberto_V2.json"]);
});

test("se si salva mentre la cartella si sta leggendo, quella lettura non vale", async () => {
  const a = app({}); a.D.metti("Roberto_V1.json", pf("Roberto", 1)); await a.sinc();
  a.D.metti("Roberto_V1.json", pf("Roberto", 1, 9));
  a.D.durante = async () => { a.D.durante = null; await a.api("/api/modifica", { file: "Roberto_V1.json", nome: "Roberto", versione: "V1", descrizione: "mia" }); };
  assert.equal(await a.sinc(), false);
  assert.equal(JSON.parse(a.LS.getItem("mm:pf:Roberto_V1.json")).descrizione, "mia");
});

test("una cartella vuota appena scelta riceve i portafogli dell'app; quelli creati nell'app arrivano nella cartella", async () => {
  const a = app({ "Roberto_V1.json": pf("Roberto", 1) });
  await a.sinc({ drive: true, cambio: false });
  assert.ok(a.D.file["Roberto_V1.json"] && a.D.file["schema.json"]);
  a.LS.setItem("mm:pf:Nuovo_V1.json", JSON.stringify(pf("Nuovo", 1)));
  await a.sinc();
  assert.ok(a.D.file["Nuovo_V1.json"]);
  assert.deepEqual(await a.nomi(), ["Nuovo_V1.json", "Roberto_V1.json"]);
});

test("la pagina passa da sola alla versione nuova, ma non lascia una versione vecchia scelta apposta", () => {
  const html = leggi("portafoglio.html"), i = html.indexOf("function daAprire("), c = vm.createContext({});
  vm.runInContext(html.slice(i, html.indexOf("const occupata", i)), c);
  const V = (n, firma = "a") => ({ file: "Roberto_V" + n + ".json", firma }), A = { file: "Alessandra_V7.json", firma: "a" };
  assert.equal(c.daAprire({ "Roberto_V1.json": "a" }, [V(1), V(3), V(2)], "Roberto_V1.json", ""), "Roberto_V3.json");
  assert.equal(c.daAprire({ "Roberto_V1.json": "a" }, [V(3), A], "Roberto_V1.json", ""), "Roberto_V3.json");
  assert.equal(c.daAprire({ "Roberto_V1.json": "a", "Roberto_V3.json": "a" }, [V(1), V(3)], "Roberto_V1.json", "Roberto_V3.json"), null);
  assert.equal(c.daAprire({ "Roberto_V3.json": "a" }, [V(3, "b")], "Roberto_V3.json", "Roberto_V3.json"), "Roberto_V3.json");
  assert.equal(c.daAprire({ "Roberto_V3.json": "a" }, [V(3), A], "Roberto_V3.json", "Roberto_V3.json"), null);
  assert.equal(c.daAprire({ "Roberto_V3.json": "a" }, [A], "Roberto_V3.json", "Alessandra_V7.json"), "Alessandra_V7.json");
  assert.equal(c.daAprire({}, [], "", ""), null);
});
