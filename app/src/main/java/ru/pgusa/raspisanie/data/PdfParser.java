package ru.pgusa.raspisanie.data;

import android.content.Context;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.model.Lesson;

public final class PdfParser {

    private static final float BORDER = 318f;
    private static final Pattern SUBGROUP = Pattern.compile("\\((\\d)\\s*подгр[а-я]*\\)", Pattern.CASE_INSENSITIVE);
    private static final Pattern GROUP = Pattern.compile("^\\d{3}(/\\d{3})?$");
    private static final Pattern LESSON = Pattern.compile("^(\\d)\\s*п\\.?\\s*[-–—]\\s*(.*)$");
    private static final Pattern ROOM_ONLY = Pattern.compile("^\\d{1,3}\\s?[А-Яа-яA-Za-z]{0,4}$");
    private static final Pattern DATE = Pattern.compile(
            "(\\d{2})\\.(\\d{2})\\.(\\d{4})\\s+([А-Яа-яЁё]+)\\s*\\(([^)]+)\\)");

    private PdfParser() {
    }

    private static class Word {
        String text;
        float x;

        Word(String text, float x) {
            this.text = text;
            this.x = x;
        }
    }

    private static class Collector extends PDFTextStripper {
        final List<List<Word>> lines = new ArrayList<>();
        final StringBuilder full = new StringBuilder();

        Collector() throws IOException {
            super();
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            full.append(text).append('\n');
            List<Word> words = new ArrayList<>();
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
                        words.add(new Word(sb.toString(), start));
                        sb = new StringBuilder();
                    }
                    prevEnd = x + w;
                    continue;
                }
                if (sb.length() > 0 && x - prevEnd > 1.2f) {
                    words.add(new Word(sb.toString(), start));
                    sb = new StringBuilder();
                }
                if (sb.length() == 0) start = x;
                sb.append(c);
                prevEnd = x + w;
            }
            if (sb.length() > 0) words.add(new Word(sb.toString(), start));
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

        List<String> left = new ArrayList<>();
        List<String> right = new ArrayList<>();
        for (List<Word> line : collector.lines) {
            StringBuilder lb = new StringBuilder();
            StringBuilder rb = new StringBuilder();
            for (Word w : line) {
                StringBuilder target = w.x < BORDER ? lb : rb;
                if (target.length() > 0) target.append(' ');
                target.append(w.text);
            }
            if (lb.length() > 0) left.add(lb.toString());
            if (rb.length() > 0) right.add(rb.toString());
        }

        DaySchedule schedule = new DaySchedule();
        String flat = collector.full.toString().replaceAll("\\s+", " ");
        Matcher dm = DATE.matcher(flat);
        if (dm.find()) {
            schedule.date = dm.group(3) + "-" + dm.group(2) + "-" + dm.group(1);
            schedule.day = dm.group(4);
            schedule.week = dm.group(5).trim();
        }

        parseStream(left, schedule);
        parseStream(right, schedule);
        expandSubgroups(schedule);
        return schedule;
    }

    private static void expandSubgroups(DaySchedule schedule) {
        for (java.util.Map.Entry<String, List<Lesson>> entry : schedule.groups.entrySet()) {
            List<Lesson> source = entry.getValue();
            List<Lesson> result = new ArrayList<>();
            for (Lesson l : source) {
                java.util.List<String> marks = new ArrayList<>();
                Matcher sm = SUBGROUP.matcher(l.subject);
                while (sm.find()) marks.add(sm.group(1));
                if (marks.size() < 2) {
                    result.add(l);
                    continue;
                }
                for (String mark : marks) {
                    Lesson copy = new Lesson();
                    copy.n = l.n;
                    copy.teacher = l.teacher;
                    copy.room = l.room;
                    copy.subgroup = Integer.parseInt(mark);
                    copy.subject = l.subject.replaceAll("\\(\\d\\s*подгр[а-я]*\\)", " ").replaceAll("\\s+", " ").trim();
                    result.add(copy);
                }
            }
            entry.setValue(result);
        }
    }

    private static void parseStream(List<String> lines, DaySchedule schedule) {
        String group = null;
        List<Lesson> lessons = null;
        for (String raw : lines) {
            String line = raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
            if (line.isEmpty()) continue;
            if (line.contains("РАСПИСАНИЕ") || line.contains("ЗАНЯТИЙ")) continue;
            if (line.matches("^\\d{2}\\.\\d{2}\\.\\d{4}.*")) continue;

            if (lessons != null && !lessons.isEmpty() && ROOM_ONLY.matcher(line).matches()) {
                Lesson last = lessons.get(lessons.size() - 1);
                String joined = last.subject + " " + last.teacher + " " + last.room;
                if (last.room.isEmpty() && endsWithDash(joined)) {
                    last.subject = (last.subject + " " + line).trim();
                    continue;
                }
            }

            if (GROUP.matcher(line).matches()) {
                group = line;
                lessons = schedule.groups.get(group);
                if (lessons == null) {
                    lessons = new ArrayList<>();
                    schedule.groups.put(group, lessons);
                }
                continue;
            }
            if (group == null) continue;

            Matcher lm = LESSON.matcher(line);
            if (lm.matches()) {
                Lesson l = new Lesson();
                l.n = Integer.parseInt(lm.group(1));
                l.subject = lm.group(2).trim();
                lessons.add(l);
            } else if (lessons != null && !lessons.isEmpty()) {
                Lesson last = lessons.get(lessons.size() - 1);
                last.subject = (last.subject + " " + line).trim();
            } else if (lessons != null) {
                Lesson l = new Lesson();
                l.n = 0;
                l.subject = line;
                lessons.add(l);
            }
        }

        for (List<Lesson> list : schedule.groups.values()) {
            for (Lesson l : list) splitSubject(l);
        }
    }

    private static boolean endsWithDash(String s) {
        String t = s.trim();
        return t.endsWith("-") || t.endsWith("–") || t.endsWith("—");
    }

    private static void splitSubject(Lesson l) {
        String rest = l.subject.replaceAll("\\s+", " ").trim();
        Matcher rm = Pattern.compile("^(.*?)\\s*[-–—]\\s*(\\d{1,3}\\s?[А-Яа-яA-Za-z]{0,4})\\s*$").matcher(rest);
        if (rm.matches()) {
            rest = rm.group(1).trim();
            l.room = rm.group(2).replaceAll("\\s+", "");
        }
        Matcher sm = Pattern.compile("\\((\\d)\\s*подгр\\)").matcher(rest);
        if (sm.find()) {
            l.subgroup = Integer.parseInt(sm.group(1));
            rest = rest.replace(sm.group(0), "").replaceAll("\\s+", " ").trim();
        }
        Matcher tm = Pattern.compile("^(.*?)\\s*\\(([^()]*)\\)\\s*$").matcher(rest);
        if (tm.matches()) {
            rest = tm.group(1).trim();
            l.teacher = tm.group(2).trim();
        }
        l.subject = rest;
    }
}
