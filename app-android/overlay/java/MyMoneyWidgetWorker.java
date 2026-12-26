package it.robypet73.mymoneyportafogli;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** Aggiornamento del widget in background (WorkManager): legge la cartella dei portafogli, scarica i prezzi da justETF anche con l'app chiusa e ridisegna il widget. */
public class MyMoneyWidgetWorker extends Worker {
    public MyMoneyWidgetWorker(@NonNull Context c, @NonNull WorkerParameters p) {
        super(c, p);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context c = getApplicationContext();
        boolean manuale = getInputData().getBoolean("manuale", false);  // chiesto con la freccia del widget
        boolean ok = false;
        try {
            MyMoneyCartella.aggiornaWidget(c, 8000);  // portafogli nuovi o cambiati nella cartella, anche se l'app non è stata aperta
            ok = MyMoneyWidget.refreshData(c);
            if (!manuale) MyMoneyWidget.refreshAll(c);
            return Result.success();
        } catch (Exception e) {
            // con la freccia niente nuovi tentativi: il widget dice che non è riuscito e si può ritoccare
            return manuale ? Result.success() : Result.retry();
        } finally {
            if (manuale) MyMoneyWidget.fineAggiornaOra(c, ok);
        }
    }
}
