/* Caricare un file dei conti sopra quelli già in memoria: periodi nuovi, movimenti uguali, dati diversi negli stessi giorni, stime. Dati inventati */
const { test } = require("node:test");
const assert = require("node:assert/strict");
const C = require("../conti.js");

const mv = (id, data, importo, nome, altro = {}) => ({ id, data, valuta: data, data_acquisto: data, importo, nome, descrizione: nome.toUpperCase() + " 0001", categoria: importo > 0 ? "Altre entrate" : "Spesa", categoria_da: "claude", da_controllare: false, pagato_con: "conto", file: "a.pdf", ...altro });
const som = (mm) => Math.round(mm.reduce((s, x) => s + x.importo * 100, 0)) / 100, giu = (x) => Math.round(x * 100) / 100;
/* un file con un solo estratto, dal primo all'ultimo giorno dati; dep: i movimenti del conto deposito */
const anno = ({ a = 2026, si = 1000, dal = a + "-01-01", al, mov, dep, si2 = 500, ...altro }) => C.daTesto(JSON.stringify({ anno: a, tipo: "unico", conto: "Conto", aggiornato_al: al, saldo_iniziale: si, movimenti: mov, saldo_finale: giu(si + som(mov)),
  estratti: [{ file: "a.pdf", dal, al, saldo_iniziale: si, saldo_finale: giu(si + som(mov)) }], addebiti_carta: [], ...(dep ? { altri_conti: [{ conto: "Deposito", tipo: "deposito", saldo_iniziale: si2, movimenti: dep, saldo_finale: giu(si2 + som(dep)) }] } : {}), ...altro }), a);
const torna = (m) => { const r = C.riepilogo(m); assert.equal(r.manca, 0); assert.deepEqual(C.problemi(m), []); assert.equal(new Set(m.mov.map((x) => x.id)).size, m.mov.length); const t = C.inTesto(m); assert.equal(C.inTesto(C.daTesto(t, m.anno)), t); return r; };
const GEN = [mv("x1", "2026-01-05", -50, "Supermercato"), mv("x2", "2026-01-10", -7, "Bar"), mv("x3", "2026-01-10", -7, "Bar"), mv("x4", "2026-01-27", 1500, "Stipendio")], FEB = [mv("x5", "2026-02-03", -80, "Scarpe"), mv("x6", "2026-02-20", -20, "Libreria")];
const gen = (o = {}) => anno({ al: "2026-01-31", mov: GEN, ...o }), feb = (o = {}) => anno({ al: "2026-02-28", mov: [...GEN, ...FEB], ...o });

test("un file nuovo entra intero; ricaricato non cambia niente", () => {
  const m = C.vuoto(2026), f = feb({ investito_iniziale: 300 }), c = C.confronta(m, f); assert.deepEqual([c.vuoto, c.nuovi.n, c.conflitti.length], [true, 6, 0]);
  assert.deepEqual(C.unisci(m, f), { aggiunti: 6, tolti: 0 }); assert.equal(torna(m).sf, 233600); assert.equal(m.inv0, 30000);
  const d = C.confronta(m, C.daTesto(C.inTesto(m), 2026)); assert.deepEqual([d.invariato, d.uguali, d.nuovi.n], [true, 6, 0]);
});

test("il periodo dopo si aggiunge da solo, anche se il file riparte da gennaio", () => {
  for (const f of [feb(), anno({ dal: "2026-02-01", al: "2026-02-28", si: 2436, mov: FEB })]) {
    const m = gen(), c = C.confronta(m, f); assert.deepEqual([c.conflitti.length, c.nuovi.n, c.nuovi.periodi[0].dal], [0, 2, "2026-02-01"]);
    C.unisci(m, f); assert.equal(torna(m).sf, 233600); assert.equal(m.mov.filter((x) => x.nome === "Bar").length, 2); assert.equal(m.estratti.length, 1);
    const k = C.daTesto(C.inTesto(f), 2026); C.unisci(k, gen()); assert.equal(torna(k).sf, 233600);  // nell'altro ordine è lo stesso
  }
});

test("l'ultimo giorno arrivato a metà si completa senza chiedere", () => {
  const m = anno({ al: "2026-01-10", mov: GEN.slice(0, 2) }), c = C.confronta(m, gen()); assert.equal(c.conflitti.length, 0); C.unisci(m, gen()); assert.equal(torna(m).sf, 243600); assert.equal(m.mov.length, 4);
  const z = gen(); C.unisci(z, anno({ al: "2026-01-10", mov: GEN.slice(0, 2) })); assert.equal(torna(z).sf, 243600);  // il file più vecchio non toglie niente
});

test("un estratto che riparte nello stesso giorno dal saldo dell'altro non si sovrappone, neanche con lo stesso importo", () => {
  const m = anno({ al: "2026-01-10", mov: GEN.slice(0, 2) }), f = anno({ dal: "2026-01-10", al: "2026-01-31", si: 943, mov: GEN.slice(2).map((x) => ({ ...x, id: "x2", file: "b.pdf" })).map((x, i) => ({ ...x, id: "x" + (i + 1) })), estratti: [{ file: "b.pdf", dal: "2026-01-10", al: "2026-01-31", saldo_iniziale: 943, saldo_finale: 2436 }] });
  assert.equal(C.confronta(m, f).conflitti.length, 0); C.unisci(m, f); assert.equal(torna(m).sf, 243600); assert.equal(m.mov.length, 4);
});

test("dati diversi negli stessi giorni: si chiede, e con ogni scelta i saldi tornano", () => {
  const altro = [GEN[0], mv("y2", "2026-01-10", -4, "Edicola"), mv("y3", "2026-01-10", -10, "Pranzo"), GEN[3], ...FEB], m0 = gen(), f = anno({ al: "2026-02-28", mov: altro }), c = C.confronta(m0, f);
  assert.equal(c.conflitti.length, 1); const p = c.conflitti[0]; assert.deepEqual([p.tipo, p.dal, p.al, p.memoria.length, p.file.length, p.chiude, p.totMemoria, p.totFile], ["periodo", "2026-01-10", "2026-01-10", 2, 2, true, -1400, -1400]);
  const testo = C.inTesto(m0); assert.throws(() => C.unisci(m0, f), /scegli quali tenere/); assert.equal(C.inTesto(m0), testo);
  assert.deepEqual(p.storto, { memoria: 0, file: 0 }); const zoppo = gen(); zoppo.mov = zoppo.mov.filter((x) => x.id !== "x1"); assert.deepEqual(C.confronta(gen(), zoppo).conflitti[0].storto, { memoria: 0, file: -5000 });  // al file manca una spesa, i suoi saldi lo dicono
  for (const [s, nomi] of [["memoria", ["Bar", "Bar"]], ["file", ["Edicola", "Pranzo"]]]) { const m = gen(); C.unisci(m, f, { [p.id]: s }); assert.equal(torna(m).sf, 233600); assert.deepEqual(m.mov.filter((x) => x.data === "2026-01-10").map((x) => x.nome).sort(), nomi); }
});

test("saldi che non tornano più uguali: il periodo arriva in fondo; la versione del file torna, l'altra lascia vedere la differenza", () => {
  const f = anno({ al: "2026-02-28", mov: [...GEN.slice(0, 3), mv("y", "2026-01-15", -9, "Taxi"), GEN[3], ...FEB] }), c = C.confronta(gen(), f), p = c.conflitti[0]; assert.deepEqual([c.conflitti.length, p.dal, p.al, p.chiude, p.saldoMemoria - p.saldoFile], [1, "2026-01-15", "2026-01-31", false, 900]); assert.deepEqual(p.storto, { memoria: -900, file: 0 });
  const m = gen(); C.unisci(m, f, { [p.id]: "file" }); assert.equal(torna(m).sf, 232700);
  const k = gen(); C.unisci(k, f, { [p.id]: "memoria" }); assert.equal(C.riepilogo(k).manca, -900); assert.ok(C.problemi(k).length);
});

test("categorie: vince quella scelta da te, da qualunque parte arrivi; tra due scelte tue si chiede", () => {
  const con = (cat, da = "tu") => gen({ mov: GEN.map((x) => (x.id === "x1" ? { ...x, categoria: cat, categoria_da: da } : x)) }), cat = (m) => m.mov.find((x) => x.id === "x1").cat;
  let m = con("Casa"); assert.equal(C.confronta(m, feb()).conflitti.length, 0); C.unisci(m, feb()); assert.equal(cat(m), "Casa");
  m = gen(); const c = C.confronta(m, con("Casa")); assert.deepEqual([c.conflitti.length, c.categorie, c.invariato], [0, 1, false]); C.unisci(m, con("Casa")); assert.deepEqual([cat(m), m.mov.find((x) => x.id === "x1").chi], ["Casa", "tu"]);
  m = con("Salute"); const [d] = C.confronta(m, con("Casa")).conflitti; assert.deepEqual([d.tipo, d.coppie.length, d.coppie[0].campi], ["dettagli", 1, ["categoria"]]); C.unisci(m, con("Casa"), { [d.id]: "file" }); assert.equal(cat(m), "Casa");
  m = gen({ regole: { bar: "Contanti" } }); C.unisci(m, gen({ regole: { bar: "Spesa", libreria: "Acquisti" } })); assert.deepEqual(m.regole, { bar: "Contanti", libreria: "Acquisti" });
});

test("conto deposito: entra se manca, segue le scelte, e i passaggi tra conti restano collegati", () => {
  const G = [mv("c1", "2026-01-08", 200, "Dal deposito", { categoria: "Trasferimenti interni", abbinato_a: "d1" })], D = [mv("d1", "2026-01-08", -200, "Al conto", { categoria: "Trasferimenti interni", abbinato_a: "c1", pagato_con: "conto deposito", file: "d.pdf" })], D2 = [...D, mv("d2", "2026-02-02", -1, "Bollo", { pagato_con: "conto deposito", file: "d.pdf" })];
  const uno = () => anno({ al: "2026-01-31", mov: G, dep: D }), due = anno({ al: "2026-02-28", mov: [...G, FEB[0]], dep: D2 }), m = uno(); C.unisci(m, due); assert.equal(torna(m).sf, 141900); assert.equal(m.altri[0].sf, 29900);
  const v = anno({ al: "2026-01-31", mov: G }); C.unisci(v, due); assert.equal(v.altri.length, 1); torna(v); const x = v.mov.find((k) => k.nome === "Dal deposito"), y = v.mov.find((k) => k.nome === "Al conto"); assert.deepEqual([x.coppia, y.coppia], [y.id, x.id]);
});

test("id uguali per movimenti diversi, e un altro investito iniziale", () => {
  const m = gen({ investito_iniziale: 100 }), f = anno({ dal: "2026-02-01", al: "2026-02-28", si: 2436, mov: FEB.map((x, i) => ({ ...x, id: "x" + (i + 1) })), investito_iniziale: 250 }), [c] = C.confronta(m, f).conflitti;
  assert.deepEqual([c.tipo, c.memoria, c.file], ["investito", 10000, 25000]); C.unisci(m, f, { [c.id]: "memoria" }); assert.equal(torna(m).movimenti, 6); assert.equal(m.inv0, 10000);
});

test("la riga unica della carta contro il suo dettaglio: si sceglie, e i totali non si contano due volte", () => {
  const riga = mv("k", "2026-01-10", -30, "Carta di credito", { descrizione: "Addebito carta di credito" }), det = [mv("k1", "2026-01-10", -20, "Scarpe", { pagato_con: "carta di credito", file: "cc.pdf" }), mv("k2", "2026-01-10", -10, "Libro", { pagato_con: "carta di credito", file: "cc.pdf" })];
  const una = () => anno({ al: "2026-01-31", mov: [GEN[0], riga] }), due = () => anno({ al: "2026-01-31", mov: [GEN[0], ...det], addebiti_carta: [{ data_addebito: "2026-01-10", importo: -30, estratto_carta: "cc.pdf" }] });
  const [p] = C.confronta(una(), due()).conflitti; let m = una(); C.unisci(m, due(), { [p.id]: "file" }); assert.equal(torna(m).movimenti, 3); assert.ok(m.estratti.some((e) => e.tipo === "carta")); m = una(); C.unisci(m, due(), { [p.id]: "memoria" }); assert.equal(torna(m).movimenti, 2); assert.ok(!m.estratti.some((e) => e.tipo === "carta"));
});

test("un PDF appena letto segue la stessa regola, e la carta già spiegata non torna una riga sola", () => {
  const m = anno({ al: "2026-01-31", mov: [GEN[0], mv("k1", "2026-01-10", -30, "Scarpe", { pagato_con: "carta di credito", file: "cc.pdf" })], addebiti_carta: [{ data_addebito: "2026-01-10", importo: -30, estratto_carta: "cc.pdf" }] });
  const riga = (data, importo, descrizione) => ({ data, valuta: data, importo, descrizione, nome: descrizione, categoria: "Altro", sicura: true }), d = C.interpreta(JSON.stringify({ tipo_documento: "estratto_conto", banca: "B", ultime_cifre: "", dal: "2026-01-01", al: "2026-02-28", saldo_iniziale: 1000, saldo_finale: 840, totale_carta: null, data_addebito: null, movimenti: [riga("2026-01-05", -50, "SUPERMERCATO 0001"), riga("2026-01-10", -30, "Addebito carta di credito"), riga("2026-02-03", -80, "Scarpe")] }));
  const n = C.daPdf(m, { nome: "bim.pdf", byte: 1, modificato: 1 }, d), c = C.confronta(m, n); assert.deepEqual([c.conflitti.filter((x) => x.tipo === "periodo").length, c.uguali, c.nuovi.n], [0, 2, 1]);
  C.unisci(m, n, Object.fromEntries(c.conflitti.map((x) => [x.id, "memoria"]))); assert.equal(torna(m).sf, 84000); assert.equal(m.mov.filter((x) => x.conto === "carta").length, 1); assert.equal(C.statoEstratti(m, [{ nome: "a.pdf", byte: 0 }])[0].stato, "coperto");
});

test("le stime lasciano il posto senza domande, con la categoria che avevi scelto", () => {
  const posta = (il) => C.leggiEmail(JSON.stringify({ tipo: "email-ing", aggiornato: il + "T10:00:00Z", email: [{ id: "e1", data: "2026-02-03T10:00:00Z", oggetto: "Avviso", testo: "in data 03/02/2026 sono stati addebitati 80,00 euro sul tuo Conto Corrente Arancio *123, per il pagamento di una domiciliazione." }] }));
  const m = gen(); C.stima([m], posta("2026-02-10"), "2026-02-10"); const s = m.mov.find((x) => x.stima); assert.ok(s); C.impostaCategoria(m, s.id, "Acquisti", false);
  const c = C.confronta(m, feb({ mov: [...GEN, { ...FEB[0], descrizione: "Addebito diretto Scarpe" }, FEB[1]] })); assert.deepEqual([c.conflitti.length, c.nuovi.n], [0, 2]);
  C.unisci(m, feb({ mov: [...GEN, { ...FEB[0], descrizione: "Addebito diretto Scarpe" }, FEB[1]] })); assert.ok(!m.mov.some((x) => x.stima)); C.stima([m], posta("2026-03-01"), "2026-03-01"); assert.ok(!m.mov.some((x) => x.stima)); const v = m.mov.find((x) => x.nome === "Scarpe"); assert.deepEqual([v.cat, v.chi], ["Acquisti", "tu"]); torna(m);
});

test("file che non vanno bene, e confini tra un anno e l'altro", () => {
  for (const [t, re] of [["{", /JSON/], ["{}", /non è un file dei conti/i], [JSON.stringify({ anno: 2026, tipo: "carta", movimenti: [] }), /solo la carta/]]) assert.throws(() => C.annoDi(t), re);
  assert.equal(C.annoDi(C.inTesto(gen())), 2026); assert.throws(() => C.unisci(C.vuoto(2025), gen()), /altro anno/);
  const p = anno({ a: 2025, si: 900, al: "2025-12-31", mov: [mv("p", "2025-03-01", 100, "Regalo")] }); assert.deepEqual(C.confini([gen(), p]), []);
  assert.deepEqual(C.confini([p, gen({ si: 990 })]), [{ anno: 2025, voce: "conto", fine: 100000, inizio: 99000 }]);
});
