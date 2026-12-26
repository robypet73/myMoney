package it.robypet73.mymoneyportafogli;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.DocumentsContract;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Lettura della cartella dei portafogli (telefono o Google Drive), usata dall'app e dal widget.
 * Google Drive risponde subito con l'elenco che ricorda e lo aggiorna dopo: qui si chiede l'aggiornamento e si aspetta che finisca.
 */
final class MyMoneyCartella {
    static final String FILE_PF = "[A-Za-z0-9]{1,30}_V[0-9]{1,3}\\.json";

    static final class Voce {
        String nome;
        Uri uri;
        long data, byteTot;

        /** Cambia quando il file viene sostituito o modificato; vuota se il gestore dei file non dà la data. */
        String firma() {
            return data > 0 ? data + ":" + byteTot : "";
        }
    }

    static final class Elenco {
        final Map<String, Voce> file = new HashMap<String, Voce>();
        boolean completo;  // false: l'elenco era ancora in caricamento o non si è potuto aggiornare
    }

    private MyMoneyCartella() {
    }

    static Uri albero(Context c) {
        String t = c.getSharedPreferences(MyMoneyFolderPlugin.PREFS, 0).getString(MyMoneyFolderPlugin.KEY, null);
        return t == null ? null : Uri.parse(t);
    }

    /** I portafogli della cartella (solo nome_Vn.json: gli altri file non si aprono). Aspetta al massimo attesaMs che l'elenco sia aggiornato. */
    static Elenco elenca(Context c, Uri albero, long attesaMs) throws IOException {
        final ContentResolver cr = c.getContentResolver();
        final Uri figli = DocumentsContract.buildChildDocumentsUriUsingTree(albero, DocumentsContract.getTreeDocumentId(albero));
        long fine = System.currentTimeMillis() + attesaMs;
        rinfresca(cr, figli, attesaMs / 2);
        String[] colonne = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED, DocumentsContract.Document.COLUMN_SIZE};
        while (true) {
            Cursor q;
            try {
                q = cr.query(figli, colonne, null, null, null);
            } catch (Exception e) {
                throw new IOException("cartella non leggibile: " + e.getMessage());
            }
            if (q == null) throw new IOException("cartella non leggibile");
            final CountDownLatch cambiato = new CountDownLatch(1);
            ContentObserver oss = new ContentObserver(null) {
                @Override
                public void onChange(boolean se) {
                    cambiato.countDown();
                }
            };
            try {
                q.registerContentObserver(oss);
                Bundle x = q.getExtras();
                boolean carica = x != null && x.getBoolean(DocumentsContract.EXTRA_LOADING, false);
                long resta = fine - System.currentTimeMillis();
                if (carica && resta > 0) {  // arriverà un avviso quando l'elenco è pronto; ogni 2 secondi si guarda comunque
                    cambiato.await(Math.min(2000, resta), TimeUnit.MILLISECONDS);
                    continue;
                }
                Elenco el = new Elenco();
                el.completo = !carica && (x == null || x.getString(DocumentsContract.EXTRA_ERROR) == null);
                while (q.moveToNext()) {
                    String nome = q.getString(1);
                    if (nome == null || !nome.matches(FILE_PF) || DocumentsContract.Document.MIME_TYPE_DIR.equals(q.getString(2))) continue;
                    Voce v = new Voce();
                    v.nome = nome;
                    v.uri = DocumentsContract.buildDocumentUriUsingTree(albero, q.getString(0));
                    v.data = q.isNull(3) ? 0 : q.getLong(3);
                    v.byteTot = q.isNull(4) ? 0 : q.getLong(4);
                    Voce gia = el.file.get(nome);  // Google Drive ammette due file con lo stesso nome: vale il più recente
                    if (gia == null || v.data > gia.data) el.file.put(nome, v);
                }
                return el;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("lettura interrotta");
            } finally {
                q.unregisterContentObserver(oss);
                q.close();
            }
        }
    }

    /** Chiede al gestore dei file (Google Drive) di riscaricare l'elenco; se non lo sa fare o ci mette troppo si va avanti. */
    private static void rinfresca(final ContentResolver cr, final Uri figli, long ms) {
        if (Build.VERSION.SDK_INT < 26) return;
        final CancellationSignal basta = new CancellationSignal();
        final CountDownLatch fatto = new CountDownLatch(1);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    cr.refresh(figli, null, basta);
                } catch (Exception e) {
                    // non previsto da questo gestore: resta l'elenco normale
                } finally {
                    fatto.countDown();
                }
            }
        }).start();
        try {
            if (!fatto.await(ms, TimeUnit.MILLISECONDS)) basta.cancel();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static String leggi(Context c, Uri u) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("file non leggibile");
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    /**
     * Ad app chiusa: se nella cartella c'è un portafoglio nuovo o cambiato, ne calcola i numeri e li mette nella cache del widget.
     * Solo la versione più recente di ogni portafoglio; quelli senza acquisti li calcola l'app quando si apre.
     */
    static void aggiornaWidget(Context c, long attesaMs) {
        Uri albero = albero(c);
        if (albero == null) return;
        SharedPreferences sp = c.getSharedPreferences(MyMoneyWidget.PREFS, 0);
        try {
            Elenco el = elenca(c, albero, attesaMs);
            if (el.file.isEmpty()) return;
            for (String f : MyMoneyWidget.recenti(new ArrayList<String>(el.file.keySet()))) {
                Voce v = el.file.get(f);
                String firma = v.firma();
                if (sp.contains(MyMoneyWidget.chiave(f)) && firma.equals(sp.getString(MyMoneyWidget.chiaveFirma(f), ""))) continue;
                if (firma.isEmpty() && sp.contains(MyMoneyWidget.chiave(f))) continue;  // senza data non si sa se è cambiato: ci pensa l'app
                try {
                    calcola(c, sp, f, v);
                } catch (Exception e) {
                    // file non valido o rete assente: restano i numeri di prima, si riprova al prossimo aggiornamento
                }
            }
            if (!el.completo) return;
            synchronized (MyMoneyWidget.LOCK) {  // i portafogli letti dalla cartella che non ci sono più escono dal widget
                SharedPreferences.Editor ed = sp.edit();
                for (String f : MyMoneyWidget.daTogliere(c, el.file.keySet()))
                    if (!sp.getString(MyMoneyWidget.chiaveFirma(f), "").isEmpty()) ed.remove(MyMoneyWidget.chiave(f)).remove(MyMoneyWidget.chiaveFirma(f));
                ed.apply();
            }
        } catch (Exception e) {
            // cartella non raggiungibile: resta ciò che c'è
        }
    }

    private static void calcola(Context c, SharedPreferences sp, String f, Voce v) throws Exception {
        String prima = sp.getString(MyMoneyWidget.chiave(f), null);
        JSONObject def = new JSONObject(leggi(c, v.uri));
        Map<String, String> dal = MyMoneyCalcolo.primoGiorno(def);
        if (dal.isEmpty()) return;
        Map<String, MyMoneyCalcolo.Storico> storici = new HashMap<String, MyMoneyCalcolo.Storico>();
        for (Map.Entry<String, String> e : dal.entrySet()) storici.put(e.getKey(), storico(e.getKey(), e.getValue()));
        String base = f.substring(0, f.lastIndexOf("_V")), vers = f.substring(f.lastIndexOf("_V") + 1, f.length() - 5);
        JSONObject d = MyMoneyCalcolo.sintesi(def, def.optString("nome", base) + " " + vers, storici, System.currentTimeMillis());
        if (d == null) return;
        synchronized (MyMoneyWidget.LOCK) {
            String ora = sp.getString(MyMoneyWidget.chiave(f), null);
            if (prima == null ? ora != null : !prima.equals(ora)) return;  // nel frattempo i numeri li ha scritti l'app: valgono i suoi
            sp.edit().putString(MyMoneyWidget.chiave(f), d.toString()).putString(MyMoneyWidget.chiaveFirma(f), v.firma()).apply();
        }
    }

    /** Prezzi e dividendi di un titolo da justETF, da qualche giorno prima del primo movimento a oggi. */
    private static MyMoneyCalcolo.Storico storico(String isin, String dal) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        Date inizio = new Date(f.parse(dal).getTime() - 10L * 24 * 3600 * 1000);
        JSONObject j = new JSONObject(MyMoneyWidget.http("https://www.justetf.com/api/etfs/" + isin + "/performance-chart?locale=en&currency=EUR&valuesType=MARKET_VALUE&reduceData=false&includeDividends=false&features=DIVIDENDS&dateFrom="
                + f.format(inizio) + "&dateTo=" + f.format(new Date())));
        MyMoneyCalcolo.Storico s = new MyMoneyCalcolo.Storico();
        valori(j.optJSONArray("series"), s.prezzi);
        JSONObject altro = j.optJSONObject("features");
        if (altro != null) valori(altro.optJSONArray("DIVIDENDS"), s.dividendi);
        return s;
    }

    private static void valori(JSONArray a, Map<String, Double> dove) throws Exception {
        java.util.Calendar g = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(g.getTimeZone());
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i), v = x.optJSONObject("value");
            double p = v == null ? 0 : v.optDouble("raw", 0);
            String giorno = x.optString("date", "");
            if (!(p > 0) || giorno.length() != 10) continue;
            g.setTime(f.parse(giorno));
            int d = g.get(java.util.Calendar.DAY_OF_WEEK);
            if (d != java.util.Calendar.SATURDAY && d != java.util.Calendar.SUNDAY) dove.put(giorno, p);
        }
    }
}
