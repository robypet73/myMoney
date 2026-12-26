package it.robypet73.mymoneyportafogli;

import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Base64OutputStream;
import androidx.documentfile.provider.DocumentFile;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Conti personali: estratti conto PDF nella sottocartella dell'anno, dentro la cartella dei portafogli scelta con MyMoneyFolderPlugin.
 * «2026.json» sta accanto ai PDF oppure nella cartella dei portafogli: vale il più recente, e le modifiche vanno scritte in quello.
 * La chiave di Gemini è cifrata con una chiave dell'Android Keystore e non torna mai alla pagina: la chiamata a Gemini parte da qui,
 * e il PDF viene inserito qui nella richiesta (al posto di "@PDF").
 */
@CapacitorPlugin(name = "MyMoneyConti")
public class MyMoneyContiPlugin extends Plugin {
    private static final String PREFS = "mymoney_conti";
    private static final String ALIAS = "mymoney_gemini";
    private static final String GEMINI = "https://generativelanguage.googleapis.com/v1beta/interactions";
    private static final String EMAIL = "email-ing.json";  // le email di ING raccolte da drive/mymoney_email.gs
    private static final String SEGNAPOSTO = "\"@PDF\"";
    private static final long MAX_PDF = 50L * 1024 * 1024;

    private final ExecutorService lavori = Executors.newCachedThreadPool();  // una lettura può durare minuti: non deve fermare gli altri plugin

    private interface Lavoro {
        void fai() throws Exception;
    }

    private void esegui(PluginCall call, Lavoro l) {
        lavori.execute(() -> {
            try {
                l.fai();
            } catch (OutOfMemoryError e) {
                call.reject("Il PDF è troppo grande per questo telefono.");
            } catch (Exception e) {
                call.reject(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        });
    }

    // ---- cartella

    private DocumentFile radice() {
        String t = getContext().getSharedPreferences(MyMoneyFolderPlugin.PREFS, 0).getString(MyMoneyFolderPlugin.KEY, null);
        if (t == null) return null;
        DocumentFile r = DocumentFile.fromTreeUri(getContext(), Uri.parse(t));
        return r != null && r.canRead() && r.canWrite() ? r : null;
    }

    private static String anno(PluginCall call) throws IOException {
        String a = call.getString("anno", "");
        if (a == null || !a.matches("[0-9]{4}")) throw new IOException("anno non valido");
        return a;
    }

    private static DocumentFile sottocartella(DocumentFile r, String nome) {
        for (DocumentFile f : r.listFiles()) if (f.isDirectory() && nome.equals(f.getName())) return f;
        return null;
    }

    private static DocumentFile recente(DocumentFile a, DocumentFile b) {
        return a == null || (b != null && b.lastModified() > a.lastModified()) ? b : a;
    }

    /** Il più recente «anno.json» della cartella (Google Drive ammette più file con lo stesso nome); null se non c'è. */
    private static DocumentFile json(DocumentFile[] files, String anno) {
        DocumentFile j = null;
        for (DocumentFile f : files) if ((anno + ".json").equals(f.getName()) && f.isFile()) j = recente(j, f);
        return j;
    }

    private static boolean pdf(DocumentFile f) {
        String n = f.getName();
        return n != null && f.isFile() && n.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private InputStream apri(Uri u) throws IOException {
        InputStream in = getContext().getContentResolver().openInputStream(u);
        if (in == null) throw new IOException("file non leggibile");
        return in;
    }

    private static void copia(InputStream in, OutputStream out, long massimo) throws IOException {
        byte[] b = new byte[16384];
        long tot = 0;
        int n;
        while ((n = in.read(b)) > 0) {
            tot += n;
            if (tot > massimo) throw new IOException("Il file è troppo grande (massimo 50 MB).");
            out.write(b, 0, n);
        }
    }

    private String testo(Uri u) throws IOException {
        try (InputStream in = apri(u)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            copia(in, o, MAX_PDF);
            return o.toString("UTF-8");
        }
    }

    /** {anno} → {collegata, cartella, trovata, anni, pdf: [{nome, byte, modificato}], json, jsonIn: "anno" | "radice", chiave} */
    @PluginMethod
    public void elenco(PluginCall call) {
        esegui(call, () -> {
            String anno = anno(call);
            JSObject o = new JSObject();
            TreeSet<String> trovati = new TreeSet<>();  // gli anni con una sottocartella o con il loro json
            JSArray pdf = new JSArray();
            DocumentFile r = radice();
            DocumentFile dir = null;
            DocumentFile sopra = null;
            if (r != null) {
                DocumentFile[] tutti = r.listFiles();
                sopra = json(tutti, anno);
                for (DocumentFile f : tutti) {
                    String n = f.getName();
                    if (n == null || !n.matches("[0-9]{4}(\\.json)?") || n.length() > 4 == f.isDirectory()) continue;
                    trovati.add(n.substring(0, 4));
                    if (n.equals(anno)) dir = f;
                }
            }
            DocumentFile accanto = null;
            if (dir != null) {
                DocumentFile[] suoi = dir.listFiles();
                accanto = json(suoi, anno);
                for (DocumentFile f : suoi) {
                    if (!pdf(f)) continue;
                    JSObject p = new JSObject();
                    p.put("nome", f.getName());
                    p.put("byte", f.length());
                    p.put("modificato", f.lastModified());
                    pdf.put(p);
                }
            }
            DocumentFile json = recente(accanto, sopra);
            o.put("anno", anno);
            o.put("collegata", r != null);
            o.put("cartella", r == null ? null : (r.getName() == null ? "cartella" : r.getName()));
            o.put("trovata", dir != null);
            o.put("anni", new JSArray(trovati));
            o.put("pdf", pdf);
            if (json != null) {
                o.put("json", testo(json.getUri()));
                o.put("jsonIn", json == accanto ? "anno" : "radice");
            }
            o.put("chiave", leggiChiave() != null);
            call.resolve(o);
        });
    }

    /** → {anni: {"2025": testo di 2025.json, …}, posta: testo di email-ing.json, se c'è} per tutti gli anni che ce l'hanno: un solo elenco della cartella per il grafico degli anni e per le stime */
    @PluginMethod
    public void anni(PluginCall call) {
        esegui(call, () -> {
            JSObject o = new JSObject();
            JSObject risposta = new JSObject();
            DocumentFile r = radice();
            if (r != null) {
                DocumentFile posta = null;
                TreeMap<String, DocumentFile> trovati = new TreeMap<>();
                for (DocumentFile f : r.listFiles()) {
                    String n = f.getName();
                    if (EMAIL.equals(n) && f.isFile()) posta = recente(posta, f);
                    if (n == null || !n.matches("[0-9]{4}(\\.json)?") || n.length() > 4 == f.isDirectory()) continue;
                    String a = n.substring(0, 4);
                    DocumentFile j = f.isDirectory() ? json(f.listFiles(), a) : f;
                    if (j != null) trovati.put(a, recente(trovati.get(a), j));
                }
                for (Map.Entry<String, DocumentFile> e : trovati.entrySet()) {
                    try {
                        o.put(e.getKey(), testo(e.getValue().getUri()));
                    } catch (IOException x) {
                        // un file che non si legge non ferma gli altri
                    }
                }
                try {
                    if (posta != null) risposta.put("posta", testo(posta.getUri()));
                } catch (IOException x) {
                    // senza le email restano gli estratti
                }
            }
            risposta.put("anni", o);
            call.resolve(risposta);
        });
    }

    /** {anno, testo}: riscrive «anno.json» dov'è; se non c'è lo crea accanto ai PDF, o nella cartella dei portafogli se manca quella dell'anno. */
    @PluginMethod
    public void salva(PluginCall call) {
        esegui(call, () -> {
            String anno = anno(call);
            String testo = call.getString("testo");
            if (testo == null || testo.isEmpty()) throw new IOException("niente da salvare");
            DocumentFile r = radice();
            if (r == null) throw new IOException("La cartella non è più collegata: sceglila di nuovo.");
            DocumentFile dir = sottocartella(r, anno);
            String nome = anno + ".json";
            DocumentFile f = recente(dir == null ? null : json(dir.listFiles(), anno), json(r.listFiles(), anno));
            if (f == null) f = (dir == null ? r : dir).createFile("application/json", nome);
            if (f == null) throw new IOException("Non riesco a creare " + nome + ".");
            try (OutputStream out = getContext().getContentResolver().openOutputStream(f.getUri(), "wt")) {
                if (out == null) throw new IOException("Non riesco a scrivere " + nome + ".");
                out.write(testo.getBytes(StandardCharsets.UTF_8));
            }
            call.resolve();
        });
    }

    // ---- chiave di Gemini

    private SharedPreferences pref() {
        return getContext().getSharedPreferences(PREFS, 0);
    }

    private static SecretKey segreta(boolean crea) throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey k = (SecretKey) ks.getKey(ALIAS, null);
        if (k != null || !crea) return k;
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return g.generateKey();
    }

    private String leggiChiave() {
        String iv = pref().getString("iv", null);
        String dati = pref().getString("chiave", null);
        if (iv == null || dati == null) return null;
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, segreta(false), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(dati, Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;  // per esempio dopo un ripristino su un altro telefono: va reinserita
        }
    }

    /** {chiave} la salva, {togli: true} la cancella → {chiave: c'è o no}. Non viene mai restituita. */
    @PluginMethod
    public void chiave(PluginCall call) {
        esegui(call, () -> {
            String nuova = call.getString("chiave");
            if (Boolean.TRUE.equals(call.getBoolean("togli", false))) {
                pref().edit().clear().apply();
            } else if (nuova != null) {
                nuova = nuova.trim();
                if (!nuova.matches("[\\x21-\\x7E]{20,400}")) throw new IOException("Questa non sembra una chiave Gemini: copiala per intero da Google AI Studio.");
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, segreta(true));
                byte[] d = c.doFinal(nuova.getBytes(StandardCharsets.UTF_8));
                pref().edit().putString("iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP)).putString("chiave", Base64.encodeToString(d, Base64.NO_WRAP)).apply();
            }
            JSObject o = new JSObject();
            o.put("chiave", leggiChiave() != null);
            call.resolve(o);
        });
    }

    // ---- Gemini

    /** {corpo: JSON della richiesta come testo, anno, file} → {status, corpo}. Con file, "@PDF" nel corpo diventa il contenuto del PDF. */
    @PluginMethod
    public void gemini(PluginCall call) {
        esegui(call, () -> {
            String corpo = call.getString("corpo", "");
            String file = call.getString("file");
            String chiave = leggiChiave();
            if (chiave == null) throw new IOException("Manca la chiave di Gemini.");
            Uri doc = null;
            int taglio = -1;
            if (file != null) {
                taglio = corpo.indexOf(SEGNAPOSTO);
                if (taglio < 0) throw new IOException("richiesta non valida");
                DocumentFile r = radice();
                DocumentFile dir = r == null ? null : sottocartella(r, anno(call));
                if (dir != null) for (DocumentFile f : dir.listFiles()) if (pdf(f) && file.equals(f.getName())) doc = f.getUri();
                if (doc == null) throw new IOException("Il PDF non è più nella cartella.");
            }
            HttpURLConnection c = (HttpURLConnection) new URL(GEMINI).openConnection();
            try {
                c.setRequestMethod("POST");
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(30000);
                c.setReadTimeout(600000);
                c.setDoOutput(true);
                c.setChunkedStreamingMode(65536);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("Api-Revision", "2026-05-20");
                c.setRequestProperty("x-goog-api-key", chiave);
                try (OutputStream out = c.getOutputStream()) {
                    if (doc == null) {
                        out.write(corpo.getBytes(StandardCharsets.UTF_8));
                    } else {
                        out.write(corpo.substring(0, taglio + 1).getBytes(StandardCharsets.UTF_8));
                        try (InputStream in = apri(doc)) {
                            Base64OutputStream b = new Base64OutputStream(out, Base64.NO_WRAP | Base64.NO_CLOSE);
                            copia(in, b, MAX_PDF);
                            b.close();
                        }
                        out.write(corpo.substring(taglio + SEGNAPOSTO.length() - 1).getBytes(StandardCharsets.UTF_8));
                    }
                }
                int stato = c.getResponseCode();
                ByteArrayOutputStream risposta = new ByteArrayOutputStream();
                try (InputStream in = stato >= 400 ? c.getErrorStream() : c.getInputStream()) {
                    if (in != null) copia(in, risposta, MAX_PDF);
                }
                JSObject o = new JSObject();
                o.put("status", stato);
                o.put("corpo", risposta.toString("UTF-8"));
                call.resolve(o);
            } finally {
                c.disconnect();
            }
        });
    }
}
