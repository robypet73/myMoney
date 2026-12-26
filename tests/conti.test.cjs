const { test } = require("node:test");
const assert = require("node:assert/strict");
const C = require("../conti.js");

// dati inventati
const pdf = (nome) => ({ nome, byte: 1000, modificato: 1 });
const mv = (data, importo, nome, categoria, altro = {}) => ({ data, valuta: data, importo, descrizione: nome.toUpperCase() + " 0001", nome, categoria, sicura: true, ...altro });
const doc = (o) => JSON.stringify({ tipo_documento: "estratto_conto", banca: "Banca Prova", ultime_cifre: "IT00 1234", saldo_iniziale: null, saldo_finale: null, totale_carta: null, data_addebito: null, ...o });
const Q1 = (altri = []) => doc({ dal: "2026-01-01", al: "2026-03-31", saldo_iniziale: 1000, saldo_finale: 2149.7, movimenti: [mv("2026-01-05", -50.1, "Supermercato", "Spesa"), mv("2026-01-27", 1500, "Stipendio", "Stipendio"), mv("2026-02-10", -100.2, "Saldo carta di credito", "Giroconti"), mv("2026-03-02", -200, "Deposito titoli", "Investimenti"), ...altri] });
const CARTA = (o = {}) => doc({ tipo_documento: "estratto_carta", ultime_cifre: "9999", dal: "2026-01-01", al: "2026-01-31", totale_carta: -100.2, data_addebito: "2026-02-10", movimenti: [mv("2026-01-12", -80.1, "Scarpe Online", "Acquisti"), mv("2026-01-20", -30, "Libreria", "Tempo libero e viaggi"), mv("2026-01-25", 9.9, "Reso Libreria", "Rimborsi")], ...o });
const torna = (m) => { const r = C.riepilogo(m); assert.equal(r.si + r.ent + r.usc + r.neu + r.manca, r.sf); return r; };

test("conto: saldi, totali e file riletto senza perdere nulla", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("conto T1.pdf"), C.interpreta(Q1()));
  const r = torna(m);
  assert.deepEqual([r.si, r.sf, r.ent, r.usc, r.neu, r.manca], [100000, 214970, 150000, -5010, -30020, 0]);
  const t = C.inTesto(m), j = JSON.parse(t);
  assert.equal(j.saldo_iniziale, 1000); assert.equal(j.saldo_finale, 2149.7); assert.equal(j.movimenti.at(-1).saldo_dopo, 2149.7);
  assert.equal(C.inTesto(C.daTesto(t, 2026)), t);
});

for (const ordine of [["conto", "carta"], ["carta", "conto"]]) test("la carta sostituisce il suo addebito: " + ordine.join(", poi "), () => {
  const m = C.vuoto(2026), D = { conto: Q1(), carta: CARTA() };
  for (const k of ordine) C.metti(m, pdf(k + ".pdf"), C.interpreta(D[k]));
  const r = torna(m);
  assert.deepEqual([r.sf, r.ent, r.usc, r.neu, r.manca], [214970, 150990, -16020, -20000, 0]);
  assert.ok(!m.mov.some((x) => x.nome === "Saldo carta di credito"));
  const s = m.mov.find((x) => x.nome === "Scarpe Online"); assert.deepEqual([s.data, s.acquisto, s.conto], ["2026-02-10", "2026-01-12", "carta"]);
  assert.deepEqual(C.problemi(m), []);
  C.metti(m, pdf("conto.pdf"), C.interpreta(Q1())); assert.equal(torna(m).usc, -16020);  // rileggere il conto non riporta l'addebito
  C.metti(m, pdf("carta.pdf"), C.interpreta(CARTA())); assert.equal(m.mov.filter((x) => x.conto === "carta").length, 3); assert.equal(torna(m).manca, 0);
  const t = C.inTesto(m), n = C.daTesto(t, 2026); assert.equal(C.inTesto(n), t); assert.equal(torna(n).usc, -16020);
  C.togli(n, "carta.pdf"); const z = torna(n); assert.deepEqual([z.usc, z.neu, z.manca], [-5010, -30020, 0]);  // senza la carta torna l'addebito
});

test("carta senza ancora l'addebito sul conto: in attesa e fuori dai totali", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("conto.pdf"), C.interpreta(Q1()));
  C.metti(m, pdf("dic.pdf"), C.interpreta(CARTA({ dal: "2026-12-01", al: "2026-12-31", totale_carta: -20, data_addebito: null, movimenti: [mv("2026-12-05", -20, "Bar", "Ristoranti e bar")] })));
  assert.equal(torna(m).usc, -5010); assert.equal(C.problemi(m)[0].tipo, "attesa");
  const n = C.daTesto(C.inTesto(m), 2026); assert.equal(n.mov.filter((x) => x.attesa).length, 1); assert.equal(torna(n).usc, -5010);
  assert.equal(C.statoEstratti(n, [pdf("dic.pdf")]).find((x) => x.file === "dic.pdf").stato, "attesa");
});

test("movimento saltato: differenza, aggiunta a mano, rilettura", () => {
  const m = C.vuoto(2026), rotto = JSON.parse(Q1()); rotto.movimenti.shift(); C.metti(m, pdf("c.pdf"), C.interpreta(JSON.stringify(rotto)));
  assert.equal(torna(m).manca, -5010); assert.equal(C.problemi(m)[0].importo, -5010);
  const x = C.aggiungiMovimento(m, "c.pdf", { data: "2026-01-05", importo: -5010, nome: "Spesa", cat: "Spesa" }); assert.equal(torna(m).manca, 0);
  C.metti(m, pdf("c.pdf"), C.interpreta(JSON.stringify(rotto))); assert.equal(torna(m).manca, 0);  // manca ancora: resta
  C.metti(m, pdf("c.pdf"), C.interpreta(Q1())); assert.equal(torna(m).manca, 0); assert.ok(!m.mov.some((k) => k.id === x.id));  // ora c'è: quello a mano va via
});

test("periodi sovrapposti, buchi e movimenti di altri anni", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("t1.pdf"), C.interpreta(Q1()));
  C.metti(m, pdf("gen.pdf"), C.interpreta(doc({ dal: "2026-01-01", al: "2026-01-31", saldo_iniziale: 1000, saldo_finale: 2449.9, movimenti: [mv("2026-01-05", -50.1, "Supermercato", "Spesa"), mv("2026-01-27", 1500, "Stipendio", "Stipendio")] })));
  assert.equal(torna(m).ent, 150000); assert.ok(C.problemi(m).some((p) => p.tipo === "sovrapposti"));
  const g = C.vuoto(2026), G = mv("2026-03-31", -7, "Bar", "Ristoranti e bar"); C.metti(g, pdf("t1.pdf"), C.interpreta(Q1([G]).replace("2149.7", "2142.7")));  // stesso giorno e stesso importo, ma riparte dal saldo di prima
  C.metti(g, pdf("t1 bis.pdf"), C.interpreta(doc({ dal: "2026-03-31", al: "2026-03-31", saldo_iniziale: 2142.7, saldo_finale: 2135.7, movimenti: [G] })));
  assert.equal(torna(g).sf, 213570); assert.equal(C.riepilogo(g).manca, 0); assert.deepEqual(C.problemi(g), []);
  const b = C.vuoto(2026); C.metti(b, pdf("t1.pdf"), C.interpreta(Q1()));
  C.metti(b, pdf("t3.pdf"), C.interpreta(doc({ dal: "2026-07-01", al: "2026-09-30", saldo_iniziale: 2000, saldo_finale: 1990, movimenti: [mv("2026-07-05", -10, "Bar", "Ristoranti e bar")] })));
  assert.equal(torna(b).manca, -14970); assert.equal(C.problemi(b)[0].tipo, "buco");
  const c = C.vuoto(2026); C.metti(c, pdf("a cavallo.pdf"), C.interpreta(doc({ dal: "2025-12-01", al: "2026-01-31", saldo_iniziale: 100, saldo_finale: 70, movimenti: [mv("2025-12-20", -10, "Bar", "Ristoranti e bar"), mv("2026-01-20", -20, "Bar", "Ristoranti e bar")] })));
  const r = torna(c); assert.deepEqual([r.si, r.sf, r.usc], [9000, 7000, -2000]);
});

test("conto deposito: saldi insieme, trasferimenti che si annullano, coppia ritrovata rileggendo il conto", () => {
  const b = C.vuoto(2026); C.metti(b, pdf("c.pdf"), C.interpreta(Q1([mv("2026-01-13", 500, "Giroconto", "Giroconti")]).replace("2149.7", "2649.7")));
  const j = JSON.parse(C.inTesto(b)), e = j.movimenti.find((x) => x.importo === 500);
  e.categoria = "Trasferimenti interni"; e.abbinato_a = "d2";
  const riga = (id, data, importo, nome, categoria, altro) => ({ id, data, valuta: data, data_acquisto: data, importo, nome, descrizione: nome, categoria, categoria_da: "claude", da_controllare: false, pagato_con: "conto deposito", file: null, ...altro });
  j.altri_conti = [{ conto: "Deposito Prova", tipo: "deposito", saldo_iniziale: 800, saldo_iniziale_da: "calcolato", movimenti: [riga("d1", "2026-01-09", -20, "Bollo", "Tasse"), riga("d2", "2026-01-13", -500, "Giroconto", "Trasferimenti interni", { abbinato_a: e.id })], saldo_finale: 280, saldo_finale_da: "scritto da te", variazione: -520 }];
  j.totale = { saldo_iniziale: 1800, saldo_finale: 2929.7 };
  const m = C.daTesto(JSON.stringify(j), 2026), r = torna(m);
  assert.deepEqual([r.si, r.sf, r.manca, r.usc], [180000, 292970, 0, -7010]); assert.deepEqual(r.conti.map((c) => c.sf), [264970, 28000]);
  const c = C.categorie(m, "neu").find((x) => x.nome === "Trasferimenti interni"); assert.deepEqual([c.n, c.tot], [2, 0]);
  const t = C.inTesto(m), k = JSON.parse(t); assert.deepEqual(k.altri_conti[0].movimenti.map(({ saldo_dopo, ...x }) => x), j.altri_conti[0].movimenti); assert.equal(k.altri_conti[0].saldo_iniziale_da, "calcolato");
  assert.deepEqual([k.saldo_finale, k.totale, k.altri_conti[0].movimenti[1].saldo_dopo], [2649.7, j.totale, 280]); assert.equal(C.inTesto(C.daTesto(t, 2026)), t);
  C.metti(m, pdf("c.pdf"), C.interpreta(Q1([mv("2026-01-13", 500, "Giroconto", "Giroconti")]).replace("2149.7", "2649.7")));
  const y = m.mov.find((x) => x.importo === 50000), z = m.mov.find((x) => x.id === "d2"); assert.deepEqual([y.cat, y.coppia, z.coppia], ["Trasferimenti interni", "d2", y.id]); assert.equal(torna(m).sf, 292970);
  m.altri[0].sf += 100; assert.equal(torna(m).manca, 100); assert.equal(C.problemi(m)[0].tipo, "altro conto");
});

test("analisi: patrimonio con l'investito, dividendi esclusi, ultimo mese completo", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("c.pdf"), C.interpreta(doc({ dal: "2026-01-01", al: "2026-03-20", saldo_iniziale: 1000, saldo_finale: 1550, movimenti: [mv("2026-01-10", 1000, "Stipendio", "Stipendio"), mv("2026-01-12", -300, "Acquisto ETF", "Investimenti"),
    mv("2026-02-10", -200, "Affitto", "Casa"), mv("2026-02-12", 100, "Vendita ETF", "Investimenti"), mv("2026-02-15", 10, "Dividendo ETF", "Investimenti"), mv("2026-03-05", -60, "Bar", "Ristoranti e bar")] })));
  C.impostaInvestito(m, 800000); const a = C.analisi(m);
  assert.deepEqual([a.liquido, a.investito, a.patrimonio, a.proventi], [155000, 820000, 975000, 1000]);
  assert.equal(a.fino, 2);
  assert.equal(C.categorie(m, "usc", a.fino).find((c) => c.nome === "Ristoranti e bar").tot, 0); assert.equal(C.categorie(m, "usc").find((c) => c.nome === "Ristoranti e bar").tot, -6000);
  const t = C.inTesto(m); assert.equal(JSON.parse(t).investito_iniziale, 8000); assert.equal(C.inTesto(C.daTesto(t, 2026)), t);
});

test("investito: costo dei titoli ancora posseduti, anche con nomi scritti in modo diverso", () => {
  const m = C.vuoto(2026), inv = (data, importo, nome, quote) => ({ ...mv(data, importo, nome, "Investimenti"), descrizione: "Compravendita Titoli: " + nome + ": " + quote });
  C.metti(m, pdf("c.pdf"), C.interpreta(doc({ dal: "2026-01-01", al: "2026-02-28", saldo_iniziale: 5000, saldo_finale: 3490, movimenti: [
    inv("2026-01-07", 90, "Vendita ETF/ETC ALFA CORE EUR CORPORATE BOND UCITS ETF DIST", "10,000"), inv("2026-01-08", -1000, "Acquisto ETF/ETC BETA MSCI NORTH AMER UCITS ETF", "1.000, 000"),
    inv("2026-01-09", -1100, "Acquisto ETF/ETC GAMMA GOLD ETC", "11,000"), inv("2026-01-20", 400, "Vendita ETF/ETC BETA MSCI NORTH AMER UCITS ETF", "300,000"), inv("2026-02-10", 100, "Vendita ETF/ETC MAI VISTO", "1,000")] })));
  m.altro.investimenti_iniziali = [{ titolo: "Alfa Euro Corporate Bond", quote: 10, costo: 100 }, { titolo: "Beta MSCI North America", quote: 500, costo: 500 }, { titolo: "Alfa Prime Euro Govies", quote: 7, costo: 70 }]; C.impostaInvestito(m, 67000);
  const a = C.analisi(m);  // Beta: (500 + 1000) / 1500 × 300 = 300 di costo; quello mai visto vale l'incasso
  assert.deepEqual([a.acquisti, a.vendite, a.costoVenduto, a.incerte, a.investito, a.realizzato], [210000, 59000, 50000, 1, 227000, 9000]);
  assert.deepEqual(a.titoli.map((x) => [x.titolo, x.quote, x.costo]), [["Beta MSCI North America", 1200, 120000], ["GAMMA GOLD ETC", 11, 110000], ["Alfa Prime Euro Govies", 7, 7000]]);
  assert.deepEqual([a.patrimonio0, a.variazione], [567000, 349000 + 227000 - 567000]);
});

test("analisi con il portafoglio: investito e titoli sono i suoi se è lo stesso, altrimenti quelli dei conti", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("c.pdf"), C.interpreta(doc({ dal: "2026-01-01", al: "2026-01-31", saldo_iniziale: 5000, saldo_finale: 3992, movimenti: [mv("2026-01-12", -1008, "Acquisto ETF ALFA", "Investimenti")] })));
  const pf = (inizio, acquisti) => ({ nome: "Prova V1", anni: { 2026: { inizio, acquisti, vendite: 0, costoVenduto: 0, fine: inizio + acquisti } }, titoli: [{ titolo: "Alfa", quote: 10, costo: inizio + acquisti }] });
  C.impostaInvestito(m, 200800); const a = C.analisi(m, pf(200000, 100000)); assert.deepEqual([a.portafoglio, a.inv0, a.acquisti, a.investito, a.patrimonio0, a.patrimonio, a.titoli.length], ["Prova V1", 200000, 100000, 300000, 700000, 699200, 1]);
  for (const altro of [undefined, null, {}, { anni: { 2026: {} } }, pf(500000, 100000), { ...pf(200000, 100000), anni: { 2025: {} } }]) { const b = C.analisi(m, altro); assert.deepEqual([b.portafoglio, b.investito], [null, 301600]); }
  m.inv0 = null; assert.equal(C.analisi(m, pf(200000, 100000)).investito, 300000); assert.equal(C.analisi(m, pf(200000, 150000)).portafoglio, null);
});

test("andamento: il saldo complessivo parte da fine anno prima, per giorno e per mese, e comprare titoli non lo abbassa", () => {
  const somme = (m, a) => {
    const n = C.andamento(m, a); let v = n.si; for (const g of n.giorni) { assert.equal(g.v, v + g.ent + g.usc + g.neu + g.manca); v = g.v; } assert.equal(v, n.sf);
    v = n.si; for (const g of n.mesi.filter(Boolean)) { assert.equal(g.da, v); assert.equal(g.a, g.da + g.ent + g.usc + g.neu + g.manca); v = g.a; } assert.equal(v, n.sf);
    const tot = (p) => p.conti.reduce((s, x) => s + x, 0) + (p.investito || 0); assert.equal(tot(n.parti), n.si); for (const g of n.mesi.filter(Boolean)) assert.equal(tot(g.parti), g.a);  // la composizione dà sempre il saldo
    assert.deepEqual(n.mesi.filter(Boolean).at(-1).parti, { conti: a.conti.map((c) => c.sf), investito: n.conInvestito ? a.investito : null }); return n;
  };
  const m = C.vuoto(2026); C.metti(m, pdf("c.pdf"), C.interpreta(doc({ dal: "2026-01-01", al: "2026-02-28", saldo_iniziale: 5000, saldo_finale: 4710, movimenti: [mv("2026-01-10", 1000, "Stipendio", "Stipendio"), mv("2026-01-12", -1008, "Acquisto ETF BETA", "Investimenti"),
    mv("2026-02-03", 610, "Vendita ETF BETA", "Investimenti"), mv("2026-02-10", -900, "Affitto", "Casa"), mv("2026-02-15", 8, "Dividendo BETA", "Investimenti")] })));
  m.altri = [{ id: "alt1", nome: "Deposito", tipo: "deposito", si: 200000, sf: 200000, altro: {} }];
  const torna = (x, conInv) => {  // entrate, uscite e il resto fanno il risultato; le differenze dei conti e dell'investito pure
    const s = (xx) => xx.reduce((t, v) => t + v, 0); assert.equal(x.anno.ent + x.anno.usc + s(Object.values(x.anno.altro)), x.risultato); assert.equal(s(x.anno.delta.conti) + (x.anno.delta.investito || 0), x.risultato);
    assert.deepEqual([x.conInvestito, x.anno.altro.manca], [conInv, 0]); if (conInv) assert.equal(x.risultato, x.variazione); };
  torna(C.analisi(m), false);
  const soli = somme(m, C.analisi(m)); assert.deepEqual([soli.conInvestito, soli.si, soli.sf, soli.giorni.length], [false, 700000, 671000, 59]);  // investito di partenza sconosciuto: i soli conti
  C.impostaInvestito(m, 0); const a = C.analisi(m), n = somme(m, a); assert.deepEqual([n.conInvestito, n.si, n.sf], [true, a.patrimonio0, a.patrimonio]); assert.deepEqual(n.mesi.slice(2), Array(10).fill(null));
  assert.equal(n.giorni.at(-1).manca, 0); assert.equal(n.mesi[0].neu, 0); assert.equal(n.giorni.find((g) => g.d === "2026-01-12").v, 800000);
  const pf = { nome: "P V1", titoli: [], anni: { 2026: { inizio: 0, acquisti: 100000, vendite: 61800, costoVenduto: 60000, fine: 40000 } } }; const b = C.analisi(m, pf), q = somme(m, b); torna(a, true); torna(b, true); assert.equal(a.anno.altro.commissioni, 0); assert.ok(b.anno.altro.commissioni < 0);
  assert.deepEqual([b.investito, q.sf, q.giorni.at(-1).manca], [40000, 511000 - 40000 + 200000 + 40000, 0]); assert.equal(q.mesi[0].neu + q.mesi[1].neu, -1600 + 1800 + 800);  // commissioni, guadagno, dividendo
  m.estratti[0].sf += 500; assert.equal(somme(m, C.analisi(m)).mesi[1].manca, 500);
  assert.equal(C.andamento(C.vuoto(2026), C.analisi(C.vuoto(2026))), null);
});

test("categorie: simili, regole per i prossimi, annulla, scelte tenute nella rilettura", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("c.pdf"), C.interpreta(Q1([mv("2026-03-10", -5, "Supermercato", "Altro", { sicura: false }), mv("2026-03-11", 5, "Rimborso", "Categoria che non esiste")])));
  assert.equal(C.riepilogo(m).incerti, 2); const x = m.mov.find((k) => k.nome === "Supermercato");
  const r = C.impostaCategoria(m, x.id, "Casa", true); assert.equal(r.cambiati, 2); assert.equal(C.categorie(m, "usc")[0].tot, -5510);
  r.annulla(); assert.equal(x.cat, "Spesa"); assert.deepEqual(m.regole, {});
  C.impostaCategoria(m, x.id, "Casa", true); C.metti(m, pdf("c.pdf"), C.interpreta(Q1())); const y = m.mov.find((k) => k.nome === "Supermercato"); assert.deepEqual([y.cat, y.chi], ["Casa", "tu"]);
});

test("file rovinati o di altri: errore, mai dati a metà", () => {
  for (const t of ["{", "[]", "{}", JSON.stringify({ anno: 2025, movimenti: [], estratti: [] }), JSON.stringify({ anno: 2026, versione: 99, movimenti: [], estratti: [] }), JSON.stringify({ anno: 2026, estratti: [], movimenti: [{ data: "2026-13-40", importo: 1 }] })]) assert.throws(() => C.daTesto(t, 2026), /2026\.json/);
  const j = JSON.parse(C.inTesto(C.daTesto(JSON.stringify({ anno: 2026, conto: "X", mio_campo: [1], saldo_iniziale: 10, saldo_finale: 9, estratti: [], movimenti: [{ data: "2026-01-02", importo: -1, nome: "A", categoria: "Spesa", cambio: 1.1 }] }), 2026)));
  assert.deepEqual([j.mio_campo, j.movimenti[0].cambio, j.saldo_finale], [[1], 1.1, 9]);  // i campi che non conosco restano
});

const risposta = (testo) => ({ status: 200, corpo: JSON.stringify({ status: "completed", steps: [{ type: "thought" }, { type: "model_output", content: [{ type: "text", text: testo }] }] }) });
const subito = () => Promise.resolve();
test("lettura: rilegge se i saldi non tornano, ritenta se occupato, si ferma sulla chiave", async () => {
  const m = C.vuoto(2026), rotto = JSON.parse(Q1()); rotto.movimenti.pop(); const giro = [risposta(JSON.stringify(rotto)), { status: 503, corpo: "" }, risposta(Q1())], viste = [];
  const d = await C.leggiPdf(m, "c.pdf", async (x) => { viste.push(x); return giro.shift(); }, null, subito);
  assert.equal(d.mov.length, 4); assert.equal(viste.length, 3); assert.equal(viste[0].corpo.input[0].data, "@PDF"); assert.equal(viste[0].corpo.store, false); assert.match(viste[2].corpo.input[1].text, /200,00/);
  await assert.rejects(C.leggiPdf(m, "c.pdf", async () => ({ status: 400, corpo: '[{"error":{"message":"API key not valid.","details":[{"reason":"API_KEY_INVALID"}]}}]' }), null, subito), (e) => e.chiave === true);
  await assert.rejects(C.leggiPdf(m, "c.pdf", async () => ({ status: 200, corpo: '{"status":"incomplete","steps":[]}' }), null, subito), /troppo lungo/);
});

test("tipo di operazione: dalle parole della banca, la carta di credito dal conto", () => {
  const op = (testo, conto = "conto") => C.tipoOp({ testo, conto });
  for (const [t, v] of [["Pagamento Carta: SUPERMERCATO", "Carta di debito"], ["Bonifico In Uscita: affitto", "Bonifici"], ["Accredito Bonifico Estero", "Bonifici"], ["Accredito Stipendio/Pensione", "Stipendio"], ["Commissione Prelievo Europa", "Commissioni e imposte"], ["Prelievo Carta", "Prelievi"],
    ["Imposta Di Bollo Trading", "Commissioni e imposte"], ["F24", "Commissioni e imposte"], ["Rimborso Addebito Diretto", "Addebiti diretti"], ["Compravendita Titoli: ETF", "Titoli"], ["Cedole/Dividendi/Premi Estr.", "Titoli"], ["Giroconto a Conto", "Giroconti"], ["Storno Scrittura", "Altre operazioni"], ["", "Altre operazioni"]]) assert.equal(op(t), v, t);
  assert.equal(op("Commissione estero", "carta"), "Carta di credito"); for (const v of ["Bonifici", "Altre operazioni"]) assert.ok(C.OPERAZIONI.includes(v));
});

test("filtri dell'estratto conto: i totali sono quelli della Panoramica, per categoria, mese e tipo", () => {
  const m = C.vuoto(2026); C.metti(m, pdf("conto.pdf"), C.interpreta(Q1())); C.metti(m, pdf("carta.pdf"), C.interpreta(CARTA()));
  const mm = C.movimenti(m), tot = (f) => C.filtra(m, mm, f).reduce((s, x) => s + x.importo, 0), a = C.analisi(m, null);
  assert.equal(C.filtra(m, mm).length, mm.length); assert.equal(C.filtra(m, mm, { da: "", al: "", cat: "", tipo: "", conto: "", file: "", incerte: false }).length, mm.length);
  for (const t of ["usc", "ent", "neu"]) for (const c of C.categorie(m, t)) { assert.equal(tot({ cat: c.nome }), c.tot, c.nome); [31, 28, 31].forEach((g, i) => assert.equal(tot({ cat: c.nome, da: `2026-0${i + 1}-01`, al: `2026-0${i + 1}-${g}` }), c.mesi[i], c.nome + " " + (i + 1))); }
  assert.deepEqual([tot({ tipo: "usc" }), tot({ tipo: "ent" })], [a.anno.usc, a.anno.ent]);
  assert.equal(C.OPERAZIONI.reduce((n, o) => n + C.filtra(m, mm, { tipo: o }).length, 0), mm.length);  // ogni movimento ha un tipo solo
  assert.deepEqual(C.filtra(m, mm, { tipo: "Carta di credito" }).map((x) => x.file), Array(3).fill("carta.pdf")); assert.ok(C.filtra(m, mm, { tipo: "Carta di credito" }).every((x) => x.data === "2026-02-10"));  // contano nel giorno dell'addebito
  assert.equal(C.filtra(m, mm, { conto: "carta", file: "conto.pdf" }).length, 0); assert.equal(C.filtra(m, mm, { incerte: true }).length, mm.filter((x) => x.inc).length);
});

test("il mutuo è una categoria a parte, anche nei file di prima", () => {
  const riga = (id, nome, categoria_da, categoria = "Casa") => ({ id, data: "2026-02-03", importo: -500, nome, descrizione: "Bonifico In Uscita", categoria, categoria_da, da_controllare: false });
  const m = C.daTesto(JSON.stringify({ anno: 2026, saldo_iniziale: 5000, saldo_finale: 3000, estratti: [], movimenti: [riga("a", "Bonifico per mutuo", "claude"), riga("b", "Rata mutuo", "gemini"), riga("c", "Rata mutuo", "tu"), riga("d", "Affitto", "gemini")] }), 2026);
  assert.deepEqual(m.mov.map((x) => x.cat), ["Mutuo", "Mutuo", "Casa", "Casa"]);  // la scelta fatta a mano resta
  assert.equal(torna(m).usc, -200000); assert.ok(JSON.stringify(C.richiesta(m)).includes("Mutuo (le rate"));
  const t = C.inTesto(m); assert.equal(C.inTesto(C.daTesto(t, 2026)), t);
});

test("anni chiusi: investito dalle righe, fotografie di fine anno che si passano il testimone", () => {
  let n = 0; const riga = (data, importo, nome, categoria, variazione_investito) => ({ id: "r" + ++n, data, importo, nome, descrizione: nome.toUpperCase(), categoria, categoria_da: "claude", da_controllare: false, ...(variazione_investito == null ? {} : { variazione_investito }) });
  const foto = (data, a, b, c) => ({ data, conto_corrente: a, conto_deposito: b, investito: c, totale: a + b + c });
  const uno = { anno: 2024, conto: "Conto Prova", aggiornato_al: "2024-12-31", patrimonio: { inizio: foto("2024-01-01", 1000, 500, 300), fine: foto("2024-12-31", 1172, 500, 192), risultato: 64 }, saldo_iniziale: 1000, saldo_finale: 1172, investito_iniziale: 300, investimenti_iniziali: [{ titolo: "Fondo Dividendo Prova", quote: null, costo: 300 }], investito_finale: 192, investimenti_finali: [{ titolo: "ETF Uno", quote: 4, costo: 192 }], estratti: [{ file: "2024.pdf", dal: "2024-01-01", al: "2024-12-31", saldo_iniziale: 1000, saldo_finale: 1172 }],
    movimenti: [riga("2024-02-01", 330, "Rimborso Fondo Dividendo Prova", "Investimenti", -300), riga("2024-03-01", -200, "Acquisto ETF Uno", "Investimenti", 192), riga("2024-04-01", 5, "Dividendo ETF Uno", "Investimenti"), riga("2024-04-02", -5, "Dividendo ETF Uno (storno)", "Investimenti"), riga("2024-06-01", 42, "Rimborso", "Rimborsi")],
    altri_conti: [{ conto: "Deposito Prova", tipo: "deposito", saldo_iniziale: 500, saldo_finale: 500, movimenti: [] }] };
  const m = C.daTesto(JSON.stringify(uno), 2024), a = C.analisi(m), f = C.fotografia(m, a);
  assert.deepEqual([a.investito, a.acquisti, a.costoVenduto, a.realizzato, a.proventi, a.incerte, a.risultato], [19200, 19200, 30000, 3000, 0, 0, 6400]);
  assert.deepEqual(a.titoli.map((t) => t.titolo), ["ETF Uno"]); assert.deepEqual(a.anno.altro, { giroconti: 0, proventi: 0, realizzato: 3000, commissioni: -800, manca: 0 });
  assert.deepEqual([f.chiuso, f.totale, f.conti.map((c) => c.saldo)], [true, 186400, [117200, 50000]]);
  const an = C.andamento(m, a); assert.deepEqual([an.mesi[1].parti.investito, an.mesi[2].parti.investito, an.mesi[11].a], [0, 19200, 186400]); assert.equal(an.giorni.at(-1).investito, 19200);
  // un portafoglio che comincia quell'anno non è quello di questi conti, anche se finisce uguale
  assert.equal(C.analisi(m, { nome: "P", titoli: [], anni: { 2024: { inizio: 0, acquisti: 19200, vendite: 0, costoVenduto: 0, fine: 19200 } } }).portafoglio, null);
  const j = JSON.parse(C.inTesto(m)); assert.deepEqual(j.patrimonio, uno.patrimonio); assert.equal(j.investimenti_finali.length, 1); assert.equal(j.movimenti[0].variazione_investito, -300);
  m.mov.find((x) => x.importo === 4200).importo = 5200; m.estratti[0].sf += 1000; m.mov.find((x) => x.importo === -20000).altro.variazione_investito = 190;  // se cambiano i movimenti cambiano anche le fotografie
  const z = JSON.parse(C.inTesto(m)); assert.deepEqual([z.patrimonio.fine.totale, z.patrimonio.risultato, z.investito_finale, "investimenti_finali" in z], [1872, 72, 190, false]);
});
