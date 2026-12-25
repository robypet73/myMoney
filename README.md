# myMoney

Una sola pagina, **`portafoglio.html`**, da cui si fa tutto. Ogni portafoglio è un file **JSON** nella cartella **`portafogli/`**. Un piccolo programma Python apre la pagina con l'ultimo portafoglio caricato e scarica da **justETF** i dati dei titoli e i prezzi aggiornati.

| File / cartella | A cosa serve |
|---|---|
| `avvia_myMoney.py` | il programma: server locale (solo su 127.0.0.1), scarico da justETF, lettura e salvataggio dei portafogli |
| `fonti.py` | scarica da justETF i dati di un titolo (scheda del fondo e storico dei prezzi in euro) |
| `widget.py` | **widget per il desktop** (Windows, anche macOS/Linux) |
| `conti.html`, `conti.js` | **la prima pagina** (Panoramica) e i conti personali; tutti i calcoli e il formato di `2026.json` stanno in `conti.js` |
| `conti_pc.py` | i conti sul PC: lettura e scrittura di `2026.json`, elenco dei PDF, chiave e chiamata di Gemini (su Android lo fa `MyMoneyContiPlugin.java`) |
| `portafoglio.html` | **la pagina**: il codice di tutto; i dati del portafoglio scelto vengono inseriti dal programma |
| `portafogli/` | i portafogli: `nome_V1.json`, `nome_V2.json`… e lo schema |
| `portafogli/schema.json` | lo **schema JSON** (JSON Schema) del formato di un portafoglio |
| `portafogli/titoli/` | (facoltativa) schede già complete dei titoli noti; se manca si scaricano da justETF |
| `icons/` | l'icona dell'app: `myMoney.ico` e `myMoney-256.png` (Windows), `icon-192.png` e `icon-maskable-512.png` (app Android), `icon.svg` (il disegno originale) |
| `installer/` | **installer per Windows** (programma + widget, senza Python): PyInstaller (`myMoney.spec`) + Inno Setup (`myMoney.iss`) |
| `app-android/` | **app Android** (Capacitor): vedi `app-android/README.md` |
| `costruisci.cmd`, `costruisci.py` | **un solo comando** che crea installer e APK in `dist\v<versione>\` |
| `VERSIONE` | la versione del programma (`X.Y.Z`): `costruisci.py` la incrementa a ogni costruzione e la usa per installer, APK e nome della cartella |

Per usarlo vedi «Installazione» qui sotto (installer per Windows, oppure Python 3.9+ e nient'altro).

## Installazione

### Windows: con l'installer (consigliato, non serve Python)
1. Costruisci l'installer (vedi sotto) e fai doppio clic su **`dist\v<versione>\myMoney-Setup-<versione>.exe`**. Se myMoney o il widget sono aperti, l'installer li chiude prima di aggiornarli.
2. Windows SmartScreen può avvisare perché l'installer non è firmato: «Ulteriori informazioni» → «Esegui comunque».
3. Scegli se creare l'icona sul Desktop e se avviare il widget con Windows. Non serve l'amministratore: si installa per il tuo utente (`%LOCALAPPDATA%\Programs\myMoney`).
4. In Start trovi **myMoney** (la pagina nel browser), **myMoney widget** e la scorciatoia alla cartella dei portafogli.

Come funziona dopo l'installazione:
- **Nessuna finestra nera**: myMoney lavora in secondo piano e sta nell'area di notifica (accanto all'orologio; se non si vede è sotto la freccia «^»). Doppio clic o clic destro → «Apri myMoney»; «Esci» ferma il programma e lo scarico dei prezzi. Riaprirlo mentre è già attivo riapre solo la pagina (se quello attivo è di un'altra versione, per esempio rimasto da prima di un aggiornamento, non viene riusato: parte quello nuovo). Messaggi ed errori sono in `%LOCALAPPDATA%\myMoney\myMoney.log`.
- I **portafogli** (i JSON) stanno in `Documenti\myMoney\portafogli`: restano anche se disinstalli o aggiorni. I prezzi scaricati stanno in `%LOCALAPPDATA%\myMoney`.
- **Aggiornare**: lancia il nuovo `myMoney-Setup-<versione>.exe` (sovrascrive il programma, non tocca i portafogli).
- **Disinstallare**: Impostazioni → App → myMoney (toglie anche l'avvio automatico del widget).

### Costruire installer e APK (un solo comando)
Doppio clic su **`costruisci.cmd`** (oppure `python costruisci.py`). Compila tutto e mette il risultato in **`dist\v<versione>\`**, con una nuova versione:

| File | Cosa serve per costruirlo |
|---|---|
| `myMoney-Setup-<versione>.exe` (installer Windows) | **solo su Windows**. Python 3.9+ ([python.org](https://www.python.org/downloads/), spunta «Add python.exe to PATH»). PyInstaller e le librerie si installano da soli; [Inno Setup 6](https://jrsoftware.org/isdl.php), se manca, si installa da solo. Prima di creare l'installer si controlla che la pagina impacchettata sia identica a `portafoglio.html` e che il programma parta e risponda con la versione giusta. |
| `myMoney-<versione>.apk` (app Android) | [Android Studio](https://developer.android.com/studio) (dà l'Android SDK). L'app usa **Capacitor 9** (Gradle 9.8, Android Gradle Plugin 9.4, Android 17 / API 37). Serve un **JDK da 21 a 27**: si usa quello di `JAVA_HOME` (per esempio JDK 25) o di `MYMONEY_JDK`, altrimenti il più recente installato; se non c'è ne scarica uno portatile (Eclipse Temurin 25) in `build\jdk`. Serve anche **Node.js 24+**: lo cerca ovunque (PATH, Program Files, nvm, fnm, Scoop, `NODE_HOME`) e, se manca o è vecchio, ne scarica da nodejs.org una copia portatile in `build\node`. Lo script trova da solo l'SDK e ne accetta le licenze. La prima compilazione scarica Gradle e le librerie: alcuni minuti. |
| `costruisci.log` | tutto quello che è successo: se qualcosa non va, la risposta è qui |

- **Versione**: senza opzioni sale la patch (`1.0.4` → `1.0.5`); `costruisci.cmd --minor` → `1.1.0`, `costruisci.cmd --major` → `2.0.0`. La nuova versione si scrive nel file `VERSIONE` (poi fai commit); se la costruzione non riesce `VERSIONE` torna com'era e al tentativo successivo si riusa lo stesso numero. Il `versionCode` dell'APK viene dalla versione (`1.2.3` → `1002003`), quindi cresce sempre.
- **Uno solo dei due**: `costruisci.cmd windows` oppure `costruisci.cmd android`.
- Lo script avvisa se su GitHub ci sono modifiche che nella tua copia mancano (`git pull`): l'installer impacchetta i file della tua cartella.
- I file di lavoro vanno in `build\` e `app-android\android\`: si possono cancellare quando vuoi.

**Firma dell'APK**: senza indicazioni si usa la chiave di debug del computer; per installare sopra un APK firmato con un'altra chiave va prima disinstallata l'app. Per una chiave fissa: `costruisci.cmd android --keystore percorso\mymoney.keystore` (oppure la variabile `MYMONEY_KEYSTORE`; password predefinita `android`, alias `androiddebugkey`). 

### Windows, macOS, Linux: con Python (senza installer)
Serve Python 3.9 o più recente, nient'altro: `python avvia_myMoney.py`; il widget con `python widget.py` (su Windows `pyw widget.py` per non avere la finestra nera). Qui il terminale resta aperto finché il programma gira.

### Android
Copia sul telefono `dist\v<versione>\myMoney-<versione>.apk` (costruito con `costruisci.cmd`) e installalo (consenti l'installazione da questa fonte). Se Android rifiuta l'aggiornamento, disinstalla la versione precedente.

## Uso

1. Apri myMoney (oppure `python avvia_myMoney.py`). Si apre la **Panoramica** dei conti: da «Investimenti» si entra in `portafoglio.html` con **l'ultimo portafoglio caricato** (`--file nome_V1.json` per forzarne uno). Dal menu «Portafoglio» in alto si passa a qualsiasi altro JSON della cartella.
2. **All'apertura parte da solo il download** dei prezzi da justETF (lo stato compare sotto i pulsanti). Alla prima apertura di un portafoglio, o in un giorno nuovo, il programma scarica anche scheda e storico dei suoi titoli: una finestra mostra l'avanzamento, poi la pagina si apre.
3. **Aggiorna i valori**: rifà lo scarico dei prezzi quando vuoi (finestra con l'avanzamento).
4. **Carica portafoglio (JSON)**: scegli un file nel formato qui sotto. Il programma lo salva in `portafogli/` (nome e versione esistenti non si sovrascrivono: cambia la versione), scarica i dati dei titoli e apre il portafoglio.
5. **Quante quote comprare…** (in Composizione, finché non hai acquisti tuoi): scrivi il totale da investire e per ogni titolo vedi, in base al peso e al prezzo di oggi, quante quote intere comprare e quanto spendi; il resto non investito è indicato. «Usa come miei acquisti» li registra come tuoi acquisti.
6. **Salva**: dalla schermata «Modifica portafoglio…» («Salva…») o dalla frontiera efficiente («Salva come nuovo portafoglio…») si scrive un nuovo `nome_Vn.json` in `portafogli/`, con nome (solo lettere e cifre), versione (1, 2, 3…) e descrizione.
7. **Modifica**: cambia nome, versione o descrizione del portafoglio aperto. Se nome e versione restano uguali si riscrive lo stesso file, altrimenti il file viene rinominato (gli acquisti inseriti nel browser lo seguono). Funziona sul PC e nell'app.
7b. **Crea portafoglio** (pulsante verde in alto, anche nella schermata vuota): apre una finestra dove scrivi il **nome**, la **versione** (1 di default), una **descrizione** facoltativa e inserisci solo gli **ISIN** dei titoli (pesi uguali come segnaposto). Quote, prezzi e valore dell'investimento si inseriscono dopo in «Modifica portafoglio». Scrivendo un ISIN compare subito se è nella **lista Fineco gratuiti** (✓/✗) e il pulsante **«Lista Fineco gratuiti…»** apre l'elenco ricercabile; la spunta «Solo ETF a zero commissioni su Fineco» rifiuta gli altri. **«Salva e apri»** scarica i dati, scrive il JSON nella cartella dei portafogli e apre il portafoglio.
8. **Modifica portafoglio…** (in Composizione, sopra la tabella; la sezione col valore dell'investimento non c'è più): togli titoli o aggiungine scrivendo l'ISIN; un titolo nuovo entra all'1% (o col peso che scrivi) e gli altri si riducono in proporzione; se ne togli uno, gli altri crescono in proporzione; i pesi si possono cambiare a mano e vengono sempre riportati a 100. Per ogni titolo puoi inserire **gli acquisti e le vendite** (data, tipo, quote, prezzo; anche più di una operazione): senza prezzo si usa la chiusura del giorno, per un titolo nuovo il prezzo va scritto; non si può vendere più di quanto si ha. Le operazioni inserite sostituiscono quelle del portafoglio e finiscono nel campo `transazioni` del nuovo file. Nella stessa schermata **«Salva…»** scrive il risultato come nuova versione di questo portafoglio o come nuovo portafoglio (menu «Nuova versione di…» o nome nuovo; i dati dei titoli nuovi vengono scaricati da justETF), **«Annulla»** scarta tutto, **«Ribilancia…»** apre una **bozza non salvata** (il file originale non cambia): ribilanci i pesi con la **frontiera efficiente** (un titolo nuovo può entrare fino al 30%, i limiti si cambiano) e, quando il portafoglio è buono, **Salva…** lo scrive come nuovo portafoglio oppure come nuova versione di uno esistente (scelta nel menu della finestra). Funziona sul PC e nell'app. Gli acquisti e le vendite dei titoli tolti non passano nella bozza. **I pesi non si scrivono mai**: si calcolano da soli dalle quote (eseguite e pianificate) × prezzo medio d'acquisto (il prezzo scaricato se non lo cambi); un titolo senza quote resta all'1%, senza nessuna quota i pesi sono uguali. Nella finestra sono modificabili anche **nome**, **versione** (proposta: la successiva) e **descrizione**; «Salva» crea il nuovo file con quei dati e lo apre. Senza acquisti tuoi, salvare dal piano della frontiera trasforma i pesi scelti in acquisti pianificati.
   - **ETF a zero commissioni su Fineco**: in «Modifica portafoglio», sotto «Aggiungi un titolo», il pulsante **«Lista Fineco gratuiti…»** apre un elenco ricercabile (per nome o ISIN, tipo ed emittente) degli ETF Fineco AM, Xtrackers, iShares e Amundi senza commissioni di acquisto; «Aggiungi» li inserisce col peso indicato. La spunta **«Solo ETF a zero commissioni su Fineco»** (attiva di default) rifiuta gli ISIN che non sono nella lista; ogni titolo del portafoglio mostra «Fineco 0 €» oppure «non nella lista». La lista è in `fineco_gratis.json` e Fineco la cambia ogni mese: per aggiornarla esegui `python aggiorna_fineco.py` (scarica il PDF ufficiale e lo legge con `pdftotext`, pacchetto poppler) e, per l'app, fai ricostruire l'APK. Non è un consiglio d'investimento: la promozione vale solo per le commissioni di acquisto, il TER resta.
9. **Elimina**: cancella il JSON del portafoglio aperto (chiede conferma).
10. **Cartella…**: i portafogli stanno in **una sola cartella**, scelta tra due possibilità: **sul computer** (o sul telefono) oppure **su Google Drive**; non si usano più cartelle insieme. La finestra mostra la cartella **in uso** e due schede. **Computer**: il campo del percorso e «Sfoglia…» (finestra di scelta del sistema); se la cartella non esiste viene creata. **Google Drive**: con Google Drive per desktop installato (unità virtuale `G:\Il mio Drive` o `My Drive`, cartella `Google Drive` nella home o in `Library/CloudStorage`) un pulsante usa la cartella `portafogli` dentro Drive; senza Drive sul computer c'è **Google Drive online**, una cartella collegata tramite una piccola web app di Google Apps Script (`drive/mymoney_drive.gs`, pulsante «Copia lo script»): si incolla in script.google.com, si cambia la CHIAVE, si distribuisce come «App web» (Esegui come: Me, Accesso: Chiunque) e si incolla in myMoney l'indirizzo con `?key=…`. Il programma legge i portafogli dalla cartella online `myMoneyPortafogli` (copia di lavoro nella cartella dell'utente, riletta ogni 20 secondi) e ogni salvataggio, modifica o eliminazione va online; se Google non risponde il salvataggio non avviene. Chi conosce l'indirizzo con la chiave può leggere e modificare i portafogli, e anche il `2026.json` dei conti se sta in quella cartella. **Android**: stessa finestra con «Telefono» (selettore di Android: memoria interna o SD) e «Google Drive» (selettore su Drive); senza scelta i portafogli stanno nella memoria dell'app, e «Usa la memoria dell'app» scollega la cartella. Scegliendo un'altra cartella la precedente non viene più usata e i suoi file restano dove sono; se la nuova è vuota riceve una copia dei portafogli di prima (e `schema.json`), se ha già portafogli si usano solo quelli. «Torna alla cartella predefinita» ripristina la cartella `portafogli/` del programma (con l'installer: `Documenti\myMoney\portafogli`). La scelta è ricordata (`config.json` nella cartella dell'utente) e si può dare anche da riga di comando: `python avvia_myMoney.py --cartella "G:\Il mio Drive\portafogli"` (`--cartella ""` per tornare a quella predefinita). Le schede note dei titoli restano nel programma.
11. **Scarica JSON**: esporta la definizione del portafoglio aperto (con i vincoli della frontiera).
12. **Report PDF** (solo PC): stampa tutta la pagina del portafoglio aperto e la salva come PDF (nel dialogo di stampa del browser scegli «Salva come PDF»).

## Conti personali

I conti di un anno stanno in un solo file, **`2026.json`**, nella cartella dei portafogli oppure nella sua sottocartella `2026`, dove vanno i PDF degli estratti conto. Se ce ne sono due vale il più recente. La pagina lo riscrive solo quando cambi qualcosa.

myMoney ha tre pagine, sempre raggiungibili dai tre pulsanti in fondo (in alto sul PC): **Panoramica**, **Estratto conto** e **Investimenti**, cioè `portafoglio.html`. La casetta degli investimenti riporta alla Panoramica.

- **Panoramica** (la prima schermata): tutto in uno schermo. In alto il **risultato** dal 1° gennaio a oggi, cioè quanto è cambiato il patrimonio (conti più investito al costo), con le entrate e le uscite totali; sotto, più in piccolo, la differenza di conto corrente, conto deposito e investimenti, che sommate danno il risultato. Toccando il risultato si vede da dove viene: ogni conto prima e adesso, e le voci che non sono né entrate né uscite (giroconti con conti che non si vedono, dividendi, guadagno delle vendite, commissioni). Toccando gli investimenti si vedono i titoli al costo. Se manca l'investito di partenza il risultato comprende solo i conti, e lo dice.
  - **Saldo complessivo**, al centro: un'area verde sopra il saldo di fine anno prima e rossa sotto. Si apre per mesi: una curva morbida che parte dal saldo di fine anno prima e passa dai saldi veri di fine mese (segnati con un pallino), senza mai andare più su o più giù di loro; il mese in corso è tratteggiato. Con «Giorni» si vede il saldo a fine giornata, a gradini perché segue i movimenti. I numeri dicono quanto dista dal saldo di fine anno prima; con l'interruttore **Valori assoluti** lo stesso grafico mostra gli euro del saldo. Toccando un mese si filtrano i costi.
  - **Costi per categoria** e **Investimenti**, sotto: le uscite a barre e il portafoglio nell'anno (valore di mercato e investito giorno per giorno, dall'ultimo portafoglio aperto). Sul telefono si parte dai costi e si passa all'altra scheda col dito o dalle linguette, su tablet e PC stanno affiancate. Toccando una barra si apre l'Estratto conto su quella categoria.
  - In alto a destra compare un avviso se c'è un estratto da leggere, un conto che non torna o una categoria incerta. Su uno schermo molto basso la pagina scorre in verticale.
- **Estratto conto**: quanto per ogni categoria, i filtri (mese, conto o carta, uscite o entrate, categoria, testo o importo) e i movimenti, con il totale di ciò che è filtrato sempre in vista. Toccando una categoria si filtra l'elenco, che si può ordinare per data o per importo. Toccando un movimento si apre la sua scheda: un tocco su un'altra categoria lo sposta, volendo insieme agli altri uguali, e si può annullare. «Mese per mese» confronta le categorie nei mesi. Sul PC categorie, elenco e scheda stanno affiancati.
- **File ed estratti**, dalla testata dell'Estratto conto: i PDF della cartella, la lettura di quelli nuovi, il controllo che saldo iniziale + movimenti = saldo finale, e `2026.json`.
- **Carta di credito**: ogni addebito sul conto è sostituito dalle righe dell'estratto della carta, così niente si conta due volte. Le spese contano nel giorno dell'addebito; `data_acquisto` conserva quello vero.
- **Conto deposito** e altri conti: in `altri_conti`, con i loro saldi. Un passaggio tra due conti ha due righe che si annullano («Trasferimenti interni», collegate da `abbinato_a`).
- **Investito**: il costo dei titoli che possiedi ancora (prezzo medio, commissioni comprese), cioè `investito_iniziale` + acquisti − costo dei titoli venduti. Con `investimenti_iniziali` (`titolo`, `quote`, `costo`) si conosce anche il costo dei titoli comprati negli anni prima. Il risultato delle vendite e i dividendi restano a parte; il valore di mercato arriva dalla pagina degli investimenti e non si somma.
- **Gemini** (facoltativo): legge i PDF nuovi della sottocartella e aggiunge i movimenti al file, con una categoria proposta. Serve una chiave di Google AI Studio, che resta sul dispositivo: su Windows cifrata con il profilo dell'utente, su Android nell'Android Keystore. Il PDF viene inviato a Google, solo quando premi il pulsante. Con Google Drive online i PDF non si leggono: servono la cartella sul computer o Google Drive per desktop.

Test: `node --test tests/*.cjs` e `python -m unittest tests/test_conti_pc.py tests/test_portafoglio.py`.

## Widget per il desktop

Il widget (dalla dashboard: menu **Altro → Widget sul desktop**, visibile solo con myMoney sul PC Windows; oppure myMoney widget dal menu Start, o `python widget.py`) apre una piccola finestra sempre in primo piano, come il widget Android: valore del portafoglio, rendita sull'investito, **rendimento nel periodo del grafico** (1 mese… YTD, Tutto) e variazione di oggi, grafico con gli assi e l'ora dell'ultimo aggiornamento. Usa gli stessi portafogli e la stessa cartella scelta nel programma (anche Google Drive) e scarica da justETF i prezzi aggiornati, da solo (ogni ora, scelta dalle impostazioni). Serve solo Python con Tkinter, già incluso nell'installazione normale di Python per Windows.

- **Port. ›**: passa al portafoglio successivo, in cerchio.
- **Periodo ›** (accanto a «Port. ›», per esempio «1 anno ›»): un tocco passa al periodo successivo del grafico (1 mese, 3 mesi, 6 mesi, 1 anno, 3 anni, 5 anni, YTD, Tutto), in cerchio; vale sia per il widget Android sia per quello Windows.
- **Freccia circolare** (tra «Port. ›» e la rotellina, nel widget Android e in quello Windows): un tocco riscarica subito i prezzi del portafoglio mostrato e ricalcola. Mentre aggiorna, su Android compare al suo posto una piccola rotellina di attesa, su Windows la freccia gira; in entrambi in basso si legge «aggiorno…». Se l'aggiornamento non riesce restano i valori di prima, con «non aggiornato» accanto all'ora in basso e un puntino rosso al centro della freccia per 10 minuti.
- **Stessi prezzi della pagina**: le quotazioni gettex sono in comune. Sul PC chi le scarica per ultimo, il programma (la pagina) o il widget, le scrive in `gettex.json` nella cartella dei dati; l'altro le usa entro pochi secondi senza riscaricarle. Su Android l'app passa le sue al widget e, all'apertura o al ritorno nell'app, prende quelle che il widget ha scaricato dopo. Vale sempre la quotazione più recente, così pagina e widget mostrano lo stesso valore.
- **⚙** (o tasto destro): periodo del grafico, frequenza di aggiornamento (15 minuti… 6 ore), dimensione (piccolo, medio, grande), «Avvia con Windows», «Aggiorna ora», «Chiudi il widget».
- Si sposta trascinandolo con il mouse (la posizione è ricordata); il doppio clic aggiorna subito.
- **Posizione rispetto alle altre finestre** (nelle impostazioni): «Dietro le finestre» (predefinita: se ci passi sopra con un'altra finestra il widget resta sotto, come un widget sul desktop), «Normale» o «Sempre in primo piano».
- **Avvio automatico con Windows**: la spunta «Avvia con Windows» nelle impostazioni, oppure `python widget.py --avvio on` (per toglierlo: `--avvio off`). Mette un piccolo file `myMoney-widget.vbs` nella cartella Esecuzione automatica dell'utente, che avvia il widget senza finestre nere.
- Non ha bisogno che myMoney sia aperto: legge i file JSON direttamente. `python widget.py --prova` stampa i valori senza aprire la finestra.

## Sintesi e grafici

- **Valore attuale** e **Investito**: l'investito è il costo (a costo medio) di ciò che hai ancora in portafoglio; quello che hai venduto non ne fa parte.
- **Risultato**: guadagno non realizzato (valore − investito) più guadagno realizzato con le vendite, in euro e in percentuale **sull'investito**, con il rendimento annuo ponderato nel tempo (XIRR).
- **Rendita strategia**: come saresti oggi se avessi messo 1 € su ogni titolo che hai in portafoglio il giorno del suo primo acquisto (media dei titoli): misura la bontà della scelta dei titoli a prescindere dagli importi.
- **Zoom orizzontale** sui grafici nel tempo: con la rotellina del mouse (PC) ci si avvicina o allontana attorno al cursore, con il pizzico a due dita (telefono, app Android); trascinando ci si sposta nel tempo; «↺ tutto» o il doppio clic mostrano di nuovo tutto il periodo. A grafico intero la rotellina fa scorrere la pagina.
- I grafici nel tempo hanno i periodi 1, 3, 5 anni, **YTD** (da inizio anno) e Tutto; anche il grafico del widget Android.
- **Frontiera efficiente e Ribilanciamento**: nella pagina la frontiera è solo il grafico (un clic su un punto apre il Ribilanciamento con quel punto come obiettivo). Tutto il resto è nella finestra del pulsante **Ribilanciamento…**: dati della frontiera (1, 3, 5 anni, rendimenti prudenti), vincoli, cursore e pulsanti del rischio, il grafico che si aggiorna con l'obiettivo scelto, il portafoglio proposto, le spunte e la tabella con acquisti e vendite da fare. La sezione «Il tuo portafoglio» non è più nella pagina: sta dentro il Ribilanciamento.
- **Periodo dei grafici**: un solo selettore, ripetuto in «Storico del portafoglio» e «Il tuo andamento», per tutti i grafici: Dall'inizio, 5, 3, 2, 1 anno, YTD, 1 mese, 1 settimana, 1 giorno (sempre fino all'ultimo giorno; «Il tuo andamento» non parte mai prima del primo acquisto). Ogni grafico mostra in alto la **variazione percentuale nel periodo visualizzato** (anche con lo zoom; per i tuoi acquisti è il rendimento del periodo al netto dei versamenti).
- **Frontiera efficiente**: in alto si vede su quanti anni di storico è calcolata (1, 3 o 5; predefinito 3) e si può cambiare con i tre pulsanti.
- **Analisi** (pulsante «Analisi» in alto e dentro il Ribilanciamento): finestra con la **valutazione del portafoglio** e la **qualità dei fondi**. La valutazione ha 13 indicatori oggettivi con semaforo (verde nei limiti, giallo vicino al limite, rosso fuori): rischio, perdita massima, Sharpe, distanza dalla frontiera, fondi effettivi, DR, peso del fondo maggiore, quota di rischio del fondo maggiore, TER, tecnologia, area geografica maggiore, quota azionaria, numero di titoli; vale sul portafoglio corrente, sul piano proposto (se ci sono acquisti pianificati) o, dal Ribilanciamento, sull'obiettivo scelto; le soglie sono indicative e si cambiano in «Imposta le soglie». La qualità dei fondi mostra per ogni fondo valore gestito, dati storici (data di lancio e anni), replica (fisica, sintetica, ETC), spread denaro-lettera di gettex ed emittente, con semafori e il peso su fondi piccoli, giovani o sintetici. Il rating dell'emittente non è nei dati dell'app.
- **Punti della frontiera che migliorano l'Analisi**: ogni punto della curva è valutato con gli stessi 13 indicatori e le stesse soglie di «Analisi». Un anello verde pieno segna i punti **tutto verde**, un anello verde tratteggiato quelli che **migliorano** il portafoglio corrente (nessun rosso in più e più verdi); la legenda ne dà il numero e il passaggio del mouse mostra verdi, gialli e rossi di ogni punto. Nel Ribilanciamento il criterio **«Analisi: punto della frontiera con più indicatori verdi»** sceglie come obiettivo, tra i punti tutto verde (se non ce ne sono, tra quelli che migliorano), quello con meno rossi e gialli e, a parità, il più vicino ai pesi attuali (meno da comprare e vendere); se nessun punto migliora l'Analisi attuale si resta sul piano proposto. La «distanza dalla frontiera» sulla curva è sempre verde: contano gli altri indicatori, e cambiando le soglie cambiano anche i punti.
- **Pulsanti «i»**: accanto ai dati importanti di tutta la pagina (riquadri, tabelle, grafici, composizione, frontiera, ribilanciamento, modifica) un clic apre una finestrella con cos'è, come si legge e i valori tipici; si chiude con Esc, un clic fuori o la ×.
- **Portafoglio corrente e Piano proposto nella frontiera**: «Corrente» (verde) è calcolato solo su ciò che hai inserito tu come acquisti e vendite (transazioni): un ribilanciamento non ne crea mai. «Proposto» (viola) è investito + da investire. Salvando un nuovo portafoglio da un ribilanciamento, le quote da comprare e vendere finiscono nel file come `obiettivo`; nella tabella, sotto **«Investito»**, compare per ogni titolo la riga **«Acq. N quote × prezzo = importo»** (verde) o **«Vendi …»** (rossa); il valore sopra è «—» se non hai ancora nessuna transazione su quel titolo. Le proposte esistono solo se sono nel file (campo `obiettivo`): i portafogli salvati prima vanno ribilanciati di nuovo con «Crea il portafoglio con queste operazioni…». Quando inserisci gli acquisti e le vendite reali in Modifica portafoglio le righe scendono da sole e spariscono quando hai pareggiato il piano; salvando da Modifica portafoglio nel file restano solo le differenze ancora aperte (a 0 la proposta di quel titolo sparisce, e se cambi pesi o titoli le proposte vengono annullate). Il pulsante **«Annulla proposte»**, accanto a «Modifica portafoglio…» e attivo solo se ci sono proposte, le toglie dal file (stesso file: pesi e transazioni restano) (se cambi i pesi nella modifica, il piano proposto viene scartato).
- **Ribilanciamento…** (in Frontiera efficiente): quante quote comprare o vendere per portarti sui pesi scelti (piano, massimo Sharpe, rischio minimo o il punto della frontiera che hai selezionato). Imposti il **«Totale dell'investimento da raggiungere»** (predefinito: il valore dell'investimento del portafoglio): la differenza con quello che hai ora è la somma da investire o da disinvestire, e il ribilanciamento calcola quante quote comprare e vendere di ogni titolo per arrivarci, ai pesi del punto scelto sulla frontiera. **Quota per classe**: per Azionario, Obbligazionario, Materie prime (e Altro) due slider, minimo e massimo; predefinito tutto l'intervallo (0%–100%). Sono i limiti per classe della frontiera e si salvano nel file (`vincoli`). Sotto il grafico, la tabella **ripartizione per classe** confronta quella attuale (dai tuoi acquisti, o il piano se non ne hai), il nuovo obiettivo e quella dopo le operazioni. I dati della frontiera sono di **3 anni** di storico, se non scegli altro. Con le spunte **Permetti acquisti** e **Permetti vendite dei titoli che ho già**: *senza spunte* i titoli che hai già non si toccano e i nuovi pesi si applicano solo ai titoli non ancora acquistati (non si arriva alla frontiera, è una simulazione); *con entrambe* il ribilanciamento compra e vende per arrivare ai pesi scelti; solo acquisti: non si vende nulla, i titoli che superano l'obiettivo restano come sono e la somma da investire (la variazione) va agli altri per avvicinarsi ai pesi scelti; solo vendite: si vende l'eccesso e si comprano i titoli nuovi con l'incasso. **«Crea il portafoglio con queste operazioni…»** salva un nuovo portafoglio (nuovo o nuova versione) con i nuovi pesi e acquisti e vendite già impostati tra i movimenti (quote intere, prezzi di oggi): quando le esegui davvero correggi prezzi e date in Modifica portafoglio.

## Formato di un portafoglio

Lo schema è in [`portafogli/schema.json`](portafogli/schema.json). Esempio (`portafogli/esempio_V1.json`):

```json
{
  "$schema": "schema.json",
  "nome": "mioPortafoglio",
  "versione": "V1",
  "descrizione": "Una frase che spiega il portafoglio",
  "valore": 40000,
  "titoli": [
    {"isin": "IE00B4L5Y983", "peso": 60},
    {"isin": "IE00B1FZS798", "peso": 40}
  ],
  "vincoli": {
    "fondi": { "IE00B4L5Y983": [40, 70] },
    "classi": { "Azionario": [50, 80] }
  }
}
```

| Campo | Regola |
|---|---|
| `nome` | obbligatorio; solo lettere e cifre (niente spazi né simboli), al massimo 30 caratteri; il file si chiama `nome_Vn.json` |
| `versione` | obbligatoria; `V1`, `V2`, `V3`… (anche solo il numero) |
| `descrizione` | obbligatoria; al massimo 300 caratteri |
| `valore` | **facoltativo**; investimento totale in euro da ripartire sui pesi (se manca: 10.000) |
| `titoli` | da 1 a 30 elementi `{ "isin" }`; ISIN con cifra di controllo valida, non ripetuto. **I pesi non si scrivono**: si calcolano da soli dalle `transazioni` (quote eseguite e pianificate × prezzo medio d'acquisto; un titolo senza quote né movimenti pesa l'1%, uno già venduto per intero 0, senza nessuna quota i pesi sono uguali). I file vecchi con `peso` si leggono ancora: il peso vale finché non ci sono quote. |
| `vincoli` | **facoltativo**; limiti iniziali della frontiera in percentuale, `[minimo, massimo]`: `fondi` per ISIN e `classi` (`Azionario`, `Obbligazionario`, `Materie prime`). Se manca: peso del piano ±10 punti per fondo |
| `transazioni` | **facoltativo**; gli acquisti e le vendite reali: elementi `{ "isin", "data" (AAAA-MM-GG), "tipo" (`acquisto` o `vendita`), "quote", "prezzo" }`. Le quote sono sempre positive (la vendita si indica con il tipo); a pari data gli acquisti vengono prima; non si può vendere più di quanto si ha. Un titolo già venduto resta in `titoli` con `peso` 0. Con le transazioni la pagina calcola quote, costo medio (la vendita toglie quote al costo medio), rendita non realizzata e realizzata, andamento e rendimento nel tempo; se mancano, mostra acquisti d'esempio dal piano. |
| `obiettivo` | **facoltativo**; il piano proposto da un ribilanciamento: le quote da avere di ogni titolo, `[{ "isin", "quote" }]`. «Da investire» = quote obiettivo − quote che hai davvero (dalle `transazioni`); si scrive da solo salvando un ribilanciamento. |
| `transazioni[].pianificata` | `"Y"` o `"N"` (se manca vale `N`): `Y` = operazione solo pianificata, non conta come investito e compare come «da investire» (riga Acq./Vendi sotto «Investito»); `N` = eseguita (investita). In «Modifica portafoglio» la spunta **«Pianificato»** su ogni operazione imposta `Y`; togliendola l'operazione diventa eseguita e la proposta si riduce. Un titolo risulta **pianificato** se ha almeno una quota ancora da comprare o vendere. «Annulla proposte» toglie anche le operazioni `Y`. |
| `frontiera` | **facoltativo**; come è stata calcolata la frontiera efficiente: `{"finestra": 1, 3 o 5 (anni di storico), "prudente": true o false}`. Si scrive da solo, insieme ai `vincoli`, quando salvi un portafoglio dalla frontiera («Salva come nuovo portafoglio…»): riaprendolo ritrovi la stessa curva e il punto salvato ci sta sopra. |

## Dove stanno i dati

- **`portafogli/`** (nel repository, o la cartella scelta con «Cartella…»): i JSON dei portafogli e lo schema; le schede note dei titoli (`portafogli/titoli/<ISIN>.json`) restano sempre nel repository.
- **Cartella dell'utente** (`%LOCALAPPDATA%\myMoney`, oppure `~/.myMoney`): `prezzi.json` (ultimo scarico), `ultimo.json` (ultimo portafoglio aperto), `config.json` (cartella scelta) e `titoli/<ISIN>.json` (scheda e storico dei prezzi scaricati oggi da justETF).
- Gli acquisti inseriti nella pagina restano nel browser, separati per portafoglio.
- Nessun database.

## Limiti da conoscere

- Tutti i prezzi vengono da justETF, in euro. Lo **storico** è quello del grafico di justETF (riferimento XETRA); il **prezzo di oggi** è quello in tempo reale di **gettex** (media tra denaro e lettera), lo stesso che justETF mostra nel riquadro «Quotazione», così i valori coincidono con la pagina del titolo. Il prezzo gettex viene letto dal canale in tempo reale che usa il sito di justETF (non è un'interfaccia ufficiale: se non risponde o cambia, restano i prezzi XETRA del grafico e compare l'avviso «gettex non raggiunto»). Vale per la pagina, l'app, il widget Android e il widget del desktop. Possono restare piccole differenze con Borsa Italiana o con un'altra sede di negoziazione.
- Per un ISIN non presente in `portafogli/titoli/` la composizione viene dalla pagina di justETF, che elenca solo i primi paesi, settori e titoli: la quota restante finisce in «Altro». Aree geografiche e valute sono stimate dai paesi. «Scambi medi a Milano» non è disponibile per questi titoli («n.d.»).
- Lo storico in comune parte dal titolo con la storia più breve.
- Analisi tecnica sui dati storici, non consulenza.
