package it.robypet73.mymoneyportafogli;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import android.util.Base64OutputStream;
import androidx.activity.result.ActivityResult;
import androidx.documentfile.provider.DocumentFile;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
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
 * Conti personali. I dati stanno nella memoria dell'app, un file per anno (conti/2026.json): entrano caricandoli dalla pagina, escono con «scarica», in Download.
 * I PDF degli estratti conto stanno nella sottocartella dell'anno, dentro la cartella dei portafogli scelta con MyMoneyFolderPlugin; lì arrivano anche le email di ING.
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

    // ---- i conti dentro l'app

    private File conti() {
        return new File(getContext().getFilesDir(), "conti");
    }

    /** Gli anni che ci sono, con il loro file. */
    private TreeMap<String, File> miei() {
        TreeMap<String, File> o = new TreeMap<>();
        File[] ff = conti().listFiles();
        if (ff != null) for (File f : ff) if (f.getName().matches("[0-9]{4}\\.json")) o.put(f.getName().substring(0, 4), f);
        return o;
    }

    private static String testo(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            copia(in, o, MAX_PDF);
            return o.toString("UTF-8");
        }
    }

    /** {anno} → {json: i conti dell'anno, se ci sono; collegata, cartella, trovata, pdf: [{nome, byte, modificato}], anni, chiave, avviso: perché la cartella non si legge}. I conti ci sono anche senza cartella. */
    @PluginMethod
    public void elenco(PluginCall call) {
        esegui(call, () -> {
            String anno = anno(call);
            JSObject o = new JSObject();
            TreeMap<String, File> miei = miei();
            TreeSet<String> trovati = new TreeSet<>(miei.keySet());  // anche gli anni che hanno solo la sottocartella dei PDF
            JSArray pdf = new JSArray();
            DocumentFile dir = null;
            o.put("collegata", false);
            try {
                DocumentFile r = radice();
                o.put("collegata", r != null);
                o.put("cartella", r == null ? null : (r.getName() == null ? "cartella" : r.getName()));
                if (r != null) {
                    for (DocumentFile f : r.listFiles()) {
                        String n = f.getName();
                        if (n == null || !n.matches("[0-9]{4}") || !f.isDirectory()) continue;
                        trovati.add(n);
                        if (n.equals(anno)) dir = f;
                    }
                }
                if (dir != null) {
                    for (DocumentFile f : dir.listFiles()) {
                        if (!pdf(f)) continue;
                        JSObject p = new JSObject();
                        p.put("nome", f.getName());
                        p.put("byte", f.length());
                        p.put("modificato", f.lastModified());
                        pdf.put(p);
                    }
                }
            } catch (RuntimeException e) {
                o.put("avviso", "Non riesco ad aprire la cartella: " + e.getMessage());
            }
            o.put("anno", anno);
            o.put("trovata", dir != null);
            o.put("anni", new JSArray(trovati));
            o.put("pdf", pdf);
            if (miei.containsKey(anno)) o.put("json", testo(miei.get(anno)));
            o.put("chiave", leggiChiave() != null);
            call.resolve(o);
        });
    }

    /** → {anni: {"2025": testo, …} di tutti gli anni nell'app, posta: testo di email-ing.json, se c'è nella cartella; avviso se la cartella non si legge}: una richiesta sola per il grafico degli anni e per le stime */
    @PluginMethod
    public void anni(PluginCall call) {
        esegui(call, () -> {
            JSObject o = new JSObject();
            JSObject risposta = new JSObject();
            for (Map.Entry<String, File> e : miei().entrySet()) o.put(e.getKey(), testo(e.getValue()));
            try {
                DocumentFile r = radice();
                DocumentFile posta = null;
                if (r != null) for (DocumentFile f : r.listFiles()) if (EMAIL.equals(f.getName()) && f.isFile()) posta = recente(posta, f);
                if (posta != null) risposta.put("posta", testo(posta.getUri()));
            } catch (IOException | RuntimeException x) {
                risposta.put("avviso", "Non riesco a leggere le email di ING: " + x.getMessage());
            }
            risposta.put("anni", o);
            call.resolve(risposta);
        });
    }

    /** {anno, testo}: riscrive l'anno nella memoria dell'app; senza testo lo toglie. */
    @PluginMethod
    public void salva(PluginCall call) {
        esegui(call, () -> {
            File f = new File(conti(), anno(call) + ".json");
            String testo = call.getString("testo");
            if (testo == null) {
                if (f.exists() && !f.delete()) throw new IOException("Non riesco a togliere " + f.getName() + ".");
                call.resolve();
                return;
            }
            if (testo.isEmpty()) throw new IOException("niente da salvare");
            if (!conti().isDirectory() && !conti().mkdirs()) throw new IOException("Non riesco a scrivere nella memoria dell'app.");
            AtomicFile a = new AtomicFile(f);  // mai un file scritto a metà
            FileOutputStream out = a.startWrite();
            try {
                out.write(testo.getBytes(StandardCharsets.UTF_8));
                a.finishWrite(out);
            } catch (IOException e) {
                a.failWrite(out);
                throw new IOException("Non riesco a scrivere " + f.getName() + ": " + e.getMessage());
            }
            call.resolve();
        });
    }

    /** {nome, testo}: salva il file in Download. Prima di Android 10 chiede dove metterlo. */
    @PluginMethod
    public void scarica(PluginCall call) {
        String nome = call.getString("nome", "");
        if (nome == null || !nome.matches("[0-9]{4}\\.json") || call.getString("testo", "").isEmpty()) {
            call.reject("niente da scaricare");
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            startActivityForResult(call, new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, nome), "scelto");
            return;
        }
        esegui(call, () -> {
            ContentResolver cr = getContext().getContentResolver();
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, nome);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) throw new IOException("Non riesco a creare il file in Download.");
            try {
                scrivi(u, call.getString("testo"));
                v.clear();
                v.put(MediaStore.MediaColumns.IS_PENDING, 0);
                cr.update(u, v, null, null);
            } catch (IOException | RuntimeException e) {
                cr.delete(u, null, null);
                throw e;
            }
            call.resolve();
        });
    }

    @ActivityCallback
    private void scelto(PluginCall call, ActivityResult r) {
        if (call == null) return;
        Uri u = r.getResultCode() == Activity.RESULT_OK && r.getData() != null ? r.getData().getData() : null;
        if (u == null) {
            call.reject("File non salvato.");
            return;
        }
        esegui(call, () -> {
            scrivi(u, call.getString("testo"));
            call.resolve();
        });
    }

    private void scrivi(Uri u, String testo) throws IOException {
        try (OutputStream out = getContext().getContentResolver().openOutputStream(u, "wt")) {
            if (out == null) throw new IOException("Non riesco a scrivere il file.");
            out.write(testo.getBytes(StandardCharsets.UTF_8));
        }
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
