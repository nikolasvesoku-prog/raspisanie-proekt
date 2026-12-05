package ru.pgusa.raspisanie.data;

import android.content.Context;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.model.Lesson;

public final class PdfParser {

    private static final Pattern GROUP = Pattern.compile("^\\d{3,4}(/\\d{3,4})?$");
    private static final Pattern PAIR_TOKEN = Pattern.compile("^\\d[\\d,]*п\\.?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LESSON_DASH = Pattern.compile("^(\\d[\\d,]*)\\s*п\\.?\\s*[-–—]\\s*(.*)$");
    private static final Pattern SUBGROUP = Pattern.compile("\\((\\d)\\s*подгр[а-я]*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TEACHER_TAIL = Pattern.compile(
            "^(.*?)\\s+([А-ЯЁ][а-яё\\-]+(?:\\s+[А-ЯЁ][а-яё\\-]+)?\\s+[А-ЯЁ]\\.\\s?[А-ЯЁ]\\.)$");
    private static final Pattern ROOM_TAIL = Pattern.compile("^(.*?)\\s+(\\d{2,3}\\s?[А-Яа-яA-Za-z]*)$");
    private static final Pattern DATE = Pattern.compile(
            "(\\d{2})\\.(\\d{2})\\.(\\d{4})\\s+([А-Яа-яЁё]+)\\s*\\(([^)]+)\\)");

    private PdfParser() {
    }

    private static class W {
        final String t;
        final float x;

        W(String t, float x) {
            this.t = t;
            this.x = x;
        }
    }

    private static class Collector extends PDFTextStripper {
        final List<List<W>> lines = new ArrayList<>();
        final StringBuilder full = new StringBuilder();

        Collector() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            full.append(text).append('\n');
            List<W> words = new ArrayList<>();
            StringBuilder sb = new StringBuilder();
            float start = -1f;
            float prevEnd = -1f;
            for (TextPosition tp : positions) {
                String u = tp.getUnicode();
                if (u == null || u.isEmpty()) continue;
                char c = u.charAt(0);
                float x = tp.getXDirAdj();
                float w = tp.getWidthDirAdj();
                if (c == ' ') {
                    if (sb.length() > 0) {
                        words.add(new W(sb.toString(), start));
                        sb = new StringBuilder();
                    }
                    prevEnd = x + w;
                    continue;
                }
                if (sb.length() > 0 && x - prevEnd > 1.2f) {
                    words.add(new W(sb.toString(), start));
                    sb = new StringBuilder();
                }
                if (sb.length() == 0) start = x;
                sb.append(c);
                prevEnd = x + w;
            }
            if (sb.length() > 0) words.add(new W(sb.toString(), start));
            if (!words.isEmpty()) lines.add(words);
        }
    }

    public static DaySchedule parse(Context context, byte[] data) throws IOException {
        PDFBoxResourceLoader.init(context.getApplicationContext());
        PDDocument doc = PDDocument.load(new ByteArrayInputStream(data));
        Collector collector = new Collector();
        collector.setSortByPosition(true);
        try {
            collector.getText(doc);
        } finally {
            doc.close();
        }

        LinkedHashMap<String, List<Lesson>> table = new LinkedHashMap<>();
        parseTable(collector.lines, table);
        LinkedHashMap<String, List<Lesson>> columns = new LinkedHashMap<>();
        parseColumns(collector.lines, columns);
        LinkedHashMap<String, List<Lesson>> best = score(table) >= score(columns) ? table : columns;

        DaySchedule schedule = new DaySchedule();
        String flat = collector.full.toString().replaceAll("\\s+", " ");
        Matcher dm = DATE.matcher(flat);
        if (dm.find()) {
            schedule.date = dm.group(3) + "-" + dm.group(2) + "-" + dm.group(1);
            schedule.day = dm.group(4);
            schedule.week = dm.group(5).trim();
        }
        for (Map.Entry<String, List<Lesson>> e : best.entrySet()) {
            schedule.groups.put(e.getKey(), e.getValue());
        }
        return schedule;
    }

    private static int score(Map<String, List<Lesson>> groups) {
        int total = 0;
        for (List<Lesson> list : groups.values()) {
            for (Lesson l : list) {
                if (l.n > 0 && l.subject.length() > 2) total += 2;
                else if (!l.subject.isEmpty()) total += 1;
            }
        }
        return total;
    }

    private static String join(List<W> line) {
        StringBuilder sb = new StringBuilder();
        for (W w : line) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w.t);
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    private static String cell(List<W> line, float from, float to) {
        StringBuilder sb = new StringBuilder();
        for (W w : line) {
            if (w.x >= from && w.x < to) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(w.t);
            }
        }
        return sb.toString().trim();
    }

    private static void parseTable(List<List<W>> lines, LinkedHashMap<String, List<Lesson>> groups) {
        String group = null;
        List<Lesson> lessons = null;
        for (List<W> line : lines) {
            String whole = join(line);
            if (whole.isEmpty()) continue;
            if (whole.contains("РАСПИСАНИЕ") || whole.contains("ЗАНЯТИЙ")) continue;
            if (whole.matches("^\\d{2}\\.\\d{2}\\.\\d{4}.*")) continue;

            if (GROUP.matcher(whole).matches()) {
                group = whole;
                lessons = new ArrayList<>();
                groups.put(group, lessons);
                continue;
            }
            if (group == null) continue;

            String rest = cell(line, 145, 2000);
            if (rest.isEmpty()) continue;

            String pairToken = "";
            W first = line.get(0);
            if (first.x < 145 && PAIR_TOKEN.matcher(first.t).matches()) pairToken = first.t;

            String room = "";
            Matcher rm = ROOM_TAIL.matcher(rest);
            if (rm.matches()) {
                rest = rm.group(1).trim();
                room = rm.group(2).replaceAll("\\s+", "");
            }
            String teacher = "";
            Matcher tm = TEACHER_TAIL.matcher(rest);
            if (tm.matches()) {
                rest = tm.group(1).trim();
                teacher = tm.group(2).trim();
            }

            boolean standalone = rest.toLowerCase().matches(".*(практика|самоподготовк|каникул|сессия|гиа).*");

            if (!pairToken.isEmpty()) {
                Lesson l = new Lesson();
                l.n = firstNumber(pairToken);
                l.subject = rest;
                l.teacher = teacher;
                l.room = room;
                extractSubgroup(l);
                lessons.add(l);
                continue;
            }
            if (!teacher.isEmpty() || !room.isEmpty() || standalone) {
                Lesson l = new Lesson();
                l.n = 0;
                l.subject = rest;
                l.teacher = teacher;
                l.room = room;
                extractSubgroup(l);
                lessons.add(l);
                continue;
            }
            if (!lessons.isEmpty()) {
                Lesson last = lessons.get(lessons.size() - 1);
                last.subject = (last.subject + " " + rest).trim();
            } else {
                Lesson l = new Lesson();
                l.subject = rest;
                lessons.add(l);
            }
        }
    }

    private static void parseColumns(List<List<W>> lines, LinkedHashMap<String, List<Lesson>> groups) {
        List<String> left = new ArrayList<>();
        List<String> right = new ArrayList<>();
        for (List<W> line : lines) {
            String l = cell(line, 0, 318);
            String r = cell(line, 318, 2000);
            if (!l.isEmpty()) left.add(l);
            if (!r.isEmpty()) right.add(r);
        }
        List<String> stream = new ArrayList<>(left);
        stream.addAll(right);

        String group = null;
        List<Lesson> lessons = null;
        for (String raw : stream) {
            String line = raw.replaceAll("\\s+", " ").trim();
            if (line.isEmpty()) continue;
            if (line.contains("РАСПИСАНИЕ") || line.contains("ЗАНЯТИЙ")) continue;
            if (line.matches("^\\d{2}\\.\\d{2}\\.\\d{4}.*")) continue;

            if (GROUP.matcher(line).matches()) {
                group = line;
                lessons = new ArrayList<>();
                groups.put(group, lessons);
                continue;
            }
            if (group == null) continue;

            Matcher ma = LESSON_DASH.matcher(line);
            if (ma.matches()) {
                Lesson l = new Lesson();
                l.n = firstNumber(ma.group(1));
                l.subject = ma.group(2).trim();
                splitDashLesson(l);
                lessons.add(l);
            } else if (lessons.isEmpty()) {
                Lesson l = new Lesson();
                l.subject = line;
                splitDashLesson(l);
                lessons.add(l);
            } else {
                Lesson last = lessons.get(lessons.size() - 1);
                last.subject = (last.subject + " " + line).trim();
                splitDashLesson(last);
            }
        }
    }

    private static int firstNumber(String token) {
        String digits = token.replaceAll("[^\\d,]", "");
        if (digits.isEmpty()) return 0;
        String first = digits.split(",")[0];
        try {
            return Integer.parseInt(first);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void extractSubgroup(Lesson l) {
        Matcher sm = SUBGROUP.matcher(l.subject);
        if (sm.find()) {
            l.subgroup = Integer.parseInt(sm.group(1));
            l.subject = l.subject.replace(sm.group(0), " ").replaceAll("\\s+", " ").trim();
        }
    }

    private static void splitDashLesson(Lesson l) {
        String rest = l.subject.replaceAll("\\s+", " ").trim();
        Matcher rm = Pattern.compile("^(.*?)\\s*[-–—]\\s*(\\d{1,3}\\s?[А-Яа-яA-Za-z]{0,4})\\s*$").matcher(rest);
        if (rm.matches()) {
            rest = rm.group(1).trim();
            l.room = rm.group(2).replaceAll("\\s+", "");
        }
        extractSubgroup(l);
        rest = l.subject.replaceAll("\\s+", " ").trim();
        Matcher tm = Pattern.compile("^(.*?)\\s*\\(([^()]*)\\)\\s*$").matcher(rest);
        if (tm.matches()) {
            rest = tm.group(1).trim();
            l.teacher = tm.group(2).trim();
        }
        l.subject = rest.replaceAll("[\\s\\-–—,]+$", "").trim();
    }
}
