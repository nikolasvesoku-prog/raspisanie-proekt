package ru.pgusa.raspisanie.data;

import android.content.Context;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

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
                    store.rememberGroups(s.groupList());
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

        // все файлы одного дня объединяем: у разных факультетов разные группы
        Map<String, List<SiteFetcher.Doc>> byDate = new TreeMap<>();
        for (SiteFetcher.Doc d : docs) {
            List<SiteFetcher.Doc> list = byDate.get(d.date);
            if (list == null) {
                list = new ArrayList<>();
                byDate.put(d.date, list);
            }
            list.add(d);
        }

        String today = SiteFetcher.today();
        List<String> dates = new ArrayList<>(byDate.keySet());
        List<String> ordered = new ArrayList<>();
        for (String d : dates) {
            if (d.compareTo(today) >= 0) ordered.add(d);
        }
        for (int i = dates.size() - 1; i >= 0; i--) {
            if (dates.get(i).compareTo(today) < 0) ordered.add(dates.get(i));
        }

        List<DaySchedule> fetched = new ArrayList<>();
        String source = "";
        int datesTried = 0;
        for (String date : ordered) {
            if (datesTried >= 4 || fetched.size() >= 2) break;
            datesTried++;

            DaySchedule merged = new DaySchedule();
            merged.date = date;
            for (SiteFetcher.Doc doc : byDate.get(date)) {
                try {
                    byte[] data = Http.get(doc.url);
                    DaySchedule s = PdfParser.parse(context, data);
                    if (s.groups.isEmpty()) continue;
                    if (merged.day.isEmpty() && !s.day.isEmpty()) merged.day = s.day;
                    if (merged.week.isEmpty() && !s.week.isEmpty()) merged.week = s.week;
                    for (Map.Entry<String, List<Lesson>> e : s.groups.entrySet()) {
                        if (!merged.groups.containsKey(e.getKey())) {
                            merged.groups.put(e.getKey(), e.getValue());
                        }
                    }
                    if (source.isEmpty()) source = doc.url;
                } catch (IOException | RuntimeException ignored) {
                }
            }
            if (!merged.groups.isEmpty()) fetched.add(merged);
        }

        if (fetched.isEmpty()) {
            store.setError("Не удалось разобрать расписание");
            return new Result(false, "Не удалось разобрать расписание");
        }

        store.saveDays(fetched, source);
        List<String> allGroups = new ArrayList<>();
        for (DaySchedule d : fetched) allGroups.addAll(d.groupList());
        store.rememberGroups(allGroups);

        DaySchedule first = fetched.get(0);
        if (group.isEmpty()) {
            group = first.groupList().get(0);
            store.setGroup(group);
        }
        boolean hasGroup = false;
        for (DaySchedule d : fetched) {
            if (d.groups.containsKey(group)) hasGroup = true;
        }
        store.setError(hasGroup ? ""
                : "Группы " + group + " нет в расписании на " + first.date + " — выберите группу в списке сверху");
        return new Result(true, "Загружено дней: " + fetched.size() + ", групп: " + allGroups.size());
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
