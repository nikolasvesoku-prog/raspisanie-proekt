package ru.pgusa.raspisanie.widget;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;

import ru.pgusa.raspisanie.data.ScheduleStore;
import ru.pgusa.raspisanie.work.RefreshWorker;

public class ScheduleWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_REFRESH = "ru.pgusa.raspisanie.WIDGET_REFRESH";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        WidgetUpdater.updateAll(context);
        ScheduleStore store = new ScheduleStore(context);
        boolean stale = System.currentTimeMillis() - store.checkedAt() > 2 * 60 * 60 * 1000L;
        if (stale) RefreshWorker.refreshNow(context);
        RefreshWorker.schedulePeriodic(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_REFRESH.equals(intent.getAction())) {
            WidgetUpdater.updateAll(context);
        }
    }

    @Override
    public void onEnabled(Context context) {
        RefreshWorker.schedulePeriodic(context);
        RefreshWorker.refreshNow(context);
    }
}
