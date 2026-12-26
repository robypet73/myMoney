package it.robypet73.mymoneyportafogli;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import androidx.activity.result.ActivityResult;
import androidx.documentfile.provider.DocumentFile;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.ActivityCallback;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Cartella dei portafogli scelta con il selettore di cartelle di Android (Storage Access Framework): può stare sulla memoria del telefono
 * oppure su Google Drive (l'app Drive compare tra le posizioni del selettore). I file sono quelli di index.html: un JSON per portafoglio.
 */
@CapacitorPlugin(name = "MyMoneyFolder")
public class MyMoneyFolderPlugin extends Plugin {
    static final String PREFS = "mymoney_folder";
    static final String KEY = "tree";

    private String tree() {
        return getContext().getSharedPreferences(PREFS, 0).getString(KEY, null);
    }

    private DocumentFile root() {
        String t = tree();
        if (t == null) return null;
        DocumentFile r = DocumentFile.fromTreeUri(getContext(), Uri.parse(t));
        return r != null && r.canRead() && r.canWrite() ? r : null;
    }

    private String read(Uri u) throws IOException {
        return MyMoneyCartella.leggi(getContext(), u);
    }

    private void write(DocumentFile dir, String name, String text) throws IOException {
        if (name.indexOf('/') >= 0 || !name.endsWith(".json")) throw new IOException("nome non valido: " + name);
        DocumentFile f = dir.findFile(name);
        if (f != null) {
            if (text.equals(read(f.getUri()))) return; // invariato: non si tocca (Drive non risincronizza)
        } else {
            f = dir.createFile("application/json", name);
            if (f == null) throw new IOException("creazione non riuscita: " + name);
        }
        OutputStream out = getContext().getContentResolver().openOutputStream(f.getUri(), "wt");
        if (out == null) throw new IOException("file non scrivibile: " + name);
        try {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
    }

    @PluginMethod
    public void info(PluginCall call) {
        DocumentFile r = root();
        JSObject o = new JSObject();
        o.put("uri", r == null ? null : tree());
        o.put("label", r == null ? null : (r.getName() == null ? "cartella" : r.getName()));
        call.resolve(o);
    }

    @PluginMethod
    public void pick(PluginCall call) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        if (Boolean.TRUE.equals(call.getBoolean("drive", false)) && Build.VERSION.SDK_INT >= 26) {
            try { // suggerimento: il selettore si apre su Google Drive (se non c'è, si apre dove vuole)
                i.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri("com.google.android.apps.docs.storage", "root"));
            } catch (Exception e) {
                // ignorato
            }
        }
        startActivityForResult(call, i, "pickResult");
    }

    @ActivityCallback
    private void pickResult(PluginCall call, ActivityResult result) {
        if (call == null) return;
        if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null || result.getData().getData() == null) {
            call.resolve(new JSObject()); // annullato
            return;
        }
        Uri u = result.getData().getData();
        getContext().getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        getContext().getSharedPreferences(PREFS, 0).edit().putString(KEY, u.toString()).apply();
        info(call);
    }

    @PluginMethod
    public void forget(PluginCall call) {
        getContext().getSharedPreferences(PREFS, 0).edit().remove(KEY).apply();
        call.resolve();
    }

    /**
     * I portafogli della cartella: [{name, firma, mtime, text}]. noti = {nome: firma} dei file che l'app ha già letto: quelli non cambiati tornano senza testo,
     * così con Google Drive si scarica solo ciò che è nuovo. completo = false: l'elenco era ancora in caricamento, un file che manca può essere solo in ritardo.
     * Lavora in un filo a parte: l'attesa di Google Drive non ferma le altre chiamate dell'app.
     */
    @PluginMethod
    public void list(final PluginCall call) {
        if (root() == null) {
            call.reject("cartella non collegata");
            return;
        }
        final JSObject noti = call.getObject("noti", new JSObject());
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.util.concurrent.ExecutorService fili = java.util.concurrent.Executors.newFixedThreadPool(4);
                try {
                    MyMoneyCartella.Elenco el = MyMoneyCartella.elenca(getContext(), MyMoneyCartella.albero(getContext()), 12000);
                    java.util.LinkedHashMap<MyMoneyCartella.Voce, java.util.concurrent.Future<String>> testi = new java.util.LinkedHashMap<MyMoneyCartella.Voce, java.util.concurrent.Future<String>>();
                    for (final MyMoneyCartella.Voce v : el.file.values()) {
                        boolean nota = !v.firma().isEmpty() && v.firma().equals(noti.optString(v.nome, ""));
                        testi.put(v, nota ? null : fili.submit(new java.util.concurrent.Callable<String>() {
                            @Override
                            public String call() throws IOException {
                                return read(v.uri);
                            }
                        }));
                    }
                    JSArray files = new JSArray();
                    for (java.util.Map.Entry<MyMoneyCartella.Voce, java.util.concurrent.Future<String>> e : testi.entrySet()) {
                        MyMoneyCartella.Voce v = e.getKey();
                        JSObject o = new JSObject();
                        o.put("name", v.nome);
                        o.put("firma", v.firma());
                        o.put("mtime", v.data);
                        try {
                            if (e.getValue() != null) o.put("text", e.getValue().get(30, java.util.concurrent.TimeUnit.SECONDS));
                        } catch (Exception x) {
                            // non leggibile ora: il file c'è, ma il testo arriverà alla prossima lettura
                        }
                        files.put(o);
                    }
                    JSObject res = new JSObject();
                    res.put("files", files);
                    res.put("completo", el.completo);
                    call.resolve(res);
                } catch (Exception e) {
                    call.reject(String.valueOf(e.getMessage()));
                } finally {
                    fili.shutdownNow();
                }
            }
        }).start();
    }

    /** write: [{name, text}] solo se cambia; trash: [name] in «_eliminati»; remove: [name] (portafogli rinominati). */
    @PluginMethod
    public void apply(PluginCall call) {
        DocumentFile r = root();
        if (r == null) {
            call.reject("cartella non collegata");
            return;
        }
        try {
            JSArray w = call.getArray("write");
            if (w != null) {
                for (int i = 0; i < w.length(); i++) {
                    JSONObject o = w.getJSONObject(i);
                    write(r, o.getString("name"), o.getString("text"));
                }
            }
            JSArray t = call.getArray("trash");
            if (t != null) {
                for (int i = 0; i < t.length(); i++) {
                    String n = t.getString(i);
                    DocumentFile f = r.findFile(n);
                    if (f == null) continue;
                    DocumentFile dir = r.findFile("_eliminati");
                    if (dir == null) dir = r.createDirectory("_eliminati");
                    if (dir == null) throw new IOException("cartella _eliminati non creata");
                    String nm = n;
                    if (dir.findFile(nm) != null) nm = n.substring(0, n.length() - 5) + " (" + System.currentTimeMillis() + ").json";
                    write(dir, nm, read(f.getUri()));
                    f.delete();
                }
            }
            JSArray d = call.getArray("remove");
            if (d != null) {
                for (int i = 0; i < d.length(); i++) {
                    DocumentFile f = r.findFile(d.getString(i));
                    if (f != null) f.delete();
                }
            }
            call.resolve();
        } catch (Exception e) {
            call.reject(String.valueOf(e.getMessage()));
        }
    }
}
