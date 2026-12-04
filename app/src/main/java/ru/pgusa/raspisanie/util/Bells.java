package ru.pgusa.raspisanie.util;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public final class Bells {

    /**
     * Каждая пара — два занятия по 45 минут с перерывом 5 минут внутри пары.
     * Формат: «начало-конец,начало-конец» для пары, пары через «;».
     */
    public static final String DEFAULT =
            "08:00-08:45,08:50-09:35;" +
            "09:45-10:30,10:35-11:20;" +
            "11:50-12:35,12:40-13:25;" +
            "13:35-14:20,14:25-15:10;" +
            "15:15-16:00,16:05-16:50";

    public static class Half {
        public final int start;
        public final int end;

        Half(int start, int end) {
            this.start = start;
            this.end = end;
        }
    }

    public static class Pair {
        public final List<Half> halves = new ArrayList<>();
    }

    public static class State {
        public String label = "Нет данных";
        public String subtitle = "";
        public long targetMs;
        public int pairIndex = -1;
        public boolean inLesson;
    }

    private Bells() {
    }

    public static List<Pair> parse(String spec) {
        List<Pair> result = new ArrayList<>();
        if (spec == null) return result;
        for (String rawPair : spec.split("[;\\n]")) {
            String pairText = rawPair.trim();
            if (pairText.isEmpty()) continue;
            Pair pair = new Pair();
            for (String rawHalf : pairText.split(",")) {
                String halfText = rawHalf.trim();
                if (halfText.isEmpty()) continue;
                String[] se = halfText.split("-|–|—");
                if (se.length != 2) continue;
                int start = toMinutes(se[0].trim());
                int end = toMinutes(se[1].trim());
                if (start < 0 || end < 0 || end <= start) continue;
                pair.halves.add(new Half(start, end));
            }
            if (!pair.halves.isEmpty()) result.add(pair);
        }
        return result;
    }

    public static String specFor(List<Pair> pairs) {
        StringBuilder sb = new StringBuilder();
        for (Pair p : pairs) {
            if (sb.length() > 0) sb.append(';');
            for (int i = 0; i < p.halves.size(); i++) {
                if (i > 0) sb.append(',');
                Half h = p.halves.get(i);
                sb.append(fromMinutes(h.start)).append('-').append(fromMinutes(h.end));
            }
        }
        return sb.toString();
    }

    public static String pairLabel(Pair pair) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pair.halves.size(); i++) {
            if (i > 0) sb.append(", ");
            Half h = pair.halves.get(i);
            sb.append(fromMinutes(h.start)).append('-').append(fromMinutes(h.end));
        }
        return sb.toString();
    }

    public static int toMinutes(String hhmm) {
        String[] p = hhmm.split(":");
        if (p.length != 2) return -1;
        try {
            int h = Integer.parseInt(p[0].trim());
            int m = Integer.parseInt(p[1].trim());
            if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
            return h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static String fromMinutes(int minutes) {
        return String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60);
    }

    public static State resolve(List<Pair> pairs, long nowMs) {
        return resolve(pairs, null, nowMs);
    }

    /**
     * @param present номера пар, которые реально есть у группы сегодня (1..N).
     *                null — учитывать все пары; пустой набор — занятий нет.
     */
    public static State resolve(List<Pair> pairs, java.util.Set<Integer> present, long nowMs) {
        return resolve(pairs, present, nowMs, 0);
    }

    /**
     * @param dayShift 0 — расписание на сегодня, 1 — на завтра и т.д.
     */
    public static State resolve(List<Pair> pairs, java.util.Set<Integer> present, long nowMs, int dayShift) {
        State state = new State();
        if (pairs.isEmpty()) {
            state.label = "Звонки не настроены";
            state.subtitle = "Задайте время пар в приложении";
            state.targetMs = 0;
            return state;
        }
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(nowMs);
        int minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);

        List<Integer> selected = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) {
            if (present == null || present.contains(i + 1)) selected.add(i);
        }
        if (selected.isEmpty()) {
            state.label = "Занятий нет";
            state.subtitle = "на сегодня пар нет";
            state.targetMs = 0;
            return state;
        }

        if (dayShift > 0) {
            int firstIndex = selected.get(0);
            Calendar base = (Calendar) now.clone();
            base.add(Calendar.DAY_OF_MONTH, dayShift);
            state.pairIndex = firstIndex;
            state.inLesson = false;
            state.targetMs = atMinutes(base, pairs.get(firstIndex).halves.get(0).start);
            state.label = "До начала занятий";
            state.subtitle = (dayShift == 1 ? "завтра, " : "") + "до " + (firstIndex + 1) + " пары";
            return state;
        }

        for (int k = 0; k < selected.size(); k++) {
            int index = selected.get(k);
            Pair pair = pairs.get(index);
            for (int h = 0; h < pair.halves.size(); h++) {
                Half half = pair.halves.get(h);
                if (minutes < half.start) {
                    state.pairIndex = index;
                    state.inLesson = false;
                    state.targetMs = atMinutes(now, half.start);
                    state.label = k == 0 ? "До начала занятий" : "Перемена";
                    state.subtitle = "до " + (index + 1) + " пары";
                    return state;
                }
                if (minutes < half.end) {
                    state.pairIndex = index;
                    state.inLesson = true;
                    state.targetMs = atMinutes(now, half.end);
                    state.label = "Идёт " + (index + 1) + " пара";
                    state.subtitle = pair.halves.size() > 1
                            ? (h == 0 ? "до перерыва" : "до конца пары")
                            : "до звонка";
                    return state;
                }
            }
        }

        state.pairIndex = selected.size();
        state.inLesson = false;
        state.label = "Занятия закончились";
        state.subtitle = "до " + (selected.get(0) + 1) + " пары завтра";
        Calendar tomorrow = (Calendar) now.clone();
        tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        state.targetMs = atMinutes(tomorrow, pairs.get(selected.get(0)).halves.get(0).start);
        return state;
    }
    private static long atMinutes(Calendar base, int minutes) {
        Calendar c = (Calendar) base.clone();
        c.set(Calendar.HOUR_OF_DAY, minutes / 60);
        c.set(Calendar.MINUTE, minutes % 60);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static String formatRemaining(long targetMs, long nowMs) {
        if (targetMs <= 0) return "--";
        long diff = Math.max(0, targetMs - nowMs);
        long totalMinutes = diff / 60000L;
        long seconds = (diff / 1000L) % 60;
        if (totalMinutes >= 1) {
            if (totalMinutes >= 60) {
                return (totalMinutes / 60) + " ч " + (totalMinutes % 60) + " мин";
            }
            return totalMinutes + " мин";
        }
        return seconds + " сек";
    }

    public static String startTime(List<Pair> pairs, int pairNumber) {
        if (pairNumber < 1 || pairNumber > pairs.size()) return "";
        return fromMinutes(pairs.get(pairNumber - 1).halves.get(0).start);
    }
}
