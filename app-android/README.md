# App Android (APK)

Stessa pagina `portafoglio.html` del programma per PC, dentro un involucro [Capacitor](https://capacitorjs.com). **Non tocca** `avvia_myMoney.py`, `portafoglio.html` né `portafogli/`: l'app usa una copia modificata al momento della compilazione.

| File | A cosa serve |
|---|---|
| `motore.js` | il programma Python (`avvia_myMoney.py` + `fonti.py`) riscritto in JavaScript: elenco, salvataggio ed eliminazione dei portafogli (nella memoria dell'app), scarico da justETF, scheda dei titoli, prezzi |
| `prepara.py` | prepara `www/`: copia `conti.html` e `conti.js` (la prima pagina dell'app) e `portafoglio.html` con tre modifiche in memoria, scrive `seed.js` con i portafogli di `portafogli/`, le schede note dei titoli e le tabelle di `fonti.py` |
| `overlay/` | codice nativo Android aggiunto in compilazione: `MyMoneyFolderPlugin` (cartella scelta con il selettore di Android, sul telefono o su Google Drive), `MyMoneyContiPlugin` (conti: i dati di ogni anno nella memoria dell'app e il loro scarico in Download, PDF degli estratti, chiave di Gemini cifrata con l'Android Keystore), `MyMoneyWidget` + plugin (widget della schermata Home), risorse e permessi |
| `capacitor.config.json`, `package.json` | involucro Capacitor; `CapacitorHttp` rende nativo `fetch`, così justETF risponde senza limiti CORS |

## Come si ottiene l'APK

- Dalla cartella principale: doppio clic su `costruisci.cmd` (oppure `python costruisci.py android` per il solo APK). Crea `dist/v<versione>/myMoney-<versione>.apk`; serve Android Studio (SDK), un JDK 21+ (va bene il 25) e Node.js 24+ (JDK e Node, se mancano, si scaricano da soli). Capacitor 9. Vedi il README principale.
- Installalo sul telefono (consenti l'installazione da fonti sconosciute). Firma: senza `--keystore` è la chiave di debug del computer; se Android rifiuta l'aggiornamento perché la firma è diversa, disinstalla la versione precedente.

## Cartella dei portafogli (telefono o Google Drive)

Pulsante **Cartella…** in alto: si apre direttamente il selettore di cartelle di Android, dove scegli la memoria interna, la scheda SD o Google Drive. Il pulsante **Google Drive** accanto apre lo stesso selettore già posizionato su Drive: scegli (o crea) la cartella online dei portafogli con un tocco. **Scollega** (compare con una cartella collegata) torna alla memoria dell'app. Quando la cartella è collegata:
- all'apertura i JSON della cartella diventano i portafogli dell'app; se la cartella è vuota riceve quelli dell'app (e `schema.json`);
- «Salva come nuovo portafoglio» e «Carica JSON» scrivono lì un `nome_Vn.json`; «Elimina» sposta il file nella sottocartella `_eliminati`.

## Widget della schermata Home

Aggiungi il widget «myMoney» dalla schermata Home (tieni premuto su uno spazio vuoto → Widget). Mostra il nome del portafoglio aperto, il **valore**, la **rendita** (sull'investito se hai inserito acquisti, altrimenti nel periodo del grafico), la variazione di oggi e il **grafico** dell'andamento con gli assi in piccolo (valori a sinistra, mesi o anni in basso), più l'ora dell'**ultimo aggiornamento** in fondo. La **rotellina** in alto a destra apre le impostazioni: il portafoglio mostrato (con le frecce ‹ ›, come quelle sul widget), il periodo del grafico (1 mese, 3 mesi, 6 mesi, 1 anno, 3 anni, 5 anni, da inizio anno, tutto lo storico; per ogni widget) e la **frequenza di aggiornamento** dei prezzi (15 o 30 minuti, 1 ora, 2, 6 o 12 ore, una volta al giorno; predefinita 1 ora, uguale per tutti i widget). Con più di un portafoglio compaiono due piccolissime frecce ‹ › accanto alla rotellina: toccandole il widget passa al portafoglio precedente o successivo (ogni widget ricorda il suo). Il widget legge solo una cache locale che scrive l'app: a ogni apertura l'app calcola tutti i portafogli (anche quelli nuovi arrivati da Google Drive) con la pagina stessa, in una pagina nascosta, e li mette nella cache; quelli eliminati o rinominati escono da soli. La rendita sull'investito è la stessa dell'app: (valore − investito) ÷ investito, con l'investito = costo delle quote che hai al prezzo medio. Il widget si ridimensiona (più è alto, più dettagli); un tocco altrove apre l'app. La pagina passa i dati al widget mentre l'app è aperta; il widget poi aggiorna il valore da solo con i prezzi di justETF con la frequenza scelta (anche a schermo spento, se Android lo consente).

## Cosa fa e cosa no

- Come sul PC: apre l'ultimo portafoglio, scarica da justETF i dati e i prezzi **all'apertura**, salva/elimina portafogli, carica un JSON, frontiera, ribilanciamento.
- I portafogli stanno nella memoria dell'app (si parte da quelli della cartella `portafogli/`). Gli acquisti inseriti restano nell'app. Anche i conti stanno lì, e senza una copia scaricata si perdono disinstallando l'app.
- Nell'app non ci sono «Report PDF» e «Scarica JSON» dei portafogli. I conti invece si scaricano: «Scarica i conti» li mette in Download.
- Con i file in `dati-iniziali/` (accanto a `costruisci.py`) l'app parte con quei conti e quei portafogli. I conti entrano solo se nell'app non ce n'è nessuno; un portafoglio entra una volta sola e non sostituisce quelli che ci sono; con una cartella collegata valgono i portafogli della cartella.
- Di ogni portafoglio l'app apre da sola, e il widget mostra, la versione più recente.
- Prova sul computer: `python app-android/prepara.py`, poi servi `app-android/www` con un server statico.
