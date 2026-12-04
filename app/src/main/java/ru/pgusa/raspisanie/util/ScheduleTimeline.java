package ru.pgusa.raspisanie.util;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.model.Lesson;

public final class ScheduleTimeline {

    private static final SimpleDateFormat ISO = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    private ScheduleTimeline() {
    }

    public static String todayIso() {
        return ISO.format(new Date());
    }

    /** Какое расписание показывать сейчас: сегодняшнее, пока пары не кончились, иначе следующее. */
    public static DaySchedule active(List<DaySchedule> days, String group, List<Bells.Pair> pairs, long nowMs) {
        if (days == null || days.isEmpty()) return null;
        String today = todayIso();

        DaySchedule todayDay = null;
        DaySchedule nextDay = null;
        for (DaySchedule d : days) {
            if (today.equals(d.date)) todayDay = d;
            if (d.date.compareTo(today) > 0 && (nextDay == null || d.date.compareTo(nextDay.date) < 0)) {
                nextDay = d;
            }
        }

        if (todayDay != null) {
            boolean hasLessons = false;
            for (Lesson l : todayDay.lessons(group)) {
                if (!l.subject.isEmpty()) hasLessons = true;
            }
            if (!hasLessons) return nextDay != null ? nextDay : todayDay;
            if (!lessonsOver(todayDay, group, pairs, nowMs)) return todayDay;
            return nextDay != null ? nextDay : todayDay;
        }
        if (nextDay != null) return nextDay;

        DaySchedule latest = days.get(0);
        for (DaySchedule d : days) {
            if (d.date.compareTo(latest.date) > 0) latest = d;
        }
        return latest;
    }

    /** Разница в днях между датой расписания и сегодняшним днём. */
    public static int dayShift(DaySchedule day, long nowMs) {
        if (day == null || day.date == null || day.date.isEmpty()) return 0;
        try {
            Calendar today = Calendar.getInstance();
            today.setTimeInMillis(nowMs);
            today.set(Calendar.HOUR_OF_DAY, 0);
            today.set(Calendar.MINUTE, 0);
            today.set(Calendar.SECOND, 0);
            today.set(Calendar.MILLISECOND, 0);

            Calendar target = (Calendar) today.clone();
            String[] parts = day.date.split("-");
            target.set(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]) - 1, Integer.parseInt(parts[2]));
            long diff = target.getTimeInMillis() - today.getTimeInMillis();
            return (int) Math.round(diff / 86400000.0);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Кончились ли пары у группы в этот день. */
    public static boolean lessonsOver(DaySchedule day, String group, List<Bells.Pair> pairs, long nowMs) {
        if (day == null || pairs.isEmpty()) return false;
        int lastEnd = -1;
        for (Lesson l : day.lessons(group)) {
            if (l.n >= 1 && l.n <= pairs.size()) {
                List<Bells.Half> halves = pairs.get(l.n - 1).halves;
                int end = halves.get(halves.size() - 1).end;
                if (end > lastEnd) lastEnd = end;
            }
        }
        if (lastEnd < 0) return false;
        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(nowMs);
        int minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        return minutes >= lastEnd;
    }
    /** «Осталось 2 из 4 пар · до 15:10» для текущего дня или «Завтра 4 пары · до 15:10». */
    public static String pairsLeftText(DaySchedule day, String group, List<Bells.Pair> pairs,
                                       long nowMs, int dayShift) {
        if (day == null || pairs.isEmpty()) return "";
        java.util.TreeSet<Integer> numbers = new java.util.TreeSet<>();
        for (Lesson l : day.lessons(group)) {
            if (l.n > 0 && l.n <= pairs.size()) numbers.add(l.n);
        }
        if (numbers.isEmpty()) return "пар нет";

        int total = numbers.size();
        int lastEnd = -1;
        for (int n : numbers) {
            List<Bells.Half> halves = pairs.get(n - 1).halves;
            lastEnd = Math.max(lastEnd, halves.get(halves.size() - 1).end);
        }

        Calendar now = Calendar.getInstance();
        now.setTimeInMillis(nowMs);
        int minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);

        int left = 0;
        for (int n : numbers) {
            List<Bells.Half> halves = pairs.get(n - 1).halves;
            int end = halves.get(halves.size() - 1).end;
            if (dayShift > 0 || minutes < end) left++;
        }

        String tail = lastEnd > 0 ? " · до " + Bells.fromMinutes(lastEnd) : "";
        if (dayShift > 0) return "Завтра " + total + " " + pairsWord(total) + tail;
        if (left == 0) return "Пары закончились · было " + total + " " + pairsWord(total);
        return "Осталось " + left + " из " + total + " " + pairsWord(total) + tail;
    }

    private static String pairsWord(int n) {
        int mod10 = n % 10;
        int mod100 = n % 100;
        if (mod10 == 1 && mod100 != 11) return "пара";
        if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return "пары";
        return "пар";
    }
}