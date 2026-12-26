/* myMoney · le email di avviso di ING, per i movimenti stimati dopo l'ultimo estratto conto.
   Legge da Gmail solo le email di ING (sola lettura: non può inviarle, spostarle o cancellarle) e ne scrive il testo in «email-ing.json»,
   nella cartella dei portafogli su Google Drive. Non usa AI e non manda niente ad altri: gira nel tuo account Google. A capire importi e date ci pensa myMoney (conti.js).

   Come si installa, una volta sola:
   1. apri https://script.google.com → Nuovo progetto, cancella quello che c'è e incolla questo script;
   2. Impostazioni progetto (l'ingranaggio) → spunta «Mostra il file manifest appsscript.json nell'editor», torna nell'editor, apri appsscript.json e sostituisci tutto con drive/mymoney_email_appsscript.json;
   3. salva, scegli la funzione «installa», premi Esegui e dai i permessi.
   Da lì in poi si aggiorna da solo ogni mezz'ora. Per smettere: esegui «disinstalla», oppure cancella il progetto. */
const CARTELLA = '';                                 // vuoto: la cartella dei portafogli, che lo script trova da solo. Altrimenti l'indirizzo o l'id di una cartella di Drive
const FILE = 'email-ing.json';
const MITTENTI = ['info@ing.com', 'info.it@ing.com'];
const GIORNI = 130;                                  // quanto indietro si tengono le email: un estratto trimestrale con un po' di margine
const MINUTI = 30;

function installa() {
  disinstalla();
  ScriptApp.newTrigger('aggiorna').timeBased().everyMinutes(MINUTI).create();
  aggiorna();
}
function disinstalla() {
  ScriptApp.getProjectTriggers().forEach(function (t) { if (t.getHandlerFunction() === 'aggiorna') ScriptApp.deleteTrigger(t); });
}

function aggiorna() {
  const blocco = LockService.getScriptLock();
  if (!blocco.tryLock(1000)) return;  // sta già girando
  try {
    const cartella = cartella_(), file = file_(cartella), prima = leggi_(file), ora = new Date();
    const inizio = new Date(ora.getTime() - GIORNI * 864e5), ultima = prima ? new Date(prima.aggiornato) : null;
    const dal = ultima && ultima > inizio ? new Date(ultima.getTime() - 3 * 864e5) : inizio;  // tre giorni di margine per quelle arrivate in ritardo
    const tenute = (prima ? prima.email : []).filter(function (m) { return new Date(m.data) >= inizio; }), note = {};
    tenute.forEach(function (m) { note[m.id] = true; });
    const nuove = elenco_(dal).filter(function (id) { return !note[id]; }).map(email_).filter(Boolean);
    if (file && !nuove.length && ultima && ora - ultima < 6 * 36e5) return;  // niente di nuovo: il file si riscrive ogni sei ore, per dire che la lettura funziona
    const email = tenute.concat(nuove).sort(function (a, b) { return a.data < b.data ? -1 : a.data > b.data ? 1 : 0; });
    const testo = JSON.stringify({ tipo: 'email-ing', versione: 1, aggiornato: ora.toISOString(), email: email }, null, 1);
    if (file) file.setContent(testo); else cartella.createFile(FILE, testo, 'application/json');
    console.log('Scritte ' + email.length + ' email di ING in «' + FILE + '», cartella «' + cartella.getName() + '». Nuove: ' + nuove.length + '.');
  } finally {
    blocco.releaseLock();
  }
}

/* ---- Drive */
function cartella_() {
  if (CARTELLA) return DriveApp.getFolderById((/[-\w]{20,}/.exec(CARTELLA) || [CARTELLA])[0]);
  // dove il file l'ho già scritto; la prima volta, accanto al portafoglio più recente (per esempio Mario_V3.json)
  return dove_("title = '" + FILE + "'", /./) || dove_("(mimeType = 'application/json' or mimeType = 'text/plain')", /^[A-Za-z0-9]{1,30}_V\d{1,3}\.json$/) || manca_();
}
function dove_(cerca, nome) {  // la cartella del più recente tra i file trovati; null se non ce n'è
  const it = DriveApp.searchFiles(cerca + ' and trashed = false');
  let f = null;
  while (it.hasNext()) { const x = it.next(); if (nome.test(x.getName()) && (!f || x.getLastUpdated() > f.getLastUpdated())) f = x; }
  const su = f && f.getParents();
  return su && su.hasNext() ? su.next() : null;
}
function manca_() {
  throw new Error('Non trovo su Drive nessun portafoglio di myMoney: scrivi in CARTELLA, in cima allo script, l’indirizzo della cartella dei portafogli.');
}
function file_(cartella) {  // Drive ammette più file con lo stesso nome: vale il più recente
  const it = cartella.getFilesByName(FILE);
  let f = null;
  while (it.hasNext()) { const x = it.next(); if (!f || x.getLastUpdated() > f.getLastUpdated()) f = x; }
  return f;
}
function leggi_(file) {
  if (!file) return null;
  try {
    const j = JSON.parse(file.getBlob().getDataAsString('UTF-8'));
    return j && j.tipo === 'email-ing' && Array.isArray(j.email) && !isNaN(new Date(j.aggiornato)) ? j : null;
  } catch (e) { return null; }  // rovinato: si rifà da capo
}

/* ---- Gmail */
function elenco_(dal) {  // gli id delle email di ING da quel giorno
  const ids = [];
  let pagina;
  do {
    const r = Gmail.Users.Messages.list('me', { q: 'from:(' + MITTENTI.join(' OR ') + ') after:' + Math.floor(dal.getTime() / 1000), maxResults: 500, pageToken: pagina });
    (r.messages || []).forEach(function (m) { ids.push(m.id); });
    pagina = r.nextPageToken;
  } while (pagina);
  return ids;
}
function email_(id) {  // → {id, data, da, oggetto, testo}, o null se non è un avviso con un importo
  const m = Gmail.Users.Messages.get('me', id, { format: 'full' }), capo = {};
  ((m.payload && m.payload.headers) || []).forEach(function (h) { capo[h.name.toLowerCase()] = h.value; });
  const da = (/<([^>]+)>/.exec(capo.from || '') || [0, capo.from || ''])[1].trim().toLowerCase();
  if (MITTENTI.indexOf(da) < 0) return null;
  const t = testo_(corpo_(m.payload, 'text/html') || corpo_(m.payload, 'text/plain') || '');
  if (!/\d\s*(euro|eur|€)/i.test(t) || /finalità promozional/i.test(t)) return null;  // pubblicità e promemoria
  return { id: id, data: new Date(Number(m.internalDate)).toISOString(), da: da, oggetto: capo.subject || '', testo: t };
}
function corpo_(p, tipo) {
  if (!p) return '';
  if (p.mimeType === tipo && p.body && p.body.data) {
    const d = p.body.data;
    return Utilities.newBlob(typeof d === 'string' ? Utilities.base64DecodeWebSafe(d) : d).getDataAsString('UTF-8');
  }
  return (p.parts || []).reduce(function (s, x) { return s || corpo_(x, tipo); }, '');
}
function testo_(html) {  // il testo dell'avviso, senza la coda uguale in tutte le email
  const nomi = { nbsp: ' ', amp: '&', lt: '<', gt: '>', quot: '"', apos: "'", euro: '€', agrave: 'à', egrave: 'è', eacute: 'é', igrave: 'ì', ograve: 'ò', ugrave: 'ù', Egrave: 'È', rsquo: '’', lsquo: '‘', laquo: '«', raquo: '»', hellip: '…', ndash: '–', mdash: '—' };
  return html.replace(/<!--[\s\S]*?-->|<(head|style|script|title)\b[\s\S]*?<\/\1>/gi, ' ').replace(/<[^>]+>/g, ' ')
    .replace(/&#x([0-9a-f]+);/gi, function (_, n) { return String.fromCodePoint(parseInt(n, 16)); }).replace(/&#(\d+);/g, function (_, n) { return String.fromCodePoint(Number(n)); })
    .replace(/&(\w+);/g, function (tutto, n) { return n in nomi ? nomi[n] : tutto; })
    .replace(/[\u00ad\u200b-\u200d\u2060\ufeff\u034f]/g, '').replace(/\s+/g, ' ').split('Serve una mano?')[0].trim().slice(0, 1500);
}
