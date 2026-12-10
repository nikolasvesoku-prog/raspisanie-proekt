package ru.pgusa.raspisanie.widget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.widget.RemoteViews;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import ru.pgusa.raspisanie.R;
import ru.pgusa.raspisanie.data.ScheduleStore;
import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.model.Lesson;
import ru.pgusa.raspisanie.ui.MainActivity;
import ru.pgusa.raspisanie.util.Bells;
import ru.pgusa.raspisanie.util.SubjectShortener;
import ru.pgusa.raspisanie.util.ScheduleTimeline;

public final class WidgetUpdater {

    private static final int[] ROWS = {
            R.id.widget_row1, R.id.widget_row2, R.id.widget_row3,
            R.id.widget_row4, R.id.widget_row5, R.id.widget_row6, R.id.widget_row7
    };

    private static final String[] MONTHS = {
            "января", "февраля", "марта", "апреля", "мая", "июня",
            "июля", "августа", "сентября", "октября", "ноября", "декабря"
    };

    private WidgetUpdater() {
    }

    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName name = new ComponentName(context, ScheduleWidgetProvider.class);
        int[] ids = manager.getAppWidgetIds(name);
        if (ids == null || ids.length == 0) return;
        RemoteViews views = build(context);
        for (int id : ids) manager.updateAppWidget(id, views);
        scheduleBoundary(context);
    }

    private static long widgetKey(Lesson l) {
        if (l.clock != null && l.clock.contains(":")) {
            String[] p = l.clock.split(":");
            try { return Long.parseLong(p[0]) * 60 + Long.parseLong(p[1]); } catch (NumberFormatException ignored) { }
        }
        long[] starts = {480, 585, 710, 815, 915};
        return (l.n >= 1 && l.n <= starts.length) ? starts[l.n - 1] : 99999L;
    }

    private static String stripRoom(String text) {
        if (text == null) return "";
        String t = text;
        for (int i = 0; i < 4; i++) {
            String next = t.replaceAll("(?s)\\s*[·,;]?\\s*[-–—]?\\s*\\d{2,3}\\s?[А-Яа-яA-Za-z]*\\s*$", "").trim();
            if (next.equals(t)) break;
            t = next;
        }
        return t;
    }

    private static List<Lesson> mergeSamePairs(List<Lesson> source) {
        List<Lesson> out = new ArrayList<>();
        java.util.LinkedHashMap<Integer, List<Lesson>> byNumber = new java.util.LinkedHashMap<>();
        List<Lesson> plain = new ArrayList<>();
        for (Lesson l : source) {
            l.subject = stripRoom(l.subject);
            if (l.n <= 0) { plain.add(l); continue; }
            List<Lesson> bucket = byNumber.get(l.n);
            if (bucket == null) { bucket = new ArrayList<>(); byNumber.put(l.n, bucket); }
            bucket.add(l);
        }
        for (java.util.Map.Entry<Integer, List<Lesson>> e : byNumber.entrySet()) {
            List<Lesson> bucket = e.getValue();
            if (bucket.size() == 1) { out.add(bucket.get(0)); continue; }
            Lesson merged = new Lesson();
            merged.n = e.getKey();
            StringBuilder subject = new StringBuilder();
            for (Lesson l : bucket) {
                if (subject.length() > 0) subject.append(", ");
                if (l.subgroup > 0) subject.append("(").append(l.subgroup).append(") ");
                subject.append(l.subject);
                if (!l.room.isEmpty() && !l.subject.trim().endsWith(l.room)) subject.append(" · ").append(l.room);

            }
            merged.subject = subject.toString();
            out.add(merged);
        }
        out.addAll(plain);
        java.util.Collections.sort(out, (a, b) -> Long.compare(widgetKey(a), widgetKey(b)));
        return out;
    }

    public static RemoteViews build(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_schedule);
        ScheduleStore store = new ScheduleStore(context);
        String group = store.group();
        List<Bells.Pair> pairs = Bells.parse(store.bells());
        long now = System.currentTimeMillis();
        DaySchedule schedule = ScheduleTimeline.active(store.days(), group, pairs, now);
        int shift = ScheduleTimeline.dayShift(schedule, now);

        views.setTextViewText(R.id.widget_title, "Расписание");
        views.setTextViewText(R.id.widget_date, schedule == null ? "нет данных" : dateLabel(schedule));
        String left = ScheduleTimeline.pairsLeftText(schedule, group, pairs, now, shift);
        views.setTextViewText(R.id.widget_group, left);

        List<Lesson> lessons = schedule == null ? new ArrayList<>() : mergeSamePairs(schedule.lessons(group));
        for (int i = 0; i < ROWS.length; i++) {
            if (i < lessons.size()) {
                Lesson l = lessons.get(i);
                String time = l.n > 0 ? Bells.startTime(pairs, l.n) : l.clock;
                StringBuilder text = new StringBuilder();
                if (!time.isEmpty()) text.append(time).append("  ");
                if (l.subgroup > 0) text.append("(").append(l.subgroup).append(") ");
                boolean merged = l.subject.matches("(?s).*\\(\\d\\).*");
                text.append(merged ? l.subject : SubjectShortener.shorten(l.subject));
                if (!l.room.isEmpty() && !l.subject.trim().endsWith(l.room)) text.append(" · ").append(l.room);

                views.setTextViewText(ROWS[i], text.toString());
                float size = lessons.size() > 5 ? 8.5f : (text.length() > 30 ? 9.5f : 10f);
                views.setTextViewTextSize(ROWS[i], android.util.TypedValue.COMPLEX_UNIT_SP, size);
            } else {
                views.setTextViewText(ROWS[i], "");
            }
        }

        java.util.Set<Integer> present = new java.util.HashSet<>();
        for (Lesson l : lessons) {
            if (l.n > 0) present.add(l.n);
        }
        Bells.State state = Bells.resolve(pairs, present, now, shift);
        views.setTextViewText(R.id.widget_state, state.label);
        views.setTextColor(R.id.widget_timer, ContextCompat.getColor(context,
                state.inLesson ? R.color.colorAccentSoft : R.color.colorAccent));
        views.setTextViewText(R.id.widget_subtitle, state.subtitle);

        if (state.targetMs > 0) {
            long remaining = Math.max(0, state.targetMs - System.currentTimeMillis());
            views.setChronometerCountDown(R.id.widget_timer, true);
            views.setChronometer(R.id.widget_timer,
                    SystemClock.elapsedRealtime() + remaining, "%s", true);
        } else {
            views.setChronometerCountDown(R.id.widget_timer, false);
            views.setChronometer(R.id.widget_timer, SystemClock.elapsedRealtime(), "%s", false);
        }

        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_title, pending);
        return views;
    }

    public static String dateLabel(DaySchedule schedule) {
        try {
            String[] parts = schedule.date.split("-");
            int month = Integer.parseInt(parts[1]);
            int day = Integer.parseInt(parts[2]);
            String dow = schedule.day == null || schedule.day.isEmpty()
                    ? "" : capitalize(schedule.day) + ", ";
            return dow + day + " " + MONTHS[month - 1];
        } catch (RuntimeException e) {
            return schedule.date;
        }
    }

    private static String capitalize(String s) {
        if (s.isEmpty()) return s;
        return s.substring(0, 1).toUpperCase(new Locale("ru")) + s.substring(1);
    }

    public static void scheduleBoundary(Context context) {
        ScheduleStore store = new ScheduleStore(context);
        List<Bells.Pair> pairs = Bells.parse(store.bells());
        if (pairs.isEmpty()) return;
        long now = System.currentTimeMillis();
        DaySchedule day = ScheduleTimeline.active(store.days(), store.group(), pairs, now);
        java.util.Set<Integer> present = new java.util.HashSet<>();
        if (day != null) {
            for (Lesson l : day.lessons(store.group())) {
                if (l.n > 0) present.add(l.n);
            }
        }
        int shift = ScheduleTimeline.dayShift(day, now);
        Bells.State state = Bells.resolve(pairs, present, now, shift);
        if (state.targetMs <= 0) return;
        long trigger = state.targetMs + 5000;
        AlarmManager alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) return;
        Intent intent = new Intent(context, ScheduleWidgetProvider.class);
        intent.setAction(ScheduleWidgetProvider.ACTION_REFRESH);
        PendingIntent pending = PendingIntent.getBroadcast(context, 1, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent second = PendingIntent.getBroadcast(context, 2, intent.cloneFilter() == null ? intent : intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31 && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
            } else if (android.os.Build.VERSION.SDK_INT >= 23) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, trigger, pending);
            }
            alarmManager.set(AlarmManager.RTC_WAKEUP, trigger + 20000, second);
            PendingIntent tick = PendingIntent.getBroadcast(context, 3, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            alarmManager.setRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 60000, 60000, tick);
        } catch (SecurityException e) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, trigger, pending);
        }
    }

    public static long nextBoundary(List<Bells.Pair> pairs, long now) {
        Bells.State state = Bells.resolve(pairs, now);
        return state.targetMs;
    }

    static Calendar calendarAt(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c;
    }
}
