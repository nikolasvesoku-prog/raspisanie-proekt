package ru.pgusa.raspisanie.util;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Короткие названия предметов, чтобы строки влезали в виджет. */
public final class SubjectShortener {

    private static final Map<String, String> KNOWN = new LinkedHashMap<>();

    static {
        KNOWN.put("физическая культура", "физ-ра");
        KNOWN.put("физическаякультура", "физ-ра");
        KNOWN.put("производственная практика", "пр. практика");
        KNOWN.put("учебная практика", "уч. практика");
        KNOWN.put("теория государства и права", "ТГП");
        KNOWN.put("административное право", "адм. право");
        KNOWN.put("конституционное право", "конст. право");
        KNOWN.put("гражданское право", "гражд. право");
        KNOWN.put("уголовное право", "угол. право");
        KNOWN.put("обществознание", "обществозн.");
        KNOWN.put("устройство автомобилей", "устр. автомобилей");
        KNOWN.put("техническое обслуживание и ремонт шасси автомобилей", "ТО и ремонт шасси");
        KNOWN.put("метрология, стандартизация и сертификация", "метрология и сертиф.");
        KNOWN.put("основы технической эксплуатации и обслуживания электрического и электромеханического оборудования",
                "эксплуатация эл. оборуд.");
        KNOWN.put("информационные системы и программирование", "ИС и программирование");
        KNOWN.put("разработка и управление программным обеспечением", "разработка ПО");
        KNOWN.put("иностранный язык", "ин. язык");
        KNOWN.put("русский язык", "рус. язык");
        KNOWN.put("техническая механика", "тех. механика");
        KNOWN.put("инженерная графика", "инж. графика");
        KNOWN.put("экономика организации", "экономика орг.");
        KNOWN.put("безопасность жизнедеятельности", "БЖД");
    }

    private SubjectShortener() {
    }

    public static String shorten(String subject) {
        return shorten(subject, 24);
    }

    public static String shorten(String subject, int maxLength) {
        if (subject == null) return "";
        String text = subject.replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) return text;

        String key = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        String known = KNOWN.get(key);
        if (known != null) return known;

        for (Map.Entry<String, String> e : KNOWN.entrySet()) {
            if (key.startsWith(e.getKey())) return e.getValue();
        }

        // убираем пояснения в скобках
        text = text.replaceAll("\\([^)]*\\)", "").replaceAll("\\s+", " ").trim();
        if (text.length() <= maxLength) return text;

        // сокращаем длинные слова и убираем лишние слова без многоточий
        String[] words = text.split(" ");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (result.length() + word.length() + 1 > maxLength) break;
            if (result.length() > 0) result.append(' ');
            result.append(word.length() > 9 ? word.substring(0, 6) + "." : word);
        }
        if (result.length() == 0) result.append(text, 0, Math.min(maxLength, text.length()));
        return result.toString();
    }
}
