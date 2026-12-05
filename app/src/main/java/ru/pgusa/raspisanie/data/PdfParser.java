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
    private static final Pattern LESSON_A = Pattern.compile("^(\\d[\\d,]*)\\s*п\\.?\\s*[-–—]\\s*(.*)$");
    private static final Pattern SUBGROUP = Pattern.compile("\\(\\s*(\\d)\\s*подгр[а-я.]*\\)", Pattern.CASE_INSENSITIVE);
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
            float start = -1f, prevEnd = -1f;
            for (TextPosition tp : positions) {
                String u = tp.getUnicode();
                if (u == null || u.isEmpty()) continue;
                char c = u.charAt(0);
                float x = tp.getXDirAdj(), w = tp.getWidthDirAdj();
                if (c == ' ') {
                    if (sb.length() > 0) { words.add(new W(sb.toString(), start)); sb = new StringBuilder(); }
                    prevEnd = x + w;
                    continue;
                }
                if (sb.length() > 0 && x - prevEnd > 1.2f) { words.add(new W(sb.toString(), start)); sb = new StringBuilder(); }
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

        DaySchedule schedule = new DaySchedule();
        String flat = collector.full.toString().replaceAll("\\s+", " ");
        Matcher dm = DATE.matcher(flat);
        if (dm.find()) {
            schedule.date = dm.group(3) + "-" + dm.group(2) + "-" + dm.group(1);
            schedule.day = dm.group(4);
            schedule.week = dm.group(5).trim();
        }
        LinkedHashMap<String, List<Lesson>> best = score(table) >= score(columns) ? table : columns;
        schedule.groups.putAll(best);
        splitMultiSubgroup(schedule);
        splitCommaSubgroup(schedule);
        splitInnerPairs(schedule);
        extractClock(schedule);
        return schedule;
    }

    private static void splitCommaSubgroup(DaySchedule schedule) {
        for (Map.Entry<String, List<Lesson>> entry : schedule.groups.entrySet()) {
            List<Lesson> source = entry.getValue();
            List<Lesson> result = new ArrayList<>();
            for (Lesson l : source) {
                Matcher m = Pattern.compile("^(.+?)\\s*,\\s*(.+?)\\s*\\(\\s*(\\d)\\s*подгр[а-я.]*\\)(.*)$").matcher(l.subject);
                if (!m.matches()) {
                    if (l.subgroup > 0 && l.subject.contains(",")) {
                        int comma = l.subject.indexOf(",");
                        String left = l.subject.substring(0, comma).trim();
                        String right = l.subject.substring(comma + 1).trim();
                        right = right.replaceAll("\\([^()]*\\)", " ").replaceAll("[-–—]?\\s*\\d{2,3}[А-Яа-яA-Za-z]*\\s*$", " ");
                        right = right.replaceAll("\\s+", " ").replaceAll("[\\s,;\\-–—]+$", "").trim();
                        if (!left.isEmpty() && !right.isEmpty()) {
                            Lesson a = new Lesson();
                            a.n = l.n;
                            a.subject = left;
                            a.subgroup = l.subgroup == 1 ? 2 : 1;
                            result.add(a);
                            Lesson b = new Lesson();
                            b.n = l.n;
                            b.subject = right;
                            b.subgroup = l.subgroup;
                            result.add(b);
                            continue;
                        }
                    }
                    result.add(l);
                    continue;
                }
                int mark = Integer.parseInt(m.group(3));
                Lesson first = new Lesson();
                first.n = l.n;
                first.subject = m.group(1).trim();
                first.subgroup = mark == 1 ? 2 : 1;
                result.add(first);

                Lesson second = new Lesson();
                second.n = l.n;
                second.subgroup = mark;
                second.subject = m.group(2).trim();
                String tail = m.group(4) == null ? "" : m.group(4).trim();
                String text = tail.replaceAll("^[\\)\\s,;\\-–—]+", "");
                String[] teachers = text.split(",");
                java.util.List<String> rooms = new ArrayList<>();
                Matcher rp = Pattern.compile("(\\d{2,3}\\s?[А-Яа-яA-Za-z]*)\\s*$").matcher(text.trim());
                if (rp.find()) rooms.add(rp.group(1).replaceAll("\\s+", ""));
                if (!l.room.isEmpty() && !rooms.contains(l.room)) rooms.add(l.room);
                if (teachers.length > 0) {
                    String t = teachers[0].replaceAll("[()]", " ").trim();
                    if (t.contains(".")) second.teacher = t;
                }
                if (!rooms.isEmpty()) second.room = rooms.get(rooms.size() - 1);
                result.add(second);
            }
            entry.setValue(result);
        }
    }

    private static void splitMultiSubgroup(DaySchedule schedule) {
        for (Map.Entry<String, List<Lesson>> entry : schedule.groups.entrySet()) {
            List<Lesson> source = entry.getValue();
            List<Lesson> result = new ArrayList<>();
            for (Lesson l : source) {
                List<String> marks = new ArrayList<>();
                Matcher sm = SUBGROUP.matcher(l.subject);
                while (sm.find()) marks.add(sm.group(1));
                if (marks.size() < 2) {
                    result.add(l);
                    continue;
                }
                String text = l.subject;
                java.util.List<String> teachers = new ArrayList<>();
                Matcher tp = Pattern.compile("\\(([^()]*[.][^()]*)\\)").matcher(text);
                while (tp.find()) {
                    for (String t : tp.group(1).split(",")) {
                        String name = t.trim();
                        if (!name.isEmpty()) teachers.add(name);
                    }
                }
                java.util.List<String> rooms = new ArrayList<>();
                Matcher rp = Pattern.compile("[-–—]\\s*(\\d{2,3}\\s?[А-Яа-яA-Za-z]*)\\s*$").matcher(text.trim());
                if (rp.find()) rooms.add(rp.group(1).replaceAll("\\s+", ""));
                Matcher rp2 = Pattern.compile("(\\d{2,3}\\s?[А-Яа-яA-Za-z]*)\\s*$").matcher(text.trim());
                if (rp2.find()) {
                    String last = rp2.group(1).replaceAll("\\s+", "");
                    if (!rooms.contains(last)) rooms.add(last);
                }
                if (!l.room.isEmpty() && !rooms.contains(l.room)) rooms.add(l.room);

                int previous = 0;
                int index = 0;
                Matcher m2 = SUBGROUP.matcher(text);
                while (m2.find()) {
                    Lesson part = new Lesson();
                    part.n = l.n;
                    part.subgroup = Integer.parseInt(m2.group(1));
                    String chunk = text.substring(previous, m2.start());
                    chunk = chunk.replaceAll("^[\\s,;\\-–—]+", "").replaceAll("[\\s,;\\-–—]+$", "");
                    part.subject = chunk;
                    splitDashLesson(part);
                    if (index < teachers.size()) part.teacher = teachers.get(index);
                    if (index < rooms.size()) part.room = rooms.get(index);
                    part.subject = part.subject.replaceAll("\\([^()]*\\)", " ").replaceAll("\\s+", " ").trim();
                    part.subject = part.subject.replaceAll("[\\s,;\\-–—]+$", "").trim();
                    result.add(part);
                    previous = m2.end();
                    index++;
                }
            }
            entry.setValue(result);
        }
    }

    private static void extractClock(DaySchedule schedule) {
        Pattern timeAtStart = Pattern.compile("^(\\d{1,2})[.:](\\d{2})\\s+(.+)$");
        for (Map.Entry<String, List<Lesson>> e : schedule.groups.entrySet()) {
            for (Lesson l : e.getValue()) {
                Matcher m = timeAtStart.matcher(l.subject.trim());
                if (m.matches()) {
                    String hh = m.group(1);
                    if (hh.length() == 1) hh = "0" + hh;
                    l.clock = hh + ":" + m.group(2);
                    l.subject = m.group(3).trim();
                }
            }
        }
    }

    private static void splitInnerPairs(DaySchedule schedule) {
        Pattern inner = Pattern.compile("\\s(\\d{1,2})\\s*п\\.?\\s");
        for (Map.Entry<String, List<Lesson>> e : schedule.groups.entrySet()) {
            List<Lesson> result = new ArrayList<>();
            for (Lesson l : e.getValue()) {
                String text = l.subject;
                Matcher mm = inner.matcher(text);
                if (!mm.find()) { result.add(l); continue; }
                int lastCut = 0;
                int number = l.n;
                do {
                    String chunk = text.substring(lastCut, mm.start()).trim();
                    if (!chunk.isEmpty()) {
                        Lesson part = new Lesson();
                        part.n = number;
                        part.subject = chunk;
                        splitDashLesson(part);
                        result.add(part);
                    }
                    number = Integer.parseInt(mm.group(1));
                    lastCut = mm.end();
                } while (mm.find());
                String tail = text.substring(lastCut).trim();
                if (!tail.isEmpty()) {
                    Lesson part = new Lesson();
                    part.n = number;
                    part.subject = tail;
                    splitDashLesson(part);
                    result.add(part);
                }
            }
            e.setValue(result);
        }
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
        for (W w : line) { if (sb.length() > 0) sb.append(' '); sb.append(w.t); }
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

    private static int countSubgroups(String text) {
        Matcher m = SUBGROUP.matcher(text);
        int count = 0;
        while (m.find()) count++;
        return count;
    }

    private static int firstNumber(String token) {
        String digits = token.replaceAll("[^\\d,]", "");
        if (digits.isEmpty()) return 0;
        try {
            return Integer.parseInt(digits.split(",")[0]);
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
    static void parseTable(List<List<W>> lines, LinkedHashMap<String, List<Lesson>> groups) {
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

            String pairToken = "";
            int from = 0;
            W first = line.get(0);
            if (PAIR_TOKEN.matcher(first.t).matches()) { pairToken = first.t; from = 1; }
            StringBuilder restBuilder = new StringBuilder();
            for (int i = from; i < line.size(); i++) {
                if (restBuilder.length() > 0) restBuilder.append(" ");
                restBuilder.append(line.get(i).t);
            }
            String rest = restBuilder.toString().trim();
            String rawRest = rest;
            if (rest.isEmpty()) continue;

            String room = "";
            Matcher rm = Pattern.compile("^(.*?)\\s+(\\d{2,3}\\s?[А-Яа-яA-Za-z]*)$").matcher(rest);
            if (rm.matches()) { rest = rm.group(1).trim(); room = rm.group(2).replaceAll("\\s+", ""); }

            String teacher = "";
            Matcher tm = Pattern.compile("^(.*?)\\s+([А-ЯЁ][а-яё\\-]+(?:\\s+[А-ЯЁ][а-яё\\-]+)?\\s+[А-ЯЁ]\\.\\s?[А-ЯЁ]\\.+)$").matcher(rest);
            if (tm.matches()) { rest = tm.group(1).trim(); teacher = tm.group(2).trim(); }

            boolean standalone = rest.matches("(?i).*(практика|самоподготовк|каникул|сессия|гиа).*");

            if (!pairToken.isEmpty()) {
                if (countSubgroups(rest) >= 2) {
                    java.util.List<String> roomsAll = new ArrayList<>();
                    Matcher tailM = Pattern.compile("[-–—]\\s*([^–—-]+)$").matcher(rawRest);
                    if (tailM.find()) {
                        for (String r : tailM.group(1).split(",")) {
                            String rr = r.replaceAll("[^0-9А-Яа-яA-Za-z]", "").trim();
                            if (!rr.isEmpty() && !roomsAll.contains(rr)) roomsAll.add(rr);
                        }
                    }
                    if (!room.isEmpty() && !roomsAll.contains(room)) roomsAll.add(room);
                    java.util.List<String> teachersAll = new ArrayList<>();
                    Matcher parM = Pattern.compile("\\(([^()]*[.][^()]*)\\)").matcher(rest);
                    while (parM.find()) {
                        for (String t : parM.group(1).split(",")) {
                            String name = t.replaceAll("[()]", " ").trim();
                            if (!name.isEmpty() && !teachersAll.contains(name)) teachersAll.add(name);
                        }
                    }
                    Matcher pm = Pattern.compile("^(.*?)\\(\\s*(\\d)\\s*подгр[а-я.]*\\)\\s*,?\\s*").matcher(rest);
                    int index = 0;
                    int position = 0;
                    while (pm.find(position)) {
                        Lesson part = new Lesson();
                        part.n = firstNumber(pairToken);
                        part.subgroup = Integer.parseInt(pm.group(2));
                        part.subject = pm.group(1).replaceAll("^[\\s,;\\-–—]+", "").replaceAll("[\\s,;\\-–—]+$", "").trim();
                        if (index < teachersAll.size()) part.teacher = teachersAll.get(index);
                        if (index < roomsAll.size()) part.room = roomsAll.get(index); else if (index == 1 && !room.isEmpty()) part.room = room;
                        lessons.add(part);
                        position = pm.end();
                        index++;
                    }
                    continue;
                }
                Lesson l = new Lesson(); l.n = firstNumber(pairToken); l.subject = rest; l.teacher = teacher; l.room = room; extractSubgroup(l); lessons.add(l);
                continue;
            }
            if (!teacher.isEmpty() || !room.isEmpty() || standalone) {
                Lesson l = new Lesson(); l.n = 0; l.subject = rest; l.teacher = teacher; l.room = room; extractSubgroup(l); lessons.add(l);
                continue;
            }
            if (SUBGROUP.matcher(rest).find() && !lessons.isEmpty()) {
                Lesson prev = lessons.get(lessons.size() - 1);
                Lesson l = new Lesson();
                l.n = prev.n;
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
                Lesson l = new Lesson(); l.subject = rest; lessons.add(l);
            }
        }
    }


    static void parseColumns(List<List<W>> lines, LinkedHashMap<String, List<Lesson>> groups) {
        List<String> left = new ArrayList<>(), right = new ArrayList<>();
        for (List<W> line : lines) {
            String l = cell(line, 0, 318), r = cell(line, 318, 2000);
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
            Matcher ma = LESSON_A.matcher(line);
            if (ma.matches()) {
                Lesson l = new Lesson(); l.n = firstNumber(ma.group(1)); l.subject = ma.group(2).trim(); splitDashLesson(l); lessons.add(l);
            } else if (lessons.isEmpty()) {
                Lesson l = new Lesson(); l.subject = line; splitDashLesson(l); lessons.add(l);
            } else {
                Lesson last = lessons.get(lessons.size() - 1);
                last.subject = (last.subject + " " + line).trim();
                splitDashLesson(last);
            }
        }
    }


    static String joinUnused(List<W> line) { return join(line); }
}