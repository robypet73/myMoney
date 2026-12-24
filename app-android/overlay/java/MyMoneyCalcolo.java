package it.robypet73.mymoneyportafogli;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * I numeri del widget calcolati dal JSON del portafoglio, con lo stesso metodo della pagina (serieUtente e sintesiWidget in portafoglio.html e motore.js):
 * servono quando nella cartella arriva un portafoglio nuovo e l'app è chiusa. Alla prima apertura l'app li sostituisce con i suoi.
 * Nessuna dipendenza da Android: si prova anche sul computer.
 */
final class MyMoneyCalcolo {
    /** Storico di un titolo: prezzi di chiusura e dividendi per giorno (AAAA-MM-GG). */
    static final class Storico {
        final TreeMap<String, Double> prezzi = new TreeMap<String, Double>();
        final TreeMap<String, Double> dividendi = new TreeMap<String, Double>();
    }

    private static final class Lotto {
        String isin, data;
        boolean vendita;
        double quote, prezzo;
        int t;
    }

    private MyMoneyCalcolo() {
    }

    /** Acquisti e vendite eseguiti, in ordine di data (a pari data prima gli acquisti); le operazioni solo pianificate non contano. */
    private static List<Lotto> lotti(JSONObject def) throws JSONException {
        List<Lotto> out = new ArrayList<Lotto>();
        JSONArray tr = def.optJSONArray("transazioni");
        for (int i = 0; tr != null && i < tr.length(); i++) {
            JSONObject x = tr.getJSONObject(i);
            String pian = String.valueOf(x.opt("pianificata")).trim();
            if (pian.equalsIgnoreCase("Y") || pian.equalsIgnoreCase("true")) continue;
            Lotto l = new Lotto();
            l.isin = x.getString("isin").trim().toUpperCase(java.util.Locale.ROOT);
            l.data = x.getString("data");
            l.vendita = "vendita".equals(x.getString("tipo"));
            l.quote = x.getDouble("quote");
            l.prezzo = x.getDouble("prezzo");
            out.add(l);
        }
        Collections.sort(out, new Comparator<Lotto>() {
            @Override
            public int compare(Lotto a, Lotto b) {
                int c = a.data.compareTo(b.data);
                return c != 0 ? c : (a.vendita ? 1 : 0) - (b.vendita ? 1 : 0);
            }
        });
        return out;
    }

    /** Il giorno del primo movimento per ogni titolo: lo storico dei prezzi serve da lì. Vuoto se il portafoglio non ha acquisti eseguiti. */
    static Map<String, String> primoGiorno(JSONObject def) throws JSONException {
        Map<String, String> out = new HashMap<String, String>();
        for (Lotto l : lotti(def)) if (!out.containsKey(l.isin)) out.put(l.isin, l.data);
        return out;
    }

    private static double arr(double x) {
        return Math.round(x * 100) / 100.0;
    }

    /** I dati del widget nel formato di sintesiWidget; null se mancano gli acquisti o lo storico di un titolo. */
    static JSONObject sintesi(JSONObject def, String nome, Map<String, Storico> storici, long ora) throws JSONException {
        List<Lotto> lotti = lotti(def);
        if (lotti.isEmpty()) return null;
        TreeSet<String> giorni = new TreeSet<String>();
        for (Lotto l : lotti) {
            Storico s = storici.get(l.isin);
            if (s == null || s.prezzi.isEmpty()) return null;
            giorni.addAll(s.prezzi.keySet());
        }
        List<String> date = new ArrayList<String>(giorni);
        int n = date.size(), i0 = n;
        double acq = 0, real = 0;
        double[] inv = new double[n], mov = new double[n], val = new double[n];
        Map<String, double[]> variazioni = new HashMap<String, double[]>();
        Map<String, double[]> stato = new HashMap<String, double[]>();  // quote e costo residui
        for (Lotto l : lotti) {
            int p = Collections.binarySearch(date, l.data);
            l.t = Math.max(0, p >= 0 ? p : -p - 2);  // l'ultimo giorno di borsa non dopo il movimento
            i0 = Math.min(i0, l.t);
            double[] st = stato.get(l.isin), va = variazioni.get(l.isin);
            if (st == null) stato.put(l.isin, st = new double[2]);
            if (va == null) variazioni.put(l.isin, va = new double[n]);
            if (!l.vendita) {
                double costo = l.quote * l.prezzo;
                st[0] += l.quote;
                st[1] += costo;
                acq += costo;
                va[l.t] += l.quote;
                inv[l.t] += costo;
                mov[l.t] += costo;
            } else {
                double q = Math.min(l.quote, st[0]);
                if (q <= 0) continue;
                double costo = q * st[1] / st[0];  // una vendita riduce l'investito del costo medio delle quote vendute
                real += q * l.prezzo - costo;
                st[0] -= q;
                st[1] -= costo;
                if (st[0] < 1e-9) st[0] = st[1] = 0;
                va[l.t] -= q;
                inv[l.t] -= costo;
                mov[l.t] -= q * l.prezzo;
            }
        }
        double proventi = 0, costo = 0;
        JSONArray pos = new JSONArray();
        for (Map.Entry<String, double[]> e : variazioni.entrySet()) {
            Storico s = storici.get(e.getKey());
            for (Map.Entry<String, Double> d : s.dividendi.entrySet()) {  // accreditati sulle quote comprate prima dello stacco
                int p = Collections.binarySearch(date, d.getKey()), t = p >= 0 ? p : -p - 1;
                double q = 0;
                for (Lotto l : lotti) if (l.isin.equals(e.getKey()) && l.data.compareTo(d.getKey()) < 0) q += l.vendita ? -l.quote : l.quote;
                if (t >= n || q <= 0) continue;
                proventi += q * d.getValue();
                mov[t] -= q * d.getValue();
            }
            double quote = 0, prezzo = s.prezzi.firstEntry().getValue();
            for (int t = 0; t < n; t++) {
                Double x = s.prezzi.get(date.get(t));
                if (x != null) prezzo = x;  // nei giorni che mancano resta l'ultimo prezzo
                quote += e.getValue()[t];
                val[t] += quote * prezzo;
            }
            double[] st = stato.get(e.getKey());
            costo += st[1];
            if (st[0] > 0) pos.put(new JSONObject().put("q", st[0]).put("isin", e.getKey()).put("p", prezzo));
        }
        JSONArray ds = new JSONArray(), vs = new JSONArray(), is = new JSONArray(), ms = new JSONArray();
        double netto = 0;
        for (int t = i0; t < n; t++) {
            netto += inv[t];
            ds.put(date.get(t));
            vs.put(arr(val[t]));
            is.put(arr(netto));
            ms.put(arr(mov[t]));
        }
        return new JSONObject().put("name", nome).put("val", arr(val[n - 1])).put("cost", costo).put("acq", acq).put("real", real).put("proventi", proventi)
                .put("ds", ds).put("vs", vs).put("is", is).put("ms", ms).put("pos", pos).put("at", ora).put("v", 2);
    }
}
