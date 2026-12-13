---
name: design-dashboard-finanziarie
description: Progetta o ristila interfacce web per dashboard finanziarie e portafogli (myMoney): eleganti, minimali, non "da AI", pensate prima per lo smartphone, con CSS e web platform moderni.
---

# Design di dashboard finanziarie (mobile-first)

Lavora come il design lead di uno studio che disegna strumenti per chi gestisce i propri soldi. Il cliente ha già scartato proposte che sembravano template o "fatte dall'AI": vuole un'interfaccia sobria, precisa e riconoscibile, che si legga in un colpo d'occhio sul telefono e regga la densità dei dati sul PC. Ogni scelta di colore, carattere e layout deve venire dal mondo della finanza personale (estratti conto, listini, fogli di calcolo ben fatti, strumenti da trader) e non dalle abitudini di una landing page.

Questa skill unisce due idee: una **direzione di design deliberata** (piano, revisione contro i cliché, costruzione, autocritica) e un **tema** (palette e caratteri definiti una volta e applicati con coerenza ovunque), specializzate per numeri, grafici e uso col pollice.

## 1. Prima di disegnare: leggi cosa c'è

Nel repo myMoney lo stack è volutamente semplice e va rispettato:

- **Una sola pagina** `portafoglio.html` con CSS e JS inline, **niente framework né build**: niente React, Tailwind, librerie di componenti o di grafici. Scrivi CSS e JS "vanilla" nello stesso file.
- **Grafici in SVG inline** generati da JS (con zoom a rotellina e pizzico già presenti). Non introdurre Chart.js, D3 o simili.
- Gira in tre posti: browser del PC (server Python su 127.0.0.1), **app Android Capacitor** (WebView Chromium aggiornata, schema https, sfondo nativo `#0D1219`) e stampa in PDF (`@media print`). Il viewport dell'app ha `viewport-fit=cover`.
- **Testi in italiano**, numeri in formato italiano (`1.234,56 €`), tono semplice e diretto.
- Il tema attuale è scuro (variabili `--bg --surface --raised --line --fg --muted --accent --good --bad --warn --c1…--c8`, caratteri Inter + Space Grotesk). Riusa queste variabili; se cambi il tema, cambia i valori, non i nomi.
- Non toccare codice non richiesto: se il compito è ristilare una sezione, non riscrivere la logica.

Prima di proporre qualcosa, apri il CSS esistente e le funzioni di formattazione (`nf`, `eur`, `pct`, `sgn`, `sgnE`), così il nuovo si innesta nel vecchio.

## 2. Il tema: un sistema di token, applicato ovunque

Un tema è un insieme chiuso di token. Definiscilo una volta in `:root`, poi usa solo i token: nessun colore o carattere scritto a mano nei componenti.

Token obbligatori per una dashboard finanziaria:

| Token | Ruolo |
|---|---|
| `--bg`, `--surface`, `--raised` | tre livelli di superficie, distinti per luminosità (non per ombre) |
| `--line` | bordi e divisori, contrasto basso (circa 1,3:1 sulla superficie) |
| `--fg`, `--muted` | testo principale (≥ 7:1) e secondario (≥ 4,5:1) |
| `--accent` | un solo colore d'azione: pulsanti principali, focus, selezione |
| `--gain`, `--loss` | guadagno e perdita (alias di `--good`, `--bad` nel repo) |
| `--warn` | avvisi, dati vecchi o mancanti |
| `--c1…--c8` | serie dei grafici, mai usati per significati di guadagno/perdita |
| `--display`, `--text` | al massimo due famiglie, con cifre tabellari |

Scrivi i colori in **OKLCH**: la luminosità (L) è percettiva, quindi guadagno e perdita possono avere la stessa L e pesare uguale, e le varianti si ricavano con `oklch(from var(--accent) calc(l - .08) c h)` o `color-mix(in oklch, var(--accent) 16%, transparent)` invece di inventare esadecimali.

### Temi pronti

Mostra all'utente i temi (una riga di descrizione ciascuno), chiedi quale applicare e aspetta la scelta, a meno che il compito sia solo modificare l'interfaccia esistente: in quel caso resta su **Notturno**. Tutti i contrasti qui sotto sono già verificati (testo ≥ 4,5:1 su ogni superficie).

**Notturno** (il tema attuale di myMoney): blu ardesia profondo, calmo, da lettura serale.
```css
--bg: oklch(18% .016 257); --surface: oklch(22% .022 257); --raised: oklch(25.4% .028 258); --line: oklch(31.3% .033 256);
--fg: oklch(94.4% .013 256); --muted: oklch(68.6% .034 260); --accent: oklch(74.4% .135 253);
--gain: oklch(72.1% .151 155); --loss: oklch(67.3% .179 24); --warn: oklch(76.5% .138 80);
--display: "Space Grotesk", "Inter", system-ui, sans-serif; --text: "Inter", system-ui, sans-serif;
```

**Pietra**: chiaro, grigio freddo di carta da banca (non crema), inchiostro blu. Per l'uso di giorno e per i PDF.
```css
--bg: oklch(97.2% .004 250); --surface: oklch(100% 0 0); --raised: oklch(95.5% .006 250); --line: oklch(89.5% .008 250);
--fg: oklch(22% .02 260); --muted: oklch(50% .02 260); --accent: oklch(47% .14 262);
--gain: oklch(52% .13 152); --loss: oklch(53% .19 27); --warn: oklch(55% .12 70);
--display: "Public Sans", system-ui, sans-serif; --text: "Public Sans", system-ui, sans-serif;
```

**Laguna**: scuro verde petrolio, accento acqua; buono su OLED senza essere nero.
```css
--bg: oklch(20% .025 215); --surface: oklch(23.5% .028 212); --raised: oklch(27% .03 210); --line: oklch(34% .03 210);
--fg: oklch(95% .012 200); --muted: oklch(72% .03 205); --accent: oklch(80% .11 190);
--gain: oklch(79% .15 160); --loss: oklch(74% .15 35); --warn: oklch(83% .13 90);
--display: "IBM Plex Sans", system-ui, sans-serif; --text: "IBM Plex Sans", system-ui, sans-serif;
```

**Grafite**: monocromo puro; il colore compare solo nei dati (guadagni, perdite, serie). Il più minimale.
```css
--bg: oklch(98.5% 0 0); --surface: oklch(100% 0 0); --raised: oklch(96% 0 0); --line: oklch(90% 0 0);
--fg: oklch(18% 0 0); --muted: oklch(48% 0 0); --accent: oklch(18% 0 0);
--gain: oklch(50% .12 150); --loss: oklch(52% .18 25); --warn: oklch(54% .11 65);
--display: "Manrope", system-ui, sans-serif; --text: "Manrope", system-ui, sans-serif;
```

**Tema nuovo**: se nessuno va bene, creane uno con lo stesso formato, un nome italiano che ne descriva il carattere, e verifica i contrasti (script in fondo). Mostralo prima di applicarlo.

**Chiaro e scuro insieme**: un tema scuro e uno chiaro possono convivere con `color-scheme: light dark` e `light-dark(chiaro, scuro)` nei token, più un selettore manuale (`:root[data-tema="pietra"]`) che vince sulla preferenza del sistema. Ricorda di aggiornare anche `theme-color` e lo sfondo nativo dell'app Android.

## 3. Numeri: la parte più importante

Una dashboard finanziaria è fatta di numeri. Trattali come tipografia di prima classe.

- **Cifre tabellari sempre** dove i numeri si confrontano (tabelle, KPI, assi, liste): `font-variant-numeric: tabular-nums;`. Scegli solo caratteri che hanno `tnum` (Inter, Public Sans, IBM Plex, Manrope, Space Grotesk sì).
- **Allineamento a destra** delle colonne numeriche, stesso numero di decimali nella stessa colonna, intestazione allineata come i valori.
- **Formato italiano** con `Intl.NumberFormat("it-IT", …)`. Attenzione: in italiano le cifre da 4 non hanno il punto (1234); usa `useGrouping: "always"` per avere `1.234`. Crea i formatter una volta e riusali.
  ```js
  const fEur = new Intl.NumberFormat("it-IT", { style: "currency", currency: "EUR", useGrouping: "always", maximumFractionDigits: 0 });
  const fVar = new Intl.NumberFormat("it-IT", { style: "percent", signDisplay: "exceptZero", minimumFractionDigits: 1, maximumFractionDigits: 1 });
  const meno = (s) => s.replace("-", "−"); // vero segno meno, largo come il più
  ```
- **Il segno porta il significato, il colore lo rinforza**: una variazione è sempre `+2,4%` o `−1,8%`, con il colore `--gain`/`--loss` e, dove serve, una freccia o un triangolo (▲ ▼). Mai solo rosso/verde: l'8% degli uomini non li distingue. Offri un'opzione daltonici (`[data-cvd]`) che passa a blu/arancio: `--gain: oklch(70% .13 250); --loss: oklch(72% .16 55);`.
- **Zero e assenza**: lo zero è neutro (colore `--fg`, nessun segno); un dato mancante è `n.d.` in `--muted`, mai `0` o `NaN`.
- **Precisione onesta**: non mostrare più decimali di quanti il dato ne meriti. Valori in euro interi nel riepilogo, centesimi solo dove contano (prezzi, operazioni); percentuali a 1 decimale; numeri grandi abbreviati solo dove manca spazio (`1,2 mln €`) con il valore pieno in `title` o nel dettaglio.
- **Gerarchia dei numeri**: il valore del portafoglio è l'unico numero grande. Gli altri KPI sono un gradino sotto, uguali tra loro. La valuta e il simbolo % si possono rimpicciolire o schiarire (`<span class="u">€</span>`) per far leggere prima la cifra.
- **Date** in formato italiano breve (`13 dic 2026`, `dic 26` sugli assi) con `Intl.DateTimeFormat("it-IT")`; l'ora dell'ultimo aggiornamento sempre visibile vicino ai prezzi.
- **Input di importi**: `inputmode="decimal"`, accetta sia la virgola sia il punto, mostra il valore formattato quando il campo perde il focus.

## 4. Grafici

- Scegli la forma dalla domanda: andamento nel tempo → linea o area leggera; composizione → barre orizzontali ordinate (meglio della ciambella oltre 5 voci); confronto rischio/rendimento → dispersione; contributo al risultato → barre divergenti dallo zero.
- **SVG inline** con `viewBox` e `preserveAspectRatio`, tratti con `vector-effect: non-scaling-stroke`, colori dai token (`stroke="var(--c1)"`), così il tema e la modalità chiara/scura valgono anche nei grafici.
- Poco inchiostro: griglia orizzontale tenue in `--line`, niente bordi di riquadro, etichette degli assi in `--muted` con cifre tabellari, la serie principale più spessa delle altre. Etichetta direttamente le linee alla fine invece della legenda quando le serie sono poche.
- La linea dello zero o del capitale investito è un riferimento: tratteggiata e discreta.
- **Interazione al tocco**: un dito che scorre mostra un mirino con data e valore in un'etichetta che non finisce sotto il dito (sopra il punto); pizzico per lo zoom e doppio tocco per tornare a tutto il periodo, come già fa myMoney. Usa i Pointer Events e `touch-action: pan-y` sul grafico, così lo scorrimento verticale della pagina resta libero.
- Selettore di periodo (1M 3M 6M 1A 3A 5A YTD Tutto) come controllo segmentato con `aria-pressed`, grande almeno 44px in altezza sul telefono.
- Accessibilità: `role="img"` e `aria-label` con la sintesi ("Valore da 10.000 € a 12.340 €, +23,4% in 3 anni"); le serie si distinguono anche per tratteggio o spessore, non solo per colore.
- Per i colori delle serie, se è disponibile la skill `dataviz`, seguila per le regole di palette e marcatori.

## 5. Smartphone prima di tutto

Disegna per uno schermo di 360–430px tenuto con una mano, poi allarga.

- **Zona del pollice**: le azioni frequenti (cambio portafoglio, periodo, aggiorna, nuova operazione) in basso o a portata; quelle rare o distruttive (elimina, cartella) dentro un menu. Su telefono valuta una barra di navigazione in basso o un pulsante d'azione fisso, con `padding-bottom: max(12px, env(safe-area-inset-bottom))`.
- **Bersagli di tocco** di almeno 44×44px (48 è meglio su Android), anche se l'elemento visibile è più piccolo: allarga l'area con padding o con un `::after` assoluto. Almeno 8px tra due bersagli.
- **Aree sicure**: `env(safe-area-inset-*)` su intestazioni e barre fisse (notch, barra dei gesti). Altezze a schermo intero con `100dvh`/`100svh`, mai `100vh`.
- **Hover solo dove esiste**: effetti al passaggio dentro `@media (hover: hover) and (pointer: fine)`; sul telefono lo stato attivo (`:active`) dà il riscontro.
- **Tabelle dense sul telefono**: prima scelta, la tabella resta tabella con la prima colonna `position: sticky` e scorrimento orizzontale con un'ombra che indica che c'è altro (scroll-driven animation, vedi sotto). Seconda scelta, sotto una certa larghezza del contenitore ogni riga diventa una riga a due livelli (nome e valore sopra, dettagli piccoli sotto), con le container query.
- **Su PC tutto lo spazio**: dal tablet in su il layout occupa l'intera larghezza della finestra, senza un `max-width` stretto centrato né bande vuote ai lati (margini interni `clamp(16px, 3vw, 48px)`). Si limita la lunghezza delle righe di testo, non la larghezza del layout. Sopra ~1100px usa una griglia a più colonne (es. valore e grafico a sinistra, KPI e composizione a destra, tabella dei titoli e ultime operazioni sotto) e riempi lo spazio con contenuti utili, non stirando i componenti; il grafico si ridisegna sulla larghezza reale della sua colonna. Il telefono resta ottimizzato com'è: è il PC che si espande, non il telefono che si stringe.
- **Ogni pagina sta in uno schermo**: nessuno scorrimento verticale né orizzontale della pagina, su telefono, tablet e PC. Usa `height: 100dvh` e griglie con righe flessibili (`minmax(0, 1fr)`); il grafico prende lo spazio che resta; le tabelle mostrano le righe che ci stanno, con un link «Vedi tutti (N)» al posto di allungare la pagina. Sul telefono la pagina lunga diventa viste separate (barra in basso o controllo segmentato), ciascuna alta uno schermo. Verifica con Playwright che `scrollHeight <= innerHeight` e `scrollWidth <= innerWidth`.
- **Rendimenti in primo piano**: accanto al valore del portafoglio (unico numero grande) mostra tre rendimenti di pari peso, ciascuno con la tendenza (▲▼ e variazione sul mese prima, più una piccola sparkline: è l'unico posto dove le sparkline sono ammesse): rendimento sull'investito (complessivo), rendita strategia, rendimento annuo.
- **Composizione a schede**: il riquadro Composizione è un carosello con una scheda per ogni ripartizione che myMoney calcola (tipo di investimento, area geografica, paesi principali, settori, valute, primi titoli azionari, obbligazioni per paese dell'emittente, per titolo). Carosello nativo con `scroll-snap-type: x mandatory`, swipe al tocco, puntini di scorrimento cliccabili con `aria-current`, frecce e tasti ←/→ su PC; nome della ripartizione corrente visibile nell'intestazione. Lo scorrimento orizzontale è solo interno al carosello, mai della pagina.
- **Frontiera efficiente nella panoramica**: sul PC il riquadro in basso a destra è la frontiera (rischio/rendimento atteso, il tuo portafoglio, rischio minimo, massimo Sharpe, stesso rischio più rendimento, distanza dalla frontiera, periodo 1/3/5 anni); sul telefono è una vista a sé.
- **KPI**: 2 colonne sul telefono, 4 sul tablet, tutte in una riga sul PC; il valore principale da solo sulla prima riga se serve.
- Corpo del testo ≥ 15px sul telefono, ≥ 12px per le note più piccole; righe di testo ≤ 75 caratteri.
- **Prestazioni** (WebView di telefoni medi): `content-visibility: auto` con `contain-intrinsic-size` sulle sezioni sotto la piega; anima solo `transform` e `opacity`; ridisegna i grafici con `requestAnimationFrame` durante il trascinamento; pochi nodi SVG (semplifica le serie lunghe al numero di pixel disponibili).
- **Caratteri**: Google Fonts non è raggiungibile se l'app è offline; tieni sempre un fallback di sistema con metriche simili (`size-adjust` in un `@font-face` locale) o includi i caratteri nell'app. `font-display: swap`.
- Rispetta `overscroll-behavior: contain` nei pannelli che scorrono dentro la pagina, per non trascinare la pagina dietro.

## 6. CSS e piattaforma web moderni

Usa queste tecniche dove servono davvero, non per mostrarle. Il riferimento è la WebView Chromium dell'app e i browser aggiornati del PC; dove una funzione è recente proteggila con `@supports` e fai in modo che senza di essa la pagina funzioni lo stesso.

- **`@layer`** per ordinare il CSS senza guerre di specificità: `@layer reset, token, base, componenti, utilita;`. Le utilità vincono sempre sui componenti senza `!important`.
- **Nesting nativo** per tenere vicine le regole di un componente (`.kpi { & .v { … } }`), con al massimo due livelli.
- **Container query** per componenti che si adattano allo spazio che hanno, non allo schermo: `.panel { container-type: inline-size; } @container (width < 420px) { … }`. Unità `cqi` per dimensionare il numero grande del KPI dentro la sua cella.
- **`:has()`** per stati senza JS: evidenziare la riga con la casella spuntata (`tr:has(input:checked)`), mostrare un avviso quando un form ha campi non validi (`form:has(:user-invalid)`), cambiare layout se un pannello contiene un grafico.
- **`<dialog>` e `popover`** per finestre e menu: `dialog.showModal()` per le finestre (Modifica, Ribilanciamento), `popover` per i menu e le info (ⓘ), così focus, `Esc`, sfondo (`::backdrop`) e livelli sono gestiti dal browser. Sul telefono le finestre diventano fogli dal basso (`dialog { margin-block-end: 0; inline-size: 100%; border-radius: 16px 16px 0 0; }`). Dove supportato, `@starting-style` e `transition-behavior: allow-discrete` per farle comparire con una transizione.
- **Anchor positioning** per posare un popover o l'etichetta del mirino vicino al suo elemento (`position-anchor`, `position-area`, `position-try-fallbacks: flip-block`), con `@supports (anchor-name: --a)` e il posizionamento JS attuale come ripiego.
- **View Transitions** per cambiare portafoglio o periodo senza salti: `document.startViewTransition(() => disegna())` e `view-transition-name` sul numero principale e sul grafico, così il valore si trasforma invece di lampeggiare. Una transizione breve (200–250ms).
- **Scroll-driven animations** per indizi di scorrimento, non per decorare: ombre ai bordi di una tabella che scorre (`animation-timeline: scroll(inline)`), intestazione che si compatta dopo il primo scorrimento. Dentro `@supports (animation-timeline: scroll())`.
- **`text-wrap: balance`** sui titoli, `text-wrap: pretty` sui paragrafi; `field-sizing: content` per i campi di testo che crescono.
- **`color-mix()` e colori relativi** per stati (hover, selezione, sfondi tenui di guadagno/perdita) derivati dai token.
- **Accessibilità e preferenze**: `prefers-reduced-motion: reduce` spegne View Transitions e animazioni (lascia solo cambi istantanei); `prefers-contrast: more` alza `--line` e `--muted`; `forced-colors: active` non deve far sparire grafici e stati (usa `CanvasText`, bordi veri). Focus visibile con `:focus-visible` e `outline` in `--fg` o `--accent`.

## 7. Cosa rende un'interfaccia "da AI" (da evitare)

Queste scelte compaiono ovunque a prescindere dal soggetto e rivelano un'interfaccia generata. Se il brief non le chiede, non usarle.

- Riquadri tutti uguali con lo stesso raggio, la stessa ombra grigia morbida e un gradiente decorativo; vetro smerigliato (glassmorphism) e bagliori neon.
- Il "numero gigante con sfumatura" in ogni card, una sparkline in ogni KPI anche quando non dice niente, ciambelle per qualsiasi composizione.
- Nero quasi puro con un solo accento verde acido; viola/indaco "da startup"; crema caldo con accento terracotta.
- Etichette in MAIUSCOLO spaziato sopra ogni titolo, metadati separati da puntini (A · B · C), frecce "→" in fondo a ogni pulsante, emoji come icone, caratteri monospazio per le piccole etichette dei dati.
- Numerazioni 01 / 02 / 03 su contenuti che non sono una sequenza.
- Ingressi "dissolvenza e scivolamento" su ogni sezione, hover animato su ogni card.
- Testi da marketing ("Sblocca il potere dei tuoi investimenti") al posto di etichette chiare.

Nota sul repo: myMoney oggi usa etichette maiuscole piccole nei KPI e nelle intestazioni di tabella. Quando ristili, proponi il maiuscoletto di frase in `--muted` al loro posto; quando aggiungi solo un pezzo, resta coerente con l'esistente.

Al loro posto, cerca l'identità nel soggetto: la struttura di un buon estratto conto, l'ordine di un foglio di calcolo curato, la calma di un listino. Spendi l'audacia in **un solo punto** (per esempio il modo in cui il grafico principale accoglie il valore del portafoglio, o una tipografia dei numeri molto curata) e lascia tutto il resto quieto. Prima di consegnare, togli un ornamento.

## 8. Testi nell'interfaccia

- Nomi presi dall'esperienza dell'utente, non dal codice: "Cartella dei portafogli", non "path config".
- Pulsanti con verbi che dicono cosa succede ("Salva come nuova versione", "Aggiorna i prezzi"), e lo stesso verbo nel messaggio di conferma ("Prezzi aggiornati alle 12:13").
- Errori che dicono cosa è successo e cosa fare ("justETF non risponde: i prezzi sono di ieri alle 17:30. Riprova più tardi."), senza scuse e senza vaghezza.
- Stati vuoti come invito ad agire ("Nessun portafoglio. Crea il primo o carica un file JSON.").
- Frase normale con l'iniziale maiuscola, niente punti esclamativi, niente consigli d'investimento non richiesti.

## 9. Come lavorare: piano, revisione, costruzione, verifica

1. **Piano breve** (nel messaggio, prima del codice): tema scelto o proposto con i token; ruoli dei caratteri; un'idea di layout per telefono e per PC con due wireframe ASCII; i 2–3 principi che rendono questa schermata specifica; il punto in cui spendi l'audacia.
2. **Revisione contro i cliché**: rileggi il piano contro la sezione 7. Se una parte è quella che faresti per qualunque dashboard, cambiala e di' cosa hai cambiato e perché.
3. **Costruzione** con i token e i livelli `@layer`; specificità basse; niente valori magici ripetuti.
4. **Verifica visiva** con Playwright (già installato) prima di consegnare:
   - telefono 390×844 e 360×780, tablet 820×1180, PC 1280×800;
   - tema chiaro e scuro, `reducedMotion: "reduce"`, un portafoglio con numeri grandi e negativi e uno vuoto;
   - controlla: nessuno scorrimento orizzontale della pagina, bersagli ≥ 44px, colonne allineate, numeri che non vanno a capo, focus visibile da tastiera.
5. **Autocritica**: guarda gli screenshot come farebbe un cliente esigente, correggi, e annota in una riga cosa hai provato, così la volta dopo si parte da lì.

### Verifica dei contrasti (OKLCH → contrasto WCAG)

```js
// node: verifica che testo e dati sui tre livelli di superficie superino 4,5:1
const toLin = (L, C, H) => { const a = C * Math.cos(H * Math.PI / 180), b = C * Math.sin(H * Math.PI / 180);
  const l = (L + .3963377774 * a + .2158037573 * b) ** 3, m = (L - .1055613458 * a - .0638541728 * b) ** 3, s = (L - .0894841775 * a - 1.291485548 * b) ** 3;
  return [4.0767416621 * l - 3.3077115913 * m + .2309699292 * s, -1.2684380046 * l + 2.6097574011 * m - .3413193965 * s, -.0041960863 * l - .7034186147 * m + 1.707614701 * s].map(v => Math.min(Math.max(v, 0), 1)); };
const Y = (c) => { const [r, g, b] = toLin(...c); return .2126 * r + .7152 * g + .0722 * b; };
const ratio = (x, y) => { const [a, b] = [Y(x), Y(y)].sort((p, q) => p - q); return (b + .05) / (a + .05); };
// esempio: ratio([.673, .179, 24], [.254, .028, 258]) → 4,92 (perdita su --raised, tema Notturno)
```

## Lista di controllo finale

- [ ] Solo token del tema, nessun colore o carattere sparso; chiaro e scuro coerenti, grafici compresi.
- [ ] Numeri tabellari, allineati a destra, formato italiano con `useGrouping: "always"`, vero segno meno, decimali coerenti.
- [ ] Guadagni e perdite riconoscibili anche senza colore (segno, freccia); opzione daltonici.
- [ ] Nessuno scorrimento di pagina in nessun viewport; tre rendimenti con tendenza in primo piano; frontiera in basso a destra sul PC.
- [ ] PC: layout a tutta larghezza, nessuna banda vuota ai lati, griglia a più colonne sopra ~1100px.
- [ ] Telefono: bersagli ≥ 44px, aree sicure, azioni frequenti a portata di pollice, nessuno scorrimento orizzontale della pagina.
- [ ] Finestre e menu con `<dialog>`/`popover`; focus visibile; `prefers-reduced-motion` rispettato.
- [ ] Funzioni recenti protette da `@supports`, la pagina funziona anche senza.
- [ ] Nessun tratto della sezione 7, salvo richiesta esplicita.
- [ ] Stack del repo rispettato: un file, vanilla, SVG, testi in italiano.
