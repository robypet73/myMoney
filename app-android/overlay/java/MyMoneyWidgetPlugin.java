package it.robypet73.mymoneyportafogli;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Cache locale del widget: l'app (pagina) scrive qui i numeri già calcolati di ogni portafoglio, il widget legge solo da qui.
 * update: un portafoglio (quello aperto, o uno calcolato in background a ogni apertura dell'app); elenco: toglie quelli che l'app non ha più.
 */
@CapacitorPlugin(name = "MyMoneyWidget")
public class MyMoneyWidgetPlugin extends Plugin {
    /** I nomi dei file in un elenco; null se l'elenco manca o non si legge. */
    static java.util.HashSet<String> nomi(JSArray a) {
        if (a == null) return null;
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        try {
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception e) {
            return null;
        }
        return out;
    }

    @PluginMethod
    public void update(PluginCall call) {
        String data = call.getString("data");
        if (data == null) {
            call.reject("dati mancanti");
            return;
        }
        String file = call.getString("file");
        if (file == null || file.isEmpty()) file = "portafoglio";
        synchronized (MyMoneyWidget.LOCK) {
            android.content.SharedPreferences.Editor ed = getContext().getSharedPreferences(MyMoneyWidget.PREFS, 0).edit();
            ed.remove("data");  // formato delle versioni precedenti: un solo portafoglio
            ed.putString(MyMoneyWidget.chiave(file), data);
            if (call.getBoolean("ultimo", true)) ed.putString("ultimo", file);  // false: portafoglio calcolato in background, non aperto nell'app
            java.util.HashSet<String> ok = nomi(call.getArray("files"));
            if (ok != null && !ok.isEmpty())  // i portafogli eliminati o rinominati escono dal widget
                for (String f : MyMoneyWidget.portafogli(getContext())) if (!ok.contains(f) && !f.equals(file)) ed.remove(MyMoneyWidget.chiave(f));
            ed.apply();
        }
        MyMoneyWidget.scheduleWork(getContext());  // da ora il widget si aggiorna da solo ogni ora
        MyMoneyWidget.refreshAll(getContext());
        call.resolve(new JSObject());
    }

    /**
     * L'elenco dei portafogli dell'app dopo la sincronizzazione con la cartella (Google Drive): escono dal widget quelli
     * che l'app non ha più e quelli cambiati nella cartella, i cui numeri sul widget sarebbero vecchi (tornano appena li apri nell'app).
     */
    @PluginMethod
    public void elenco(PluginCall call) {
        java.util.HashSet<String> ok = nomi(call.getArray("files"));
        if (ok == null) {
            call.reject("elenco mancante");
            return;
        }
        java.util.HashSet<String> cambiati = nomi(call.getArray("cambiati"));
        boolean tolto = false;
        synchronized (MyMoneyWidget.LOCK) {
            android.content.SharedPreferences.Editor ed = getContext().getSharedPreferences(MyMoneyWidget.PREFS, 0).edit();
            for (String f : MyMoneyWidget.portafogli(getContext()))
                if (!ok.contains(f) || (cambiati != null && cambiati.contains(f))) {
                    ed.remove(MyMoneyWidget.chiave(f));
                    tolto = true;
                }
            ed.apply();
        }
        if (tolto) MyMoneyWidget.refreshAll(getContext());
        call.resolve(new JSObject());
    }
}
