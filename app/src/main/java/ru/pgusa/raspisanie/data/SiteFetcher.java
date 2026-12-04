package ru.pgusa.raspisanie.data;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SiteFetcher {

    public static final String BASE = "https://pgusa.ru";

    public static final String[] PAGES = {
            "/students/raspisanie/raspisfiptpspo/",
            "/students/raspisanie/raspispefpspo/",
            "/students/raspisanie/raspisfitt/",
            "/students/raspisanie/raspisfpp/",
            "/students/raspisanie/raspisfeep/",
            "/students/raspisanie/raspisffij/"
    };

    private static final Pattern CARD = Pattern.compile(
            "(?is)<a class=\"document-card__link\" href=\"([^\"]+)\"></a>.*?<h4 class=\"document-card__title\">(.*?)</h4>");
    private static final Pattern DAY_FILE = Pattern.compile(
            "(?i)^\\s*расписание(?:\\s+занятий)?(?:\\s+на)?\\s+(\\d{2})\\.(\\d{2})\\.(\\d{4})");
    private static final SimpleDateFormat ISO = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    public static class Doc {
        public final String url;
        public final String title;
        public final String date;

        Doc(String url, String title, String date) {
            this.url = url;
            this.title = title;
            this.date = date;
        }
    }

    private SiteFetcher() {
    }

    public static List<Doc> findDayDocuments() {
        List<Doc> docs = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String page : PAGES) {
            try {
                String html = Http.getText(BASE + page);
                Matcher m = CARD.matcher(html);
                while (m.find()) {
                    String href = m.group(1);
                    String title = m.group(2).replaceAll("<[^>]+>", "").replaceAll("\\s+", " ").trim();
                    Matcher dm = DAY_FILE.matcher(title);
                    if (!dm.find()) continue;
                    String date = dm.group(3) + "-" + dm.group(2) + "-" + dm.group(1);
                    if (!seen.add(href)) continue;
                    docs.add(new Doc(href.startsWith("http") ? href : BASE + href, title, date));
                }
            } catch (IOException ignored) {
            }
        }
        docs.sort(new Comparator<Doc>() {
            @Override
            public int compare(Doc a, Doc b) {
                return b.date.compareTo(a.date);
            }
        });
        return docs;
    }

    public static String today() {
        return ISO.format(new Date());
    }
}
