# myMoney: istruzioni per Claude

- Rispondi e scrivi i testi dell'interfaccia in **italiano**.
- Lo stack è volutamente semplice: una sola pagina `portafoglio.html` (CSS e JS vanilla inline, grafici SVG), server Python `avvia_myMoney.py`, app Android Capacitor in `app-android/`. Niente framework né build per la pagina. Vedi `README.md` per i dettagli.

## Interfacce: sempre con l'agente `ui-designer`

Ogni lavoro di progettazione o modifica dell'interfaccia (nuova schermata, sezione, finestra, grafico, tabella, componente; restyling o redesign; tema, colori, caratteri, layout, testi dei pulsanti; adattamento a telefono, tablet, PC o stampa) va **delegato all'agente `ui-designer`** (`.claude/agents/ui-designer.md`), che segue la skill `design-dashboard-finanziarie` (`.claude/skills/design-dashboard-finanziarie/SKILL.md`).

- Si progetta **mobile-first**: prima lo smartphone (360–430px), poi tablet e PC, dove il layout occupa tutta la larghezza disponibile (niente colonne vuote ai lati).
- Ogni pagina è autoconsistente: sta in uno schermo senza scorrimento verticale né orizzontale (sul telefono le sezioni diventano viste separate).
- In panoramica sono in primo piano rendimento sull'investito, rendita strategia e rendimento annuo con la tendenza; in basso a destra la frontiera efficiente. La composizione è un carosello a schede con i puntini, una scheda per ogni ripartizione.
- Anche le piccole modifiche visive passano dall'agente, così tema, token e regole restano coerenti.
- Le modifiche di sola logica (calcoli, dati, Python) non richiedono l'agente; se toccano anche l'aspetto, la parte visiva va a lui.
