/* Lo script che legge le email di ING (drive/mymoney_email.gs), con Gmail e Drive finti, e la stima dei movimenti che ne ricava conti.js. Dati inventati */
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs"), path = require("node:path"), vm = require("node:vm");
const C = require("../conti.js");

const pagina = (dentro, conto = "Conto Corrente Arancio: 123") => `<html><head><title>Avviso</title><style>.a{width:50%}</style></head><body><td>ING</td><td><br>Ciao <span>MARIO</span>,<br><!--dem--><p>${dentro}</p><!--/dem--><br>A presto,<br>il team ING</td><td><strong>Dati Identificativi</strong><br/>MARIO R.<br />Ultime 3 cifre ${conto}</td><td>Serve una mano? <a href="#">Aiuto</a> importo 999 euro</td></body></html>`;
const AVV = {
  debito: (imp, chi, g, ora = "10:00:00") => pagina(`hai autorizzato un&nbsp;<strong>pagamento con la tua Carta di Debito Mastercard </strong>che termina con 0001:</p><ul><li>Importo: <strong>${imp} euro&nbsp;</strong></li><li>Esercente: <strong>${chi}    </strong></li><li>Data: <strong>${g}</strong>&nbsp;</li><li>Ora: <strong>${ora}</strong></li></ul><p>`, "Conto Arancio: 999"),
  prelievo: (imp, g) => pagina(`ti confermiamo il <strong>prelievo contanti con Carta di Debito</strong> Mastercard n. ****0001 di ${imp} euro avvenuto in data ${g} alle ore 12:00 dal Conto Corrente Arancio ****123.`),
  credito: (imp, chi, g) => pagina(`l&#39;operazione &egrave; stata autorizzata:</p><ul><li><strong>Carta di credito n. ***0002</strong></li><li><strong>${imp} EUR</strong></li><li><strong>${chi}</strong></li><li><strong>${g}</strong>,<strong> 15:46&nbsp;</strong></li></ul><p>`, "Conto Arancio: 999"),
  stipendio: (imp, g) => pagina(`in data ${g} &egrave; stato accreditato lo stipendio o la pensione di ${imp} euro sul tuo Conto Corrente Arancio n. *123.`),
  entrata: (imp, g) => pagina(`in data ${g} e' stato accreditato un bonifico di importo ${imp} euro sul tuo Conto Corrente Arancio *123.`),
  addebito: (imp, g, c = "123") => pagina(`in data ${g} sono stati addebitati ${imp} euro sul tuo Conto Corrente Arancio *${c}, per il pagamento di una domiciliazione.`, "Conto Corrente Arancio: " + c),
  bonifico: (imp, chi, trn) => pagina(`ti confermiamo che&nbsp;<strong>&egrave; stato eseguito un bonifico istantaneo</strong>&nbsp;dal tuo Conto Corrente Arancio&nbsp;n. ****00123.</p><ul><li>Beneficiario:&nbsp;${chi}</li><li>IBAN beneficiario: IT00X0000000000000000000001</li><li>Importo: ${imp} euro</li><li>TRN: ${trn}</li></ul><p>`),
  giroconto: (imp) => pagina(`il giroconto richiesto dal tuo Conto Corrente Arancio e' stato eseguito.</p><p>Importo: ${imp} euro`),
  f24: (imp) => pagina(`oggi &egrave; stato richiesto il pagamento di un F24 dal tuo Conto Corrente Arancio per l&rsquo;importo di ${imp} euro.`),
};
const it = (iso) => iso.split("-").reverse().join("/");
let n = 0; const msg = (data, html, oggetto = "Avviso di addebito", da = "ING <info.it@ing.com>") => ({ id: "m" + String(++n).padStart(3, "0"), data, html, oggetto, da });

/* ---- Google finto: solo quello che lo script usa */
const SCRIPT = fs.readFileSync(path.join(__dirname, "..", "drive", "mymoney_email.gs"), "utf8");
function google({ posta, ora, testoPiano, vuoto = false }) {
  const iter = (a) => { let i = 0; return { hasNext: () => i < a.length, next: () => a[i++] }; };
  const cart = (nome, su) => { const c = { nome, files: [], getName: () => nome, getParents: () => iter(su ? [su] : []), getFilesByName: (x) => iter(c.files.filter((f) => f.nome === x)), createFile: (x, t) => { const f = file(x, t, c); c.files.push(f); return f; } }; return c; };
  const file = (nome, testo, c) => { const f = { nome, testo, getName: () => nome, quando: +stato.ora, scritture: 1, getParents: () => iter([c]), getLastUpdated: () => new Date(f.quando), getBlob: () => ({ getDataAsString: () => f.testo }), setContent: (t) => { f.testo = t; f.quando = +stato.ora; f.scritture++; } }; return f; };
  const stato = { ora: new Date(ora), posta, letti: [], trigger: [], blocchi: 0 };
  const casa = cart("Cassetto"), altra = cart("Download"); stato.casa = casa; stato.altra = altra;
  altra.files.push(file("Demo_V1.json", "{}", altra), Object.assign(file("2026.json", "{}", altra), { quando: +stato.ora + 9 })); if (!vuoto) casa.files.push(Object.assign(file("Demo_V2.json", "{}", casa), { quando: +stato.ora + 1 }));
  class Ora extends Date { constructor(...a) { super(...(a.length ? a : [stato.ora])); } }
  const G = {
    Date: Ora, console: { log() {} },
    LockService: { getScriptLock: () => ({ tryLock: () => (stato.blocchi++, true), releaseLock: () => { stato.blocchi--; } }) },
    ScriptApp: { getProjectTriggers: () => stato.trigger, deleteTrigger: (t) => { stato.trigger = stato.trigger.filter((x) => x !== t); }, newTrigger: (f) => ({ timeBased: () => ({ everyMinutes: (m) => ({ create: () => stato.trigger.push({ m, getHandlerFunction: () => f }) }) }) }) },
    DriveApp: { searchFiles: (q) => iter([altra, casa].flatMap((c) => c.files).filter((f) => q.includes("mimeType") || q.includes(`'${f.nome}'`))), getFolderById: () => casa },
    Utilities: { base64DecodeWebSafe: (s) => [...Buffer.from(s, "base64url")], newBlob: (b) => ({ getDataAsString: () => Buffer.from(b).toString("utf8") }) },
    Gmail: { Users: { Messages: {
      list: (_, o) => { const dal = +/after:(\d+)/.exec(o.q)[1] * 1000, tutti = stato.posta.filter((m) => Date.parse(m.data) >= dal), da = +(o.pageToken || 0); return { messages: tutti.slice(da, da + 2).map((m) => ({ id: m.id })), ...(da + 2 < tutti.length ? { nextPageToken: String(da + 2) } : {}) }; },
      get: (_, id) => { stato.letti.push(id); const m = stato.posta.find((x) => x.id === id), d = Buffer.from(m.html); return { internalDate: String(Date.parse(m.data)), payload: { mimeType: "multipart/alternative", headers: [{ name: "From", value: m.da }, { name: "Subject", value: m.oggetto }], parts: [{ mimeType: "text/html", body: { data: testoPiano ? d.toString("base64url") : [...d] } }] } }; },
    } } },
  };
  vm.createContext(G); vm.runInContext(SCRIPT, G); return { G, stato, file: () => casa.files.find((f) => f.nome === "email-ing.json") };
}
const postaDa = (posta, ora) => { const g = google({ posta, ora }); g.G.aggiorna(); return C.leggiEmail(g.file().testo); };

test("lo script scrive gli avvisi accanto ai conti, senza pubblicità e senza rileggere quelli già letti", () => {
  for (const testoPiano of [true, false]) {
    const posta = [msg("2026-04-02T08:00:00Z", AVV.debito("12,5", "BAR PROVA            ROMA", "02/04/2026")), msg("2026-04-03T08:00:00Z", pagina("Messaggio con finalità promozionale: 100 euro per te")), msg("2026-04-03T09:00:00Z", pagina("Il 10 paghi la carta")), msg("2026-04-03T09:00:00Z", AVV.debito("1", "FINTO", "03/04/2026"), "x", "ING <info@ing.com.finto.example>"), msg("2025-01-03T09:00:00Z", AVV.debito("7", "VECCHIO", "03/01/2025"))];
    const g = google({ posta, ora: "2026-04-04T10:00:00Z", testoPiano }); g.G.installa(); g.G.installa();
    assert.deepEqual([g.stato.trigger.length, g.stato.trigger[0].m, g.stato.blocchi], [1, 30, 0]);  // reinstallare non raddoppia
    const j = JSON.parse(g.file().testo); assert.deepEqual([j.tipo, j.aggiornato, j.email.length], ["email-ing", "2026-04-04T10:00:00.000Z", 1]);
    assert.match(j.email[0].testo, /che termina con 0001: Importo: 12,5 euro Esercente: BAR PROVA ROMA Data: 02\/04\/2026/); assert.doesNotMatch(j.email[0].testo, /999 euro|width/);
    assert.equal(g.file().scritture, 1); g.stato.ora = new Date("2026-04-04T10:30:00Z"); g.G.aggiorna(); assert.equal(g.file().scritture, 1);  // niente di nuovo
    g.stato.letti.length = 0; posta.push(msg("2026-04-04T10:40:00Z", AVV.f24("30", "")));
    g.stato.ora = new Date("2026-04-04T11:00:00Z"); g.G.aggiorna(); assert.equal(JSON.parse(g.file().testo).email.length, 2); assert.ok(!g.stato.letti.includes(j.email[0].id));
    g.stato.ora = new Date("2026-04-04T18:00:00Z"); g.G.aggiorna(); assert.equal(JSON.parse(g.file().testo).aggiornato, "2026-04-04T18:00:00.000Z");  // il segno che la lettura funziona
    g.stato.ora = new Date("2026-09-30T18:00:00Z"); g.G.aggiorna(); assert.equal(JSON.parse(g.file().testo).email.length, 0);  // le vecchie escono
    g.file().testo = "rotto"; g.G.aggiorna(); assert.equal(JSON.parse(g.file().testo).tipo, "email-ing"); g.G.disinstalla(); assert.equal(g.stato.trigger.length, 0);
  }
  const g = google({ posta: [], ora: "2026-04-04T10:00:00Z" }); assert.equal(g.G.cartella_().getName(), "Cassetto");  // accanto al portafoglio più recente: i file dei conti scaricati altrove non contano
  g.G.aggiorna(); g.stato.altra.files[0].quando += 1e9; assert.equal(g.G.cartella_().getName(), "Cassetto");  // poi resta dov'è
  const v = google({ posta: [], ora: "2026-04-04T10:00:00Z", vuoto: true }); v.stato.altra.files.length = 0; assert.throws(() => v.G.cartella_(), /CARTELLA/);
});

test("ogni tipo di avviso diventa un'operazione", () => {
  const g = "2026-04-02", d = g + "T08:00:00Z", p = postaDa([msg(d, AVV.debito("1.012,5", "BAR PROVA            ROMA", it(g))), msg(d, AVV.prelievo("70", it(g))), msg(d, AVV.credito("4.0", "CINEMA PROVA", it(g))), msg(d, AVV.stipendio("1500.00", it(g))), msg(d, AVV.entrata("29.15", it(g))), msg(d, AVV.addebito("214.31", it(g))), msg(d, AVV.bonifico("50.00", "Anna Prova", "TRNPROVA1")), msg(d, AVV.giroconto("200")), msg("2026-04-02T22:30:00Z", AVV.f24("1230")),
    msg(d, pagina("il bonifico istantaneo di 50 euro non e' stato eseguito")), msg(d, pagina("abbiamo ricevuto la richiesta di rimborso di 12.00 euro"), "Richiesta rimborso addebito diretto")], "2026-04-05T10:00:00Z");
  assert.deepEqual(p.ops.map((o) => [o.tipo, o.importo, o.data]).sort(), [["addebito", -21431, g], ["bonifico", -5000, g], ["credito", -400, g], ["debito", -101250, g], ["entrata", 2915, g], ["f24", -123000, "2026-04-03"], ["giroconto", -20000, g], ["prelievo", -7000, g], ["stipendio", 150000, g]]);  // f24: la data è quella dell'email, in Italia
  assert.equal(p.ops.find((o) => o.tipo === "debito").chi, "BAR PROVA ROMA"); assert.deepEqual([p.ops.find((o) => o.tipo === "bonifico").trn, p.ops.find((o) => o.tipo === "bonifico").chi], ["TRNPROVA1", "Anna Prova"]);
  assert.deepEqual(p.ignote.map((x) => x.oggetto), ["Richiesta rimborso addebito diretto"]);
  assert.throws(() => C.leggiEmail("{}"), /formato/); assert.throws(() => C.leggiEmail("x"), /JSON/);
});

/* ---- la stima: l'estratto finisce il 31 marzo 2026 con 2000 € */
let r = 0; const riga = (data, importo, nome, descrizione, categoria, acquisto = data, altro = {}) => ({ id: "r" + ++r, data, valuta: data, data_acquisto: acquisto, importo, nome, descrizione, categoria, categoria_da: "gemini", da_controllare: false, pagato_con: "conto", file: "t1.pdf", ...altro });
function conti(anno = 2026) {
  const mov = [riga("2026-02-02", -30, "Bar Prova", "Pagamento effettuato con Carta di Debito n. ****0001 presso BAR PROVA ROMA - Transazione", "Ristoranti e bar"), riga("2026-02-27", 1500, "Azienda Prova", "Accredito Stipendio Azienda Prova", "Stipendio"),
    riga("2026-03-28", -20, "Bar Prova", "Pagamento effettuato con Carta di Debito n. ****0001 presso BAR PROVA ROMA - Transazione", "Ristoranti e bar", "2026-03-26"), riga("2026-03-30", -50, "Anna Prova", "Bonifico In Uscita N. TRNPROVA0 IT00X0000000000000000000001 Anna Prova", "Regali"), riga("2026-03-31", -9, "Bollo", "Imposta di bollo rapporto 00000123", "Tasse")];
  const tot = mov.reduce((s, x) => s + Math.round(x.importo * 100), 0) / 100;
  return C.daTesto(JSON.stringify({ anno, conto: "Conto Prova", saldo_iniziale: 2000 - tot, saldo_finale: 2000, investito_iniziale: 0, investito_finale: 0, movimenti: mov, estratti: [{ file: "t1.pdf", dal: "2026-01-01", al: "2026-03-31", saldo_iniziale: 2000 - tot, saldo_finale: 2000, movimenti: mov.length }], addebiti_carta: [], altri_conti: [{ conto: "Deposito Prova", tipo: "deposito", saldo_iniziale: 500, saldo_finale: 500, movimenti: [] }] }), anno);
}
const EMAIL = () => [
  msg("2026-03-26T09:00:00Z", AVV.debito("20", "BAR PROVA            ROMA", "26/03/2026")), msg("2026-03-30T09:00:00Z", AVV.bonifico("50.00", "Anna Prova", "TRNPROVA0")),  // già nell'estratto
  msg("2026-03-20T09:00:00Z", AVV.debito("88", "MAI ADDEBITATO", "20/03/2026")),  // annullata: l'estratto arriva ben oltre e non c'è
  msg("2026-03-31T09:00:00Z", AVV.debito("15,5", "BAR PROVA            ROMA", "31/03/2026")), msg("2026-04-03T09:00:00Z", AVV.debito("40", "FARMACIA PROVA        ROMA", "03/04/2026", "11:00:00")), msg("2026-04-03T09:01:00Z", AVV.debito("40", "FARMACIA PROVA        ROMA", "03/04/2026", "11:01:00")),  // la seconda è una ripetizione
  msg("2026-04-04T09:00:00Z", AVV.stipendio("1500.00", "04/04/2026")), msg("2026-04-04T09:00:00Z", AVV.addebito("60.00", "04/04/2026")), msg("2026-04-04T09:00:00Z", AVV.addebito("300.00", "04/04/2026", "777")),  // 777: un altro conto
  msg("2026-03-15T09:00:00Z", AVV.credito("12.0", "CINEMA PROVA", "15/03/2026")), msg("2026-04-05T09:00:00Z", AVV.credito("8.0", "CINEMA PROVA", "05/04/2026")),
];
const POSTA = (ora) => postaDa(EMAIL(), ora);

test("dopo l'ultimo estratto contano solo le operazioni che non ci sono, segnate come stimate", () => {
  const m = conti(), prima = C.inTesto(m), s = C.stima([m], POSTA("2026-04-06T10:00:00Z"), "2026-04-06"), st = m.mov.filter((x) => x.stima);
  assert.deepEqual([s.dal, s.al, s.n, s.altre, s.servono], ["2026-03-31", "2026-04-06", 4, 1, []]);
  assert.deepEqual(st.map((x) => [x.data, x.acquisto, x.importo, x.nome, x.cat]).sort(), [["2026-04-02", "2026-03-31", -1550, "Bar Prova", "Ristoranti e bar"], ["2026-04-04", "2026-04-04", -6000, "Addebito diretto", "Bollette"], ["2026-04-04", "2026-04-04", 150000, "Azienda Prova", "Stipendio"], ["2026-04-05", "2026-04-03", -4000, "FARMACIA PROVA ROMA", "Salute"]]);
  assert.deepEqual(s.inArrivo.map((x) => [x.data, x.importo]), [["2026-04-10", -1200], ["2026-05-10", -800]]);
  const q = C.riepilogo(m), f = C.fotografia(m); assert.deepEqual([q.sf, q.manca, q.al, f.stima, f.chiuso, f.totale], [250000 + 138450, 0, "2026-04-06", true, false, 388450]); assert.deepEqual(C.problemi(m), []);
  assert.equal(C.inTesto(m), prima);  // il file resta quello degli estratti
  C.stima([m], POSTA("2026-04-06T10:00:00Z"), "2026-04-06"); assert.equal(m.mov.filter((x) => x.stima).length, 4);  // si può rifare
  const dopo = C.stima([m], POSTA("2026-04-12T10:00:00Z"), "2026-04-12"); assert.deepEqual([dopo.n, dopo.inArrivo.length, C.riepilogo(m).sf], [5, 1, 387250]);  // il 10 la carta si addebita
  assert.equal(C.stima([m], null, "2026-04-12"), null); assert.equal(C.inTesto(m), prima); assert.equal(C.riepilogo(m).sf, 250000); assert.ok(!m.stima);
});

test("quando arriva l'estratto vero le stime che contiene spariscono", () => {
  const m = conti(), posta = POSTA("2026-04-06T10:00:00Z"); C.stima([m], posta, "2026-04-06"); C.impostaCategoria(m, m.mov.find((x) => x.stima && x.importo === -6000).id, "Casa", false);
  const v = (data, valuta, importo, nome, descrizione, categoria) => ({ data, valuta, importo, descrizione, nome, categoria, sicura: true });
  C.metti(m, { nome: "t2.pdf", byte: 1, modificato: 1 }, C.interpreta(JSON.stringify({ tipo_documento: "estratto_conto", banca: "Banca Prova", ultime_cifre: "123", dal: "2026-04-01", al: "2026-04-05", saldo_iniziale: 2000, saldo_finale: 3424.5, totale_carta: null, data_addebito: null, movimenti: [v("2026-04-02", "2026-03-31", -15.5, "Bar Prova", "Pagamento effettuato con Carta di Debito presso BAR PROVA", "Ristoranti e bar"), v("2026-04-04", "2026-04-04", 1500, "Azienda Prova", "Accredito Stipendio", "Stipendio"), v("2026-04-04", "2026-04-04", -60, "Luce", "Addebito diretto Luce", "Bollette")] })));
  assert.equal(m.mov.filter((x) => x.stima).length, 0); const s = C.stima([m], posta, "2026-04-06");
  assert.deepEqual([s.dal, s.n, m.mov.filter((x) => x.stima).map((x) => x.importo), C.riepilogo(m).manca], ["2026-04-05", 1, [-4000], 0]);
  const luce = m.mov.find((x) => x.nome === "Luce"); assert.deepEqual([luce.cat, luce.chi, C.inTesto(m).includes("categorie_stimate")], ["Casa", "tu", false]);  // la categoria scelta passa al movimento vero
});

test("la categoria scelta per una stima resta, anche dopo la rilettura del file", () => {
  const m = conti(), posta = POSTA("2026-04-06T10:00:00Z"); C.stima([m], posta, "2026-04-06");
  const x = m.mov.find((z) => z.stima && z.importo === -4000); C.impostaCategoria(m, x.id, "Casa", false); const t = C.inTesto(m), z = C.daTesto(t, 2026);
  assert.equal(JSON.parse(t).categorie_stimate[x.id], "Casa"); assert.ok(!t.includes('"id": "stima-')); C.stima([z], posta, "2026-04-06"); assert.deepEqual([z.mov.find((y) => y.id === x.id).cat, z.mov.find((y) => y.id === x.id).chi], ["Casa", "tu"]); assert.equal(C.inTesto(z), t);
});

test("a gennaio l'anno nuovo parte dalla stima di quello prima", () => {
  const m = conti(), posta = C.leggiEmail(JSON.stringify({ tipo: "email-ing", versione: 1, aggiornato: "2027-01-05T10:00:00Z", email: [{ id: "a", data: "2026-12-30T10:00:00Z", testo: "in data 30/12/2026 e' stato accreditato un bonifico di importo 100.00 euro sul tuo Conto Corrente Arancio *123", oggetto: "" }, { id: "b", data: "2027-01-04T10:00:00Z", testo: "in data 04/01/2027 sono stati addebitati 10.00 euro sul tuo Conto Corrente Arancio *123, per il pagamento di una domiciliazione", oggetto: "" }] }));
  assert.deepEqual(C.stima([m], posta, "2027-01-05").servono, [2027]); const v = C.vuoto(2027), s = C.stima([m, v], posta, "2027-01-05");
  assert.deepEqual([s.servono, s.n, C.riepilogo(m).sf, C.riepilogo(v).si, C.riepilogo(v).sf, C.riepilogo(v).al], [[], 2, 260000, 260000, 259000, "2027-01-05"]);
  assert.deepEqual([C.fotografia(m).totale, C.fotografia(v).totale, C.fotografia(m).chiuso], [260000, 259000, false]);
  C.stima([m, v], null, "2027-01-05"); assert.equal(C.inTesto(v).replace(/"creato_il.*|"aggiornato_al.*/g, ""), C.inTesto(C.vuoto(2027)).replace(/"creato_il.*|"aggiornato_al.*/g, ""));  // spegnendola non resta niente
});
