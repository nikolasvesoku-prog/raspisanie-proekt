package ru.pgusa.raspisanie.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.pgusa.raspisanie.R;
import ru.pgusa.raspisanie.data.ScheduleRepository;
import ru.pgusa.raspisanie.data.ScheduleStore;
import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.model.Lesson;
import ru.pgusa.raspisanie.util.Bells;
import ru.pgusa.raspisanie.util.ScheduleTimeline;
import ru.pgusa.raspisanie.widget.WidgetUpdater;
import ru.pgusa.raspisanie.update.UpdateChecker;
import ru.pgusa.raspisanie.work.RefreshWorker;

public class MainActivity extends AppCompatActivity {

    private ScheduleStore store;
    private Spinner groupSpinner;
    private TextView stateLabel;
    private TextView dateLabel;
    private TextView bigTimer;
    private TextView subtitle;
    private TextView pairsLeft;
    private TextView statusLabel;
    private LinearLayout lessonsContainer;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean refreshing;
    private boolean spinnerBusy;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            renderCountdown();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ScheduleStore prefs = new ScheduleStore(this);
        int themeMode = prefs.themeMode();
        AppCompatDelegate.setDefaultNightMode(themeMode == 1 ? AppCompatDelegate.MODE_NIGHT_NO
                : themeMode == 2 ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new ScheduleStore(this);
        groupSpinner = findViewById(R.id.groupSpinner);
        stateLabel = findViewById(R.id.stateLabel);
        dateLabel = findViewById(R.id.dateLabel);
        bigTimer = findViewById(R.id.bigTimer);
        subtitle = findViewById(R.id.subtitle);
        pairsLeft = findViewById(R.id.pairsLeft);
        statusLabel = findViewById(R.id.statusLabel);
        lessonsContainer = findViewById(R.id.lessonsContainer);

        groupSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (spinnerBusy) return;
                Object item = parent.getItemAtPosition(position);
                if (item == null) return;
                String group = item.toString();
                if (!group.equals(store.group())) {
                    store.setGroup(group);
                    renderAll();
                    WidgetUpdater.updateAll(MainActivity.this);
                }
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });

        findViewById(R.id.refreshButton).setOnClickListener(v -> refreshSchedule(true));
        findViewById(R.id.logoImage).setOnLongClickListener(v -> {
            showThemeDialog();
            return true;
        });
        statusLabel.setOnLongClickListener(v -> {
            showSettings();
            return true;
        });

        renderAll();
        RefreshWorker.schedulePeriodic(this);
        refreshSchedule(false);
        checkForUpdates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private void refreshSchedule(boolean announce) {
        if (refreshing) return;
        refreshing = true;
        if (announce) Toast.makeText(this, "Обновляю расписание…", Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            ScheduleRepository.Result result = ScheduleRepository.refresh(getApplicationContext());
            runOnUiThread(() -> {
                refreshing = false;
                renderAll();
                WidgetUpdater.updateAll(MainActivity.this);
                if (announce) {
                    Toast.makeText(MainActivity.this, result.message, Toast.LENGTH_LONG).show();
                    checkForUpdates(false);
                }
            });
        });
    }

    private void checkForUpdates() {
        if (!UpdateChecker.enabled()) return;
        checkForUpdates(true);
    }

    private void checkForUpdates(boolean quiet) {
        if (!UpdateChecker.enabled()) return;
        executor.execute(() -> UpdateChecker.checkLatest((version, url) -> runOnUiThread(() -> {
            new AlertDialog.Builder(this)
                    .setTitle("Доступно обновление " + version)
                    .setMessage("Скачать и установить новую версию?")
                    .setPositiveButton("Скачать", (d, w) -> downloadUpdate(url))
                    .setNegativeButton("Позже", null)
                    .show();
        }), text -> runOnUiThread(() -> {
            if (!quiet) Toast.makeText(MainActivity.this, text, Toast.LENGTH_LONG).show();
        })));
    }

    private void downloadUpdate(String url) {
        Toast.makeText(this, "Скачиваю обновление…", Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            try {
                File apk = UpdateChecker.download(MainActivity.this, url);
                runOnUiThread(() -> startActivity(UpdateChecker.installIntent(MainActivity.this, apk)));
            } catch (IOException e) {
                runOnUiThread(() -> Toast.makeText(MainActivity.this,
                        "Не удалось скачать обновление", Toast.LENGTH_LONG).show());
            }
        });
    }

    private void renderAll() {
        List<Bells.Pair> pairs = Bells.parse(store.bells());
        List<DaySchedule> days = store.days();
        String group = store.group();
        DaySchedule schedule = ScheduleTimeline.active(days, group, pairs, System.currentTimeMillis());
        List<String> groups = new ArrayList<>(store.knownGroups());
        for (DaySchedule d : days) {
            for (String g : d.groupList()) {
                if (!groups.contains(g)) groups.add(g);
            }
        }
        Collections.sort(groups);
        if (!group.isEmpty() && !groups.contains(group)) groups.add(group);
        if (groups.isEmpty() && group.isEmpty()) groups.add("—");

        spinnerBusy = true;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, groups);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        groupSpinner.setAdapter(adapter);
        int index = groups.indexOf(group);
        if (index >= 0) groupSpinner.setSelection(index);
        spinnerBusy = false;

        int shift = ScheduleTimeline.dayShift(schedule, System.currentTimeMillis());
        dateLabel.setText(schedule == null ? "" : WidgetUpdater.dateLabel(schedule));
        renderLessons(schedule, group);
        renderCountdown();
        renderStatus(schedule, group);
    }

    private static long orderKey(Lesson l) {
        if (l.clock != null && l.clock.contains(":")) {
            String[] p = l.clock.split(":");
            try {
                return Long.parseLong(p[0]) * 60 + Long.parseLong(p[1]);
            } catch (NumberFormatException ignored) {
            }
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
            StringBuilder teacher = new StringBuilder();
            for (Lesson l : bucket) {
                if (subject.length() > 0) subject.append(", ");
                if (l.subgroup > 0) subject.append("(").append(l.subgroup).append(") ");
                subject.append(l.subject);
                if (!l.room.isEmpty() && !l.subject.trim().endsWith(l.room)) subject.append(" · ").append(l.room);

                if (!l.teacher.isEmpty()) {
                    if (teacher.length() > 0) teacher.append(", ");
                    teacher.append(l.teacher);
                }
            }
            merged.subject = subject.toString();
            merged.teacher = teacher.toString();
            out.add(merged);
        }
        List<Lesson> all = new ArrayList<>(out);
        all.addAll(plain);
        Collections.sort(all, (a, b) -> Long.compare(orderKey(a), orderKey(b)));
        return all;
    }

    private void renderLessons(DaySchedule schedule, String group) {
        lessonsContainer.removeAllViews();
        if (schedule == null) return;
        List<Lesson> lessons = mergeSamePairs(schedule.lessons(group));
        List<Bells.Pair> pairs = Bells.parse(store.bells());
        if (lessons.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("На эту дату занятий нет");
            empty.setTextColor(ContextCompat.getColor(this, R.color.colorTextTertiary));
            empty.setPadding(0, 8, 0, 8);
            lessonsContainer.addView(empty);
            return;
        }
        for (Lesson l : lessons) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, 10, 0, 10);

            TextView time = new TextView(this);
            String t = l.n > 0 ? Bells.startTime(pairs, l.n) : l.clock;
            time.setText(t.isEmpty() ? "—" : t);
            time.setTextColor(ContextCompat.getColor(this, R.color.colorTextSecondary));
            time.setTextSize(15);
            time.setWidth(dp(58));
            row.addView(time);

            LinearLayout right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView subject = new TextView(this);
            StringBuilder sb = new StringBuilder();
            if (l.subgroup > 0) sb.append("(").append(l.subgroup).append(") ");
            sb.append(l.subject);
            if (!l.room.isEmpty() && !l.subject.trim().endsWith(l.room)) sb.append(" · ").append(l.room);

            subject.setText(sb.toString());
            subject.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary));
            subject.setTextSize(16);
            right.addView(subject);

            if (!l.teacher.isEmpty()) {
                TextView teacher = new TextView(this);
                teacher.setText(l.teacher);
                teacher.setTextColor(ContextCompat.getColor(this, R.color.colorTextTertiary));
                teacher.setTextSize(13);
                right.addView(teacher);
            }

            row.addView(right);
            lessonsContainer.addView(row);
        }
    }

    private java.util.Set<Integer> presentPairs(DaySchedule schedule, String group) {
        if (schedule == null) return null;
        java.util.Set<Integer> set = new java.util.HashSet<>();
        for (Lesson l : schedule.lessons(group)) {
            if (l.n > 0) set.add(l.n);
        }
        return set;
    }

    private void renderCountdown() {
        List<Bells.Pair> pairs = Bells.parse(store.bells());
        DaySchedule day = ScheduleTimeline.active(store.days(), store.group(), pairs, System.currentTimeMillis());
        int shift = ScheduleTimeline.dayShift(day, System.currentTimeMillis());
        Bells.State state = Bells.resolve(pairs, presentPairs(day, store.group()), System.currentTimeMillis(), shift);
        stateLabel.setText(state.label);
        subtitle.setText(state.subtitle);
        bigTimer.setText(Bells.formatRemaining(state.targetMs, System.currentTimeMillis()));
        bigTimer.setTextColor(ContextCompat.getColor(this, state.inLesson ? R.color.colorAccentSoft : R.color.colorAccent));
        pairsLeft.setText(ScheduleTimeline.pairsLeftText(day, store.group(), pairs, System.currentTimeMillis(), shift));
    }

    private void renderStatus(DaySchedule schedule, String group) {
        StringBuilder sb = new StringBuilder();
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
        sb.append("Обновлено: ").append(fmt.format(new Date(store.checkedAt())));
        if (schedule != null && !schedule.date.isEmpty()) sb.append(" · расписание на ").append(schedule.date);
        if (schedule != null && !schedule.week.isEmpty()) sb.append(" · ").append(schedule.week);
        if (!group.isEmpty()) sb.append(" · группа ").append(group);
        String error = store.lastError();
        if (!error.isEmpty()) sb.append("\n").append(error);
        sb.append("\nДанные берутся с pgusa.ru автоматически");
        statusLabel.setText(sb.toString());
    }

    private void showThemeDialog() {
        String[] items = {"Как в системе", "Светлая", "Тёмная"};
        new AlertDialog.Builder(this)
                .setTitle("Тема оформления")
                .setSingleChoiceItems(items, store.themeMode(), (d, which) -> {
                    store.setThemeMode(which);
                    d.dismiss();
                    AppCompatDelegate.setDefaultNightMode(which == 1 ? AppCompatDelegate.MODE_NIGHT_NO
                            : which == 2 ? AppCompatDelegate.MODE_NIGHT_YES
                            : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                    WidgetUpdater.updateAll(MainActivity.this);
                })
                .show();
    }

    private void showSettings() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(8), pad, 0);

        TextView hint = new TextView(this);
        hint.setText("Время пар: две части пары через запятую, каждая пара — отдельной строкой.\nНапример: 08:00-08:45, 08:50-09:35");
        hint.setTextColor(0xFF8C94A3);
        root.addView(hint);

        List<Bells.Pair> pairs = Bells.parse(store.bells());
        List<EditText> fields = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) {
            EditText et = new EditText(this);
            et.setInputType(InputType.TYPE_CLASS_TEXT);
            et.setText(Bells.pairLabel(pairs.get(i)));
            root.addView(et);
            fields.add(et);
        }

        TextView urlHint = new TextView(this);
        urlHint.setText("Своя ссылка на PDF (необязательно):");
        urlHint.setTextColor(0xFF8C94A3);
        urlHint.setPadding(0, dp(12), 0, 0);
        root.addView(urlHint);

        EditText url = new EditText(this);
        url.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(store.customUrl());
        root.addView(url);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(root);

        new AlertDialog.Builder(this)
                .setTitle("Звонки и источник")
                .setView(scroll)
                .setPositiveButton("Сохранить", (d, w) -> {
                    StringBuilder spec = new StringBuilder();
                    for (EditText et : fields) {
                        if (spec.length() > 0) spec.append(';');
                        spec.append(et.getText().toString().replace(" ", ""));
                    }
                    store.setBells(spec.toString());
                    store.setCustomUrl(url.getText().toString());
                    renderAll();
                    WidgetUpdater.updateAll(this);
                    refreshSchedule(false);
                })
                .setNeutralButton("Сброс", (d, w) -> {
                    store.setBells(Bells.DEFAULT);
                    store.setCustomUrl("");
                    renderAll();
                    WidgetUpdater.updateAll(this);
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
