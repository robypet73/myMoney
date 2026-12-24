package it.robypet73.mymoneyportafogli;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import java.util.concurrent.TimeUnit;
import androidx.core.content.ContextCompat;
import android.os.PowerManager;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Widget: valore, rendita, variazione di oggi e grafico (con assi) del portafoglio aperto; la rotellina apre la scelta del periodo del grafico. */
public class MyMoneyWidget extends AppWidgetProvider {
    static final String PREFS = "mymoney_widget";
    static final String ACT_PREV = "it.robypet73.mymoneyportafogli.PREV";
    static final String ACT_NEXT = "it.robypet73.mymoneyportafogli.NEXT";
    static final String ACT_PER = "it.robypet73.mymoneyportafogli.PER";  // «periodo ›»: periodo successivo del grafico
    static final String ACT_AGG = "it.robypet73.mymoneyportafogli.AGG";  // freccia circolare: aggiorna subito prezzi e calcoli
    /** Per quanto si mostra «aggiornamento in corso» al massimo, anche se il lavoro non dovesse finire (rete appesa, processo chiuso). */
    static final long AGG_MAX_MS = 60 * 1000L;

    /** I dati di ogni portafoglio passato dalla pagina stanno in una voce «d_nomefile». */
    static String chiave(String file) {
        return "d_" + file;
    }

    static java.util.ArrayList<String> portafogli(Context c) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        for (String k : c.getSharedPreferences(PREFS, 0).getAll().keySet()) if (k.startsWith("d_")) out.add(k.substring(2));
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** La versione del file (data e dimensione) da cui vengono i numeri in cache: dice se nella cartella il portafoglio è cambiato. */
    static String chiaveFirma(String file) {
        return "fs_" + file;
    }

    /** Il nome del portafoglio senza la versione: Roberto_V1.json e Roberto_V3.json sono lo stesso portafoglio. */
    static String nomeBase(String file) {
        return file.replaceFirst("_V\\d+\\.json$", "").toLowerCase(Locale.ROOT);
    }

    static int versione(String file) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("_V(\\d{1,3})\\.json$").matcher(file);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** Di ogni portafoglio solo la versione più recente. */
    static java.util.ArrayList<String> recenti(java.util.List<String> file) {
        java.util.LinkedHashMap<String, String> m = new java.util.LinkedHashMap<String, String>();
        for (String f : file) {
            String g = m.get(nomeBase(f));
            if (g == null || versione(f) > versione(g)) m.put(nomeBase(f), f);
        }
        return new java.util.ArrayList<String>(m.values());
    }

    /** I portafogli che il widget mostra: quelli in cache, ognuno con la sua versione più recente. */
    static java.util.ArrayList<String> visibili(Context c) {
        return recenti(portafogli(c));
    }

    /** I portafogli in cache che non sono più tra quelli presenti. Se al loro posto c'è una versione nuova non ancora calcolata si tengono fino ad allora. */
    static java.util.ArrayList<String> daTogliere(Context c, java.util.Collection<String> presenti) {
        java.util.ArrayList<String> cache = portafogli(c), out = new java.util.ArrayList<String>();
        for (String f : cache) {
            if (presenti.contains(f)) continue;
            boolean attesa = false;
            for (String p : presenti) if (nomeBase(p).equals(nomeBase(f)) && !cache.contains(p)) attesa = true;
            for (String p : cache) if (presenti.contains(p) && nomeBase(p).equals(nomeBase(f))) attesa = false;
            if (!attesa) out.add(f);
        }
        return out;
    }

    /** Il portafoglio mostrato da un widget: quello scelto con le frecce, altrimenti l'ultimo aperto nell'app; sempre nella versione più recente. */
    static String corrente(Context c, int id) {
        java.util.ArrayList<String> l = visibili(c);
        if (l.isEmpty()) return null;
        android.content.SharedPreferences sp = c.getSharedPreferences(PREFS, 0);
        for (String scelto : new String[]{sp.getString("pf_" + id, null), sp.getString("ultimo", null)})
            if (scelto != null) for (String f : l) if (nomeBase(f).equals(nomeBase(scelto))) return f;
        return l.get(0);
    }

    /** Il nome del portafoglio come l'ha passato la pagina. */
    static String nomeDi(Context c, String file) {
        try {
            return new JSONObject(c.getSharedPreferences(PREFS, 0).getString(chiave(file), "{}")).optString("name", file);
        } catch (Exception e) {
            return file;
        }
    }

    static void sposta(Context c, int id, int passo) {
        java.util.ArrayList<String> l = visibili(c);
        if (l.size() < 2) return;
        int i = (l.indexOf(corrente(c, id)) + passo + l.size()) % l.size();
        c.getSharedPreferences(PREFS, 0).edit().putString("pf_" + id, l.get(i)).apply();
    }

    static PendingIntent azione(Context c, int id, String a) {
        Intent i = new Intent(c, MyMoneyWidget.class).setAction(a).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).setData(Uri.parse("mymoney://widget/" + id + "/" + a));
        return PendingIntent.getBroadcast(c, id * 8 + (ACT_PREV.equals(a) ? 2 : ACT_NEXT.equals(a) ? 3 : ACT_AGG.equals(a) ? 4 : 1), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    static final int UP = Color.parseColor("#1F9D6B");
    static final int DOWN = Color.parseColor("#D6453D");

    static final String TICK = "it.robypet73.mymoneyportafogli.TICK";
    static final int FREQ_DEFAULT = 60;  // minuti: ogni ora, se non scelto altro dalla rotellina

    /** Frequenza di aggiornamento scelta (minuti). */
    static int freqMin(Context c) {
        return c.getSharedPreferences(PREFS, 0).getInt("freq_min", FREQ_DEFAULT);
    }

    static long everyMs(Context c) {
        return freqMin(c) * 60 * 1000L;
    }

    /** Aggiornamento richiesto dal sistema (circa ogni ora): si scarica solo se è passato il tempo scelto dall'ultimo. */
    static void refreshIfStale(Context c) {
        long at = Long.MAX_VALUE;
        for (String f : visibili(c)) {
            try {
                at = Math.min(at, new JSONObject(c.getSharedPreferences(PREFS, 0).getString(chiave(f), "{}")).optLong("at", 0));
            } catch (Exception e) {
                at = 0;
            }
        }
        if (at == Long.MAX_VALUE) return;  // nessun portafoglio ancora passato dall'app
        if (System.currentTimeMillis() - at >= everyMs(c) - 5 * 60 * 1000L) refreshAsync(c, null);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        for (int id : ids) draw(c, m, id);
        schedule(c);
        refreshIfStale(c); // prezzi nuovi anche quando l'app è chiusa, con la frequenza scelta
    }

    @Override
    public void onEnabled(Context c) {
        schedule(c);
        scheduleWork(c);
    }

    @Override
    public void onDisabled(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(c));
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (TICK.equals(i.getAction())) {
            schedule(c);
            refreshAsync(c, goAsync());
            return;
        }
        if (ACT_PREV.equals(i.getAction()) || ACT_NEXT.equals(i.getAction())) {
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                sposta(c, id, ACT_NEXT.equals(i.getAction()) ? 1 : -1);
                draw(c, AppWidgetManager.getInstance(c), id);
            }
            return;
        }
        if (ACT_AGG.equals(i.getAction())) {
            aggiornaOra(c);
            return;
        }
        if (ACT_PER.equals(i.getAction())) {
            int id = i.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                String corrente = periodo(c, id)[0];
                int k = 0;
                for (int j = 0; j < PERIODI.length; j++) if (PERIODI[j][0].equals(corrente)) k = j;
                c.getSharedPreferences(PREFS, 0).edit().putString("per_" + id, PERIODI[(k + 1) % PERIODI.length][0]).apply();  // in cerchio
                draw(c, AppWidgetManager.getInstance(c), id);
            }
            return;
        }
        super.onReceive(c, i);
    }

    static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, MyMoneyWidget.class).setAction(TICK);
        return PendingIntent.getBroadcast(c, 1, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Prossimo aggiornamento tra 5 minuti (Android può ritardarlo a telefono in standby o con il risparmio energetico). */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        if (AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, MyMoneyWidget.class)).length == 0) return;
        long at = System.currentTimeMillis() + everyMs(c);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, tickIntent(c));
            else am.setAndAllowWhileIdle(AlarmManager.RTC, at, tickIntent(c));
        } catch (Exception e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC, at, tickIntent(c));
        }
    }

    static Constraints rete() {
        return new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build();
    }

    /** Aggiornamento automatico ogni ora in background (WorkManager: parte anche con l'app chiusa, dopo il riavvio e con il telefono in standby). */
    static void scheduleWork(Context c) {
        scheduleWork(c, false);
    }

    /** aggiorna = true: sostituisce il lavoro già programmato con la nuova frequenza (WorkManager non scende sotto i 15 minuti). */
    static void scheduleWork(Context c, boolean aggiorna) {
        try {
            WorkManager.getInstance(c).enqueueUniquePeriodicWork("mymoney-widget", aggiorna ? ExistingPeriodicWorkPolicy.UPDATE : ExistingPeriodicWorkPolicy.KEEP,
                    new PeriodicWorkRequest.Builder(MyMoneyWidgetWorker.class, Math.max(15, freqMin(c)), TimeUnit.MINUTES).setConstraints(rete()).build());
        } catch (Exception e) {
            // WorkManager non disponibile: resta l'allarme
        }
    }

    /** Un aggiornamento subito, in background. */
    static void refreshAsync(final Context c, final PendingResult pr) {
        try {
            scheduleWork(c);
            WorkManager.getInstance(c).enqueue(new OneTimeWorkRequest.Builder(MyMoneyWidgetWorker.class).setConstraints(rete()).build());
        } catch (Exception e) {
            // rete assente o WorkManager non disponibile
        } finally {
            if (pr != null) pr.finish();
        }
    }

    /** Freccia circolare: segna l'aggiornamento come in corso (il widget lo mostra subito) e scarica ora i prezzi di tutti i portafogli
     *  in cache, ricalcolando valore, rendita e grafico. Lavoro unico: tocchi ripetuti non ne avviano altri. Nessun vincolo di rete,
     *  così parte subito; senza rete fallisce e il widget lo dice. I portafogli tolti dall'app non tornano (refreshData scrive solo le voci ancora presenti). */
    static void aggiornaOra(Context c) {
        c.getSharedPreferences(PREFS, 0).edit().putLong("agg_ora", System.currentTimeMillis()).remove("agg_fallito").apply();
        refreshAll(c);
        try {
            WorkManager.getInstance(c).enqueueUniqueWork("mymoney-widget-ora", androidx.work.ExistingWorkPolicy.KEEP,
                    new OneTimeWorkRequest.Builder(MyMoneyWidgetWorker.class).setInputData(new androidx.work.Data.Builder().putBoolean("manuale", true).build()).build());
        } catch (Exception e) {
            fineAggiornaOra(c, false);
        }
    }

    /** Fine dell'aggiornamento chiesto con la freccia: toglie il segno «in corso» e, se non è riuscito, lo segnala per qualche minuto. */
    static void fineAggiornaOra(Context c, boolean ok) {
        android.content.SharedPreferences.Editor ed = c.getSharedPreferences(PREFS, 0).edit().remove("agg_ora");
        if (ok) ed.remove("agg_fallito");
        else ed.putLong("agg_fallito", System.currentTimeMillis());
        ed.apply();
        refreshAll(c);
    }

    /** true mentre è in corso l'aggiornamento chiesto con la freccia. */
    static boolean aggInCorso(Context c) {
        long t = c.getSharedPreferences(PREFS, 0).getLong("agg_ora", 0);
        return t > 0 && System.currentTimeMillis() - t < AGG_MAX_MS;
    }

    /** true per 10 minuti dopo un aggiornamento con la freccia non riuscito (rete assente, prezzi non disponibili). */
    static boolean aggFallito(Context c) {
        long t = c.getSharedPreferences(PREFS, 0).getLong("agg_fallito", 0);
        return t > 0 && System.currentTimeMillis() - t < 10 * 60 * 1000L;
    }

    static String http(String u) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(u).openConnection();
        h.setConnectTimeout(6000);
        h.setReadTimeout(8000);
        h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
        h.setRequestProperty("Accept-Language", "en-GB");
        InputStream in = h.getInputStream();
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        } finally {
            in.close();
            h.disconnect();
        }
    }

    /** Ultimo prezzo in euro di un titolo da justETF (stesso servizio della pagina). */
    static Double eurPrice(String isin) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            Date now = new Date();
            String url = "https://www.justetf.com/api/etfs/" + isin + "/performance-chart?locale=en&currency=EUR&valuesType=MARKET_VALUE&reduceData=false&includeDividends=false&features=DIVIDENDS&dateFrom="
                    + f.format(new Date(now.getTime() - 8L * 24 * 3600 * 1000)) + "&dateTo=" + f.format(now);
            JSONArray s = new JSONObject(http(url)).optJSONArray("series");
            if (s == null || s.length() == 0) return null;
            return s.getJSONObject(s.length() - 1).getJSONObject("value").getDouble("raw");
        } catch (Exception e) {
            return null;
        }
    }

    /** Prezzi in tempo reale di gettex (media tra denaro e lettera, come mostra justETF), dal canale che usa la pagina di justETF: si sottoscrivono
     *  tutti gli ISIN, si legge la prima quotazione di ciascuno e si chiude (al massimo 8 secondi). Mappa vuota se il canale non è raggiungibile. */
    static Map<String, Double> gettex(java.util.Collection<String> isins) {
        return gettex(isins, null);
    }

    /** giorni: se non è null riceve il giorno (AAAA-MM-GG) di ogni quotazione, dal suo orario. */
    static Map<String, Double> gettex(java.util.Collection<String> isins, Map<String, String> giorni) {
        Map<String, Double> out = new HashMap<String, Double>();
        java.util.ArrayList<String> lista = new java.util.ArrayList<String>(new java.util.LinkedHashSet<String>(isins));
        if (lista.isEmpty()) return out;
        javax.net.ssl.SSLSocket s = null;
        try {
            String host = "api.mobile.stock-data-subscriptions.justetf.com";
            long fine = System.currentTimeMillis() + 8000;
            s = (javax.net.ssl.SSLSocket) javax.net.ssl.SSLSocketFactory.getDefault().createSocket(host, 443);
            s.setSoTimeout(4000);
            byte[] kb = new byte[16];
            new java.security.SecureRandom().nextBytes(kb);
            StringBuilder ids = new StringBuilder();
            for (String i : lista) ids.append(ids.length() == 0 ? "" : ",").append(i);
            String req = "GET /?subscription=trend&parameters=isins:" + ids + "/currency:EUR/language:it HTTP/1.1\r\nHost: " + host
                    + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + android.util.Base64.encodeToString(kb, android.util.Base64.NO_WRAP)
                    + "\r\nSec-WebSocket-Version: 13\r\nUser-Agent: myMoney\r\n\r\n";
            java.io.OutputStream os = s.getOutputStream();
            os.write(req.getBytes("UTF-8"));
            os.flush();
            java.io.InputStream in = s.getInputStream();
            StringBuilder testa = new StringBuilder();
            while (!testa.toString().endsWith("\r\n\r\n")) {
                int b = in.read();
                if (b < 0 || testa.length() > 8192) return out;
                testa.append((char) b);
            }
            if (!testa.toString().startsWith("HTTP/1.1 101")) return out;
            ByteArrayOutputStream parti = new ByteArrayOutputStream();
            while (out.size() < lista.size() && System.currentTimeMillis() < fine) {
                int b1 = in.read(), b2 = in.read();
                if (b1 < 0 || b2 < 0) break;
                int op = b1 & 0x0F;
                long ln = b2 & 0x7F;
                if (ln == 126) ln = ((long) in.read() << 8) | in.read();
                else if (ln == 127) {
                    ln = 0;
                    for (int k = 0; k < 8; k++) ln = (ln << 8) | in.read();
                }
                if (ln > 1000000) break;
                byte[] dati = new byte[(int) ln];
                int got = 0;
                while (got < dati.length) {
                    int n = in.read(dati, got, dati.length - got);
                    if (n < 0) return out;
                    got += n;
                }
                if (op == 8) break;
                if (op == 1 || op == 0) {
                    parti.write(dati);
                    if ((b1 & 0x80) == 0) continue;
                    String testo = parti.toString("UTF-8");
                    parti.reset();
                    try {
                        JSONObject j = new JSONObject(testo);
                        String isin = j.optString("isin", "");
                        JSONObject mid = j.optJSONObject("mid");
                        if (mid != null && mid.optDouble("raw", 0) > 0 && lista.contains(isin) && !out.containsKey(isin)) {
                            out.put(isin, mid.getDouble("raw"));
                            String ts = j.optString("timestamp", "");
                            if (giorni != null && ts.length() >= 10) giorni.put(isin, ts.substring(0, 10));
                        }
                    } catch (Exception e) {
                        // messaggio non valido: si ignora
                    }
                }
            }
        } catch (Exception e) {
            // canale non raggiungibile: restano i prezzi XETRA del grafico
        } finally {
            if (s != null) {
                try {
                    s.close();
                } catch (Exception e) {
                    // ignorato
                }
            }
        }
        return out;
    }

    /** Ricalcola valore e rendita con i prezzi attuali delle posizioni salvate dalla pagina (anche con l'app chiusa). */
    /** Lucchetto comune: il plugin (dati dall'app) e l'aggiornamento in background non devono sovrascriversi a vicenda. */
    static final Object LOCK = new Object();

    /** Quotazioni gettex in comune tra l'app e il widget (voce «gx»): {isin: {p, d, at}}, at = millisecondi dello scarico.
     *  Chi scarica per ultimo le scrive; l'altro le usa, così app e widget mostrano gli stessi prezzi. */
    static JSONObject gx(Context c) {
        try {
            return new JSONObject(c.getSharedPreferences(PREFS, 0).getString("gx", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** Aggiunge alle quotazioni in comune quelle più recenti di q ({isin: {p, d, at}}); true se qualcuna è cambiata. */
    static boolean salvaGx(Context c, JSONObject q) {
        if (q == null || q.length() == 0) return false;
        synchronized (LOCK) {
            JSONObject tutte = gx(c);
            boolean cambiate = false;
            java.util.Iterator<String> it = q.keys();
            while (it.hasNext()) {
                String isin = it.next();
                JSONObject x = q.optJSONObject(isin);
                if (x == null || x.optDouble("p", 0) <= 0 || x.optString("d", "").length() != 10 || x.optLong("at", 0) <= 0) continue;
                JSONObject ora = tutte.optJSONObject(isin);
                if (ora != null && ora.optLong("at", 0) >= x.optLong("at", 0)) continue;
                try {
                    tutte.put(isin, new JSONObject().put("p", x.optDouble("p")).put("d", x.optString("d")).put("at", x.optLong("at")));
                    cambiate = true;
                } catch (Exception e) {
                    // quotazione non valida: si ignora
                }
            }
            if (cambiate) c.getSharedPreferences(PREFS, 0).edit().putString("gx", tutte.toString()).apply();
            return cambiate;
        }
    }

    /** Ricalcola valore, rendita e grafico dei portafogli in cache. scarica = true: prima riscarica i prezzi (gettex, poi justETF);
     *  false: usa solo le quotazioni in comune più recenti dei numeri in cache (per esempio appena scaricate dall'app).
     *  true se almeno un portafoglio ha avuto prezzi nuovi. */
    static boolean refreshData(Context c) throws Exception {
        return refreshData(c, true);
    }

    static boolean refreshData(Context c, boolean scarica) throws Exception {
        android.content.SharedPreferences sp = c.getSharedPreferences(PREFS, 0);
        java.util.HashMap<String, String> letti = new java.util.HashMap<String, String>(), nuovi = new java.util.HashMap<String, String>();
        java.util.HashMap<String, Double> prezzi = new java.util.HashMap<String, Double>();
        boolean cambiato = false;
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        // prima i prezzi gettex di tutte le posizioni, in un'unica connessione
        java.util.ArrayList<String> tutti = new java.util.ArrayList<String>();
        for (String f : visibili(c)) {
            String r0 = sp.getString(chiave(f), null);
            if (r0 == null) continue;
            JSONArray p0 = new JSONObject(r0).optJSONArray("pos");
            for (int i = 0; p0 != null && i < p0.length(); i++) {
                String is0 = p0.getJSONObject(i).optString("isin", "");
                if (!is0.isEmpty()) tutti.add(is0);
            }
        }
        if (scarica) {
            Map<String, String> giorni = new HashMap<String, String>();
            Map<String, Double> scaricati = gettex(tutti, giorni);
            long ora = System.currentTimeMillis();
            JSONObject q = new JSONObject();
            for (Map.Entry<String, Double> e : scaricati.entrySet())
                q.put(e.getKey(), new JSONObject().put("p", e.getValue()).put("d", giorni.containsKey(e.getKey()) ? giorni.get(e.getKey()) : today).put("at", ora));
            salvaGx(c, q);  // anche l'app userà questi prezzi
        }
        JSONObject comune = gx(c);
        for (String f : visibili(c)) {
            String raw = sp.getString(chiave(f), null);
            if (raw == null) continue;
            letti.put(f, raw);
            JSONObject d = new JSONObject(raw);
            JSONArray pos = d.optJSONArray("pos");
            if (pos == null || pos.length() == 0) continue;
            long finora = d.optLong("at", 0), usate = 0;
            double val = 0;
            boolean any = false;
            for (int i = 0; i < pos.length(); i++) {
                JSONObject p = pos.getJSONObject(i);
                double price = p.optDouble("p", 0);
                String isin = p.optString("isin", "");
                if (!isin.isEmpty()) {
                    // la quotazione in comune (dell'app o del widget) vale se è più recente dei numeri in cache; altrimenti, scaricando, l'ultimo prezzo di justETF
                    JSONObject x = comune.optJSONObject(isin);
                    Double e = null;
                    if (x != null && x.optLong("at", 0) > finora && x.optDouble("p", 0) > 0) {
                        e = x.optDouble("p");
                        usate = Math.max(usate, x.optLong("at", 0));
                    } else if (scarica) {
                        if (!prezzi.containsKey(isin)) prezzi.put(isin, eurPrice(isin));
                        e = prezzi.get(isin);
                    }
                    if (e != null) {
                        price = e;
                        p.put("p", e);
                        any = true;
                    }
                }
                val += p.getDouble("q") * price;
            }
            if (!any) continue;
            d.put("val", Math.round(val * 100) / 100.0);
            JSONArray vs = d.optJSONArray("vs"), ds = d.optJSONArray("ds");
            if (vs != null && ds != null && vs.length() > 0 && vs.length() == ds.length()) {
                JSONArray is = d.optJSONArray("is"), ms = d.optJSONArray("ms");
                boolean conCap = is != null && is.length() == ds.length(), conMov = ms != null && ms.length() == ds.length();
                if (ds.getString(ds.length() - 1).compareTo(today) < 0) {
                    ds.put(today);
                    vs.put(val);
                    if (conCap) is.put(is.optDouble(is.length() - 1, 0));
                    if (conMov) ms.put(0);  // giorno nuovo: nessun movimento
                } else {
                    vs.put(vs.length() - 1, val);
                }
            }
            d.put("at", scarica || usate == 0 ? System.currentTimeMillis() : usate);
            nuovi.put(f, d.toString());
            cambiato = true;
        }
        if (!cambiato) return false;
        // Lo scarico dei prezzi richiede secondi: nel frattempo l'app può aver tolto portafogli (cancellati da Drive o dall'app)
        // o averne passati di nuovi. Si scrive solo dove la voce è ancora quella letta, altrimenti i portafogli vecchi tornerebbero sul widget.
        synchronized (LOCK) {
            android.content.SharedPreferences.Editor ed = sp.edit();
            for (Map.Entry<String, String> e : nuovi.entrySet()) {
                String ora = sp.getString(chiave(e.getKey()), null);
                if (ora != null && ora.equals(letti.get(e.getKey()))) ed.putString(chiave(e.getKey()), e.getValue());
            }
            ed.apply();
        }
        return true;
    }

    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager m, int id, Bundle o) {
        draw(c, m, id);
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static void refreshAll(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : m.getAppWidgetIds(new ComponentName(c, MyMoneyWidget.class))) draw(c, m, id);
    }

    static String eur(double v) {
        return NumberFormat.getCurrencyInstance(Locale.ITALY).format(v);
    }

    static String pct(double v) {
        return String.format(Locale.ITALY, "%+.2f%%", v * 100);
    }

    static final String[][] PERIODI = {{"1d", "1 giorno", "1"}, {"1w", "1 settimana", "7"}, {"1m", "1 mese", "31"}, {"3m", "3 mesi", "92"}, {"6m", "6 mesi", "183"}, {"1a", "1 anno", "365"}, {"3a", "3 anni", "1096"}, {"5a", "5 anni", "1827"}, {"ytd", "Da inizio anno", "-1"}, {"max", "Tutto lo storico", "0"}};

    static String[] periodo(Context c, int id) {
        String k = c.getSharedPreferences(PREFS, 0).getString("per_" + id, "1a");
        for (String[] p : PERIODI) if (p[0].equals(k)) return p;
        return PERIODI[5];  // 1 anno
    }

    static long giorni(String iso) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.parse(iso).getTime() / 86400000L;
    }

    static String compatto(double v, boolean fine) {
        if (Math.abs(v) >= 1000) return String.format(Locale.ITALY, fine ? "%.2fk" : "%.1fk", v / 1000);
        return String.format(Locale.ITALY, "%.0f", v);
    }

    /** Rotellina delle impostazioni: ingranaggio disegnato a mano (nessuna risorsa grafica da mantenere). */
    static Bitmap gear(int size, int col) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        float r = size / 2f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(col);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 8; i++) {
            cv.save();
            cv.rotate(i * 45f, r, r);
            cv.drawRect(r - size * 0.09f, size * 0.03f, r + size * 0.09f, size * 0.30f, p);
            cv.restore();
        }
        cv.drawCircle(r, r, size * 0.34f, p);
        Paint h = new Paint(Paint.ANTI_ALIAS_FLAG);
        h.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
        cv.drawCircle(r, r, size * 0.14f, h);
        return b;
    }

    /** Freccia circolare «aggiorna ora», disegnata a mano come la rotellina: arco sottile in senso orario con una piccola punta
     *  a «V» in alto a destra. Con {@code punto} diverso da 0 un piccolo punto al centro segnala, con discrezione, che l'ultimo
     *  aggiornamento non è riuscito. */
    static Bitmap freccia(int size, int col, int punto) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        float cx = size / 2f, r = size * 0.30f, len = size * 0.17f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(col);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, size * 0.065f));   // circa 1,2dp a 18dp: tratto sottile
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        // angoli in senso orario da ore 3: l'arco va da 30° a 310°, lascia aperto lo spicchio in alto a destra
        cv.drawArc(new android.graphics.RectF(cx - r, cx - r, cx + r, cx + r), 30f, 280f, false, p);
        double a = Math.toRadians(310);
        float px = cx + r * (float) Math.cos(a), py = cx + r * (float) Math.sin(a);
        float dx = -(float) Math.sin(a), dy = (float) Math.cos(a);   // direzione di marcia (oraria)
        float nx = (float) Math.cos(a), ny = (float) Math.sin(a);    // verso l'esterno del cerchio
        // punta a «V»: due tratti sottili che partono dalla fine dell'arco e tornano indietro aprendosi di ~40°
        float ba = len * 0.77f, la = len * 0.64f;
        Path t = new Path();
        t.moveTo(px - dx * ba + nx * la, py - dy * ba + ny * la);
        t.lineTo(px, py);
        t.lineTo(px - dx * ba - nx * la, py - dy * ba - ny * la);
        cv.drawPath(t, p);
        if (punto != 0) {
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            f.setColor(punto);
            f.setStyle(Paint.Style.FILL);
            cv.drawCircle(cx, cx, size * 0.06f, f);
        }
        return b;
    }

    static void draw(Context c, AppWidgetManager m, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_mymoney);
        Bundle o = m.getAppWidgetOptions(id);
        boolean vert = c.getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE;  // in verticale la misura giusta è l'altezza massima e la larghezza minima
        int h = o.getInt(vert ? AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110), w = o.getInt(vert ? AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH : AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250);
        if (h <= 0) h = 110;
        if (w <= 0) w = 250;
        // contenuto in base allo spazio: più basso è il widget, meno righe (nessun testo tagliato in basso)
        boolean tiny = h < 64, low = h < 100, mid = h < 140;
        int pad = tiny ? 6 : low ? 8 : 10;
        v.setViewPadding(R.id.w_col, dp(c, 14), dp(c, pad), dp(c, 14), dp(c, pad));
        v.setViewVisibility(R.id.w_row1, low ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.w_row2, tiny ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.w_row3, View.GONE);  // «Oggi» ora sta sulla riga della rendita
        v.setViewVisibility(R.id.w_roi_l, w < 280 ? View.GONE : View.VISIBLE);  // con poco spazio resta la rendita e «Oggi»
        v.setTextViewTextSize(R.id.w_value, TypedValue.COMPLEX_UNIT_SP, tiny ? 18 : low ? 22 : 24);
        boolean showChart = h >= 115;
        Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        if (open != null) {
            v.setOnClickPendingIntent(R.id.w_col, PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        v.setImageViewBitmap(R.id.w_gear, gear(dp(c, 18), ContextCompat.getColor(c, R.color.widget_sub)));
        Intent set = new Intent(c, MyMoneyWidgetSettings.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).setData(Uri.parse("mymoney://widget/" + id));
        v.setOnClickPendingIntent(R.id.w_gear, PendingIntent.getActivity(c, id, set, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // freccia circolare: un tocco aggiorna subito; mentre aggiorna gira la rotellina di attesa al suo posto
        boolean inCorso = aggInCorso(c), fallito = !inCorso && aggFallito(c);
        v.setImageViewBitmap(R.id.w_agg_btn, freccia(dp(c, 18), ContextCompat.getColor(c, R.color.widget_sub), fallito ? DOWN : 0));
        v.setContentDescription(R.id.w_agg_btn, fallito ? "Aggiorna ora (l'ultimo aggiornamento non è riuscito)" : "Aggiorna ora");
        v.setViewVisibility(R.id.w_agg_btn, inCorso ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.w_agg_wait, inCorso ? View.VISIBLE : View.GONE);
        v.setOnClickPendingIntent(R.id.w_agg_btn, azione(c, id, ACT_AGG));
        boolean molti = visibili(c).size() > 1;  // le frecce compaiono solo con più di un portafoglio
        // «Port.» e la freccia passano insieme al portafoglio successivo, in cerchio (due testi, stesso tocco)
        v.setViewVisibility(R.id.w_port, molti ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.w_next, molti ? View.VISIBLE : View.GONE);
        PendingIntent succ = azione(c, id, ACT_NEXT);
        v.setOnClickPendingIntent(R.id.w_port, succ);
        v.setOnClickPendingIntent(R.id.w_next, succ);
        // «periodo ›»: un tocco passa al periodo successivo del grafico (sempre visibile)
        String[] perc = periodo(c, id);
        v.setTextViewText(R.id.w_per, "ytd".equals(perc[0]) ? "YTD" : "max".equals(perc[0]) ? "Tutto" : perc[1]);
        PendingIntent persucc = azione(c, id, ACT_PER);
        v.setOnClickPendingIntent(R.id.w_per, persucc);
        v.setOnClickPendingIntent(R.id.w_per_next, persucc);
        v.setViewPadding(R.id.w_ctrl, 0, dp(c, Math.max(0f, pad - 7.5f)), 0, 0);  // il gruppo sta sulla stessa linea del nome del portafoglio
        String file = corrente(c, id);
        String raw = file == null ? null : c.getSharedPreferences(PREFS, 0).getString(chiave(file), null);
        try {
            JSONObject d = new JSONObject(raw);
            double val = d.getDouble("val"), cost = d.optDouble("cost", 0);
            String[] per = periodo(c, id);
            JSONArray ds = d.optJSONArray("ds"), vs = d.optJSONArray("vs");
            int n = ds == null || vs == null ? 0 : Math.min(ds.length(), vs.length());
            // Gli aggiornamenti in background modificano la serie anche ad app chiusa.
            // Usa le ultime due osservazioni reali prima di scegliere il periodo del grafico.
            // Movimenti di ogni giorno (soldi versati meno incassati, con i proventi), come la pagina: «ms» dall'app;
            // con i dati di versioni precedenti si ricavano dalla serie «is».
            JSONArray cap = d.optJSONArray("is"), mov = d.optJSONArray("ms");
            boolean conMov = mov != null && mov.length() == n, conCap = cap != null && cap.length() == n;
            double[] fl = new double[n];
            for (int i = 0; i < n; i++) fl[i] = conMov ? mov.optDouble(i, 0) : conCap ? cap.optDouble(i, 0) - (i > 0 ? cap.optDouble(i - 1, 0) : 0) : 0;
            boolean conFlussi = conMov || conCap;
            Double giorno = null;
            if (n >= 2 || (n == 1 && conFlussi)) {
                double prima = n >= 2 ? vs.getDouble(n - 2) : 0;
                double flusso = fl[n - 1];
                double base = prima + Math.max(0, flusso);
                if (base > 0) giorno = (vs.getDouble(n - 1) - prima - flusso) / base;
            }
            // la parte di serie nel periodo scelto
            int from = 0;
            if (n > 1 && !per[0].equals("max")) {
                String ultimaData = ds.getString(n - 1);
                long cut = per[0].equals("ytd") ? giorni((Integer.parseInt(ultimaData.substring(0, 4)) - 1) + "-12-31") : giorni(ultimaData) - Long.parseLong(per[2]);
                while (from < n - 2 && giorni(ds.getString(from)) < cut) from++;
            }
            String[] dd = new String[Math.max(0, n - from)];
            double[] ss = new double[dd.length];
            double[] ff = new double[dd.length];
            for (int i = 0; i < dd.length; i++) {
                dd[i] = ds.getString(from + i);
                ss[i] = vs.getDouble(from + i);
                ff[i] = fl[from + i];
            }
            // Rendimenti giornalieri concatenati con i movimenti di ogni giorno, come la pagina.
            boolean hasPer = false;
            double fattore = 1, flussiPer = 0;
            for (int i = 1; i < ss.length; i++) {
                double flusso = ff[i];
                flussiPer += flusso;
                double base = ss[i - 1] + Math.max(0, flusso);
                if (base > 0) {
                    fattore *= (ss[i] - Math.min(0, flusso)) / base;
                    hasPer = true;
                }
            }
            double perRet = fattore - 1;
            double perProfit = hasPer ? ss[ss.length - 1] - ss[0] - flussiPer : 0;
            v.setTextViewText(R.id.w_name, d.optString("name", "Portafoglio") + " · " + per[1]);
            String vt = eur(val);
            double acq = d.optDouble("acq", cost);
            // rendimento sull'investito, come la pagina: (valore − investito) ÷ investito, dove l'investito è il costo delle quote
            // che hai al prezzo medio («cost», calcolato dall'app); realizzato e proventi stimati non sono inclusi
            double investito = cost;
            boolean sullInv = acq > 0 && investito > 0;
            boolean hasRoi = sullInv || hasPer;
            double profit = sullInv ? val - investito : perProfit;
            double roi = sullInv ? profit / investito : perRet;
            if (tiny && hasRoi) {
                SpannableStringBuilder sb = new SpannableStringBuilder(vt + "  " + pct(roi));
                sb.setSpan(new ForegroundColorSpan(roi >= 0 ? UP : DOWN), vt.length() + 2, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                v.setTextViewText(R.id.w_value, sb);
            } else {
                v.setTextViewText(R.id.w_value, vt);
            }
            if (hasRoi) {
                v.setTextViewText(R.id.w_roi, pct(roi) + "  " + (profit >= 0 ? "+" : "") + eur(profit));
                v.setTextColor(R.id.w_roi, roi >= 0 ? UP : DOWN);
                v.setTextViewText(R.id.w_roi_l, sullInv ? "sull'investito" : "in " + per[1]);
            } else {
                v.setTextViewText(R.id.w_roi, "");
                v.setTextViewText(R.id.w_roi_l, "");
            }
            // a destra: rendimento nel periodo scelto (1 anno, YTD…) e, dopo, la variazione di oggi
            SpannableStringBuilder dayTxt = new SpannableStringBuilder();
            if (hasPer) {
                String lab = per[0].equals("ytd") ? "YTD" : per[0].equals("max") ? "Tutto" : per[1];
                String ps = (w < 280 ? "" : lab + " ") + pct(perRet);
                dayTxt.append(ps);
                dayTxt.setSpan(new ForegroundColorSpan(perRet >= 0 ? UP : DOWN), 0, ps.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (giorno != null) {
                double day = giorno;
                if (dayTxt.length() > 0) dayTxt.append("  ");
                int s0 = dayTxt.length();
                dayTxt.append("Oggi " + pct(day));
                dayTxt.setSpan(new ForegroundColorSpan(day >= 0 ? UP : DOWN), s0, dayTxt.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            v.setTextViewText(R.id.w_day, dayTxt);
            long at = d.optLong("at", 0);
            String agg = "";
            if (at > 0) {
                boolean oggi = new SimpleDateFormat("yyyyMMdd", Locale.ITALY).format(new Date(at)).equals(new SimpleDateFormat("yyyyMMdd", Locale.ITALY).format(new Date()));
                agg = "agg. " + new SimpleDateFormat(oggi ? "HH:mm" : "dd/MM HH:mm", Locale.ITALY).format(new Date(at));
            }
            if (inCorso) agg += (agg.isEmpty() ? "" : " · ") + "aggiorno…";
            else if (fallito) agg += (agg.isEmpty() ? "" : " · ") + "non aggiornato";
            v.setTextViewText(R.id.w_agg, agg);
            v.setViewVisibility(R.id.w_agg, tiny ? View.GONE : View.VISIBLE);
            if (showChart && ss.length >= 2) {
                float dens = c.getResources().getDisplayMetrics().density;
                int chartH = Math.round((h - 2 * pad - (low ? 0 : 16) - 32 - (tiny ? 0 : 20) - 12 - 8) * dens);
                int wpx = Math.round((w - 28) * dens);
                chartH = Math.max(Math.round(44 * dens), Math.min(Math.round(300 * dens), chartH));
                wpx = Math.max(Math.round(120 * dens), Math.min(1300, wpx));
                Bitmap chart = chart(c, dd, ss, ss[ss.length - 1] >= ss[0], wpx, chartH);
                v.setImageViewBitmap(R.id.w_chart, chart);
                v.setViewVisibility(R.id.w_chart, View.VISIBLE);
            } else {
                v.setViewVisibility(R.id.w_chart, View.GONE);
            }
        } catch (Exception e) {
            v.setTextViewText(R.id.w_name, "myMoney");
            v.setTextViewText(R.id.w_value, "Apri l'app");
            v.setTextViewText(R.id.w_roi, "");
            v.setTextViewText(R.id.w_roi_l, "");
            v.setTextViewText(R.id.w_day, "");
            v.setTextViewText(R.id.w_agg, inCorso ? "aggiorno…" : "");
            v.setViewVisibility(R.id.w_chart, View.GONE);
        }
        m.updateAppWidget(id, v);
    }

    /** Andamento del valore con assi minuscoli: valori a sinistra (massimo, metà, minimo) e mesi (o anni) in basso. */
    static Bitmap chart(Context c, String[] ds, double[] s, boolean up, int W, int H) throws Exception {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        int sub = ContextCompat.getColor(c, R.color.widget_sub);
        float ts = dp(c, 6.5f);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(ts);
        tp.setColor(sub);
        double mn = Double.MAX_VALUE, mx = -Double.MAX_VALUE;
        for (double x : s) {
            mn = Math.min(mn, x);
            mx = Math.max(mx, x);
        }
        if (mx - mn < 1e-9) mx = mn + 1;
        boolean fine = mx - mn < 600 && mx >= 1000;
        float left = tp.measureText(compatto(mx, fine) + "0") + dp(c, 3), top = ts * 0.7f, bottom = ts * 1.7f, right = dp(c, 3);
        float x0 = left, x1 = W - right, y0 = top, y1 = H - bottom;
        long t0 = giorni(ds[0]), t1 = giorni(ds[ds.length - 1]);
        if (t1 <= t0) t1 = t0 + 1;
        int col = up ? UP : DOWN;
        // linee guida e valori dell'asse y
        Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
        gp.setColor((sub & 0x00FFFFFF) | 0x33000000);
        gp.setStrokeWidth(1f);
        for (int k = 0; k < 3; k++) {
            double val = mn + (mx - mn) * k / 2.0;
            float y = (float) (y1 - (y1 - y0) * (val - mn) / (mx - mn));
            cv.drawLine(x0, y, x1, y, gp);
            String lab = compatto(val, fine);
            cv.drawText(lab, left - dp(c, 2) - tp.measureText(lab), Math.min(y + ts * 0.35f, y1 + ts * 0.35f), tp);
        }
        // asse x: giorni (periodo breve), mesi (fino a circa un anno) o anni
        long span = t1 - t0;
        java.util.ArrayList<float[]> pos = new java.util.ArrayList<float[]>();
        java.util.ArrayList<String> lab = new java.util.ArrayList<String>();
        SimpleDateFormat fm = new SimpleDateFormat(span <= 45 ? "dd/MM" : span <= 420 ? "MMM" : "yyyy", Locale.ITALY);
        fm.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        SimpleDateFormat fi = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        if (span <= 45) {
            int intervalli = (int) Math.min(3, span);
            for (int k = 0; k <= intervalli; k++) {
                long t = t0 + Math.round(span * k / (double) intervalli);
                pos.add(new float[]{(float) (x0 + (x1 - x0) * (t - t0) / (double) span)});
                lab.add(fm.format(new Date(t * 86400000L)));
            }
        } else {
            String prev = "";
            for (int i = 0; i < ds.length; i++) {
                String key = span <= 420 ? ds[i].substring(0, 7) : ds[i].substring(0, 4);
                if (key.equals(prev)) continue;
                boolean first = prev.isEmpty();
                prev = key;
                if (first && ds[i].substring(8).compareTo("12") > 0) continue; // il primo mese è già a metà: niente etichetta
                long t = giorni(ds[i]);
                pos.add(new float[]{(float) (x0 + (x1 - x0) * (t - t0) / (double) span)});
                lab.add(fm.format(new Date(t * 86400000L)));
            }
            // troppe etichette: se ne tiene una ogni tanto
            int step = Math.max(1, (int) Math.ceil(lab.size() / 7.0));
            if (step > 1) {
                java.util.ArrayList<float[]> p2 = new java.util.ArrayList<float[]>();
                java.util.ArrayList<String> l2 = new java.util.ArrayList<String>();
                for (int i = 0; i < lab.size(); i += step) {
                    p2.add(pos.get(i));
                    l2.add(lab.get(i));
                }
                pos = p2;
                lab = l2;
            }
        }
        for (int i = 0; i < lab.size(); i++) {
            float w = tp.measureText(lab.get(i)), x = Math.max(x0, Math.min(x1 - w, pos.get(i)[0] - w / 2));
            cv.drawText(lab.get(i), x, H - ts * 0.3f, tp);
        }
        // linea e area
        Path line = new Path(), fill = new Path();
        float lx = 0, ly = 0;
        for (int i = 0; i < s.length; i++) {
            float x = (float) (x0 + (x1 - x0) * (giorni(ds[i]) - t0) / (double) (t1 - t0));
            float y = (float) (y0 + (y1 - y0) * (1 - (s[i] - mn) / (mx - mn)));
            if (i == 0) {
                line.moveTo(x, y);
                fill.moveTo(x, y1);
                fill.lineTo(x, y);
            } else {
                line.lineTo(x, y);
                fill.lineTo(x, y);
            }
            lx = x;
            ly = y;
        }
        fill.lineTo(lx, y1);
        fill.close();
        Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
        fp.setStyle(Paint.Style.FILL);
        fp.setShader(new LinearGradient(0, y0, 0, y1, (col & 0x00FFFFFF) | 0x55000000, (col & 0x00FFFFFF), Shader.TileMode.CLAMP));
        cv.drawPath(fill, fp);
        Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
        lp.setStyle(Paint.Style.STROKE);
        lp.setStrokeWidth(dp(c, 1.6f));
        lp.setStrokeJoin(Paint.Join.ROUND);
        lp.setStrokeCap(Paint.Cap.ROUND);
        lp.setColor(col);
        cv.drawPath(line, lp);
        Paint dpnt = new Paint(Paint.ANTI_ALIAS_FLAG);
        dpnt.setColor(col);
        cv.drawCircle(lx, ly, dp(c, 2.5f), dpnt);
        return b;
    }
}
