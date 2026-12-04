package ru.pgusa.raspisanie.data;

import android.content.Context;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.model.Lesson;

public final class ScheduleRepository {

    public static class Result {
        public final boolean ok;
        public final String message;

        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }
    }

    private ScheduleRepository() {
    }

    public static Result refresh(Context context) {
        ScheduleStore store = new ScheduleStore(context);
        String group = store.group();
        store.setCheckedAt(System.currentTimeMillis());

        String custom = store.customUrl();
        if (!custom.isEmpty()) {
            try {
                byte[] data = Http.get(custom);
                DaySchedule s = PdfParser.parse(context, data);
                if (!s.groups.isEmpty()) {
                    store.saveSchedule(s, custom);
                    if (group.isEmpty()) store.setGroup(s.groupList().get(0));
                    store.setError("");
                    return new Result(true, "Расписание загружено: " + (s.date.isEmpty() ? "файл" : s.date));
                }
            } catch (IOException | RuntimeException e) {
                store.setError("Не удалось загрузить ссылку: " + e.getMessage());
            }
        }

        List<SiteFetcher.Doc> docs;
        try {
            docs = SiteFetcher.findDayDocuments();
        } catch (RuntimeException e) {
            store.setError("Сайт недоступен: " + e.getMessage());
            return new Result(false, "Сайт недоступен");
        }
        if (docs.isEmpty()) {
            store.setError("На сайте не найдено файлов с расписанием");
            return new Result(false, "Файлы расписания не найдены");
        }

        String today = SiteFetcher.today();
        List<SiteFetcher.Doc> upcoming = new ArrayList<>();
        List<SiteFetcher.Doc> past = new ArrayList<>();
        for (SiteFetcher.Doc d : docs) {
            if (d.date.compareTo(today) >= 0) upcoming.add(d);
            else past.add(d);
        }
        upcoming.sort((a, b) -> a.date.compareTo(b.date));
        past.sort((a, b) -> b.date.compareTo(a.date));
        List<SiteFetcher.Doc> ordered = new ArrayList<>(upcoming);
        ordered.addAll(past);

        DaySchedule fallback = null;
        String fallbackUrl = "";
        int attempts = 0;
        for (SiteFetcher.Doc doc : ordered) {
            if (attempts >= 8) break;
            attempts++;
            try {
                byte[] data = Http.get(doc.url);
                DaySchedule s = PdfParser.parse(context, data);
                if (s.groups.isEmpty()) continue;
                if (group.isEmpty() || s.groups.containsKey(group)) {
                    store.saveSchedule(s, doc.url);
                    store.rememberGroups(s.groupList());
                    if (group.isEmpty()) store.setGroup(s.groupList().get(0));
                    store.setError("");
                    return new Result(true, "Расписание " + doc.date + " загружено");
                }
                if (fallback == null) {
                    fallback = s;
                    fallbackUrl = doc.url;
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }

        if (fallback != null) {
            store.saveSchedule(fallback, fallbackUrl);
            store.rememberGroups(fallback.groupList());
            if (group.isEmpty()) store.setGroup(fallback.groupList().get(0));
            store.setError("Группа " + group + " не найдена в новых файлах — показано последнее доступное расписание");
            return new Result(true, "Группа " + group + " не найдена, показано последнее расписание");
        }

        store.setError("Не удалось разобрать расписание");
        return new Result(false, "Не удалось разобрать расписание");
    }

    public static boolean groupsMatch(DaySchedule schedule, String group) {
        return schedule != null && !group.isEmpty() && schedule.groups.containsKey(group);
    }

    public static Map<String, Integer> summary(DaySchedule schedule) {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (schedule == null) return map;
        for (Map.Entry<String, List<Lesson>> e : schedule.groups.entrySet()) {
            map.put(e.getKey(), e.getValue().size());
        }
        return map;
    }
}
