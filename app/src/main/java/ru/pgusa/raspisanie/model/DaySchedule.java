package ru.pgusa.raspisanie.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class DaySchedule {
    public String date = "";
    public String day = "";
    public String week = "";
    public String source = "";
    public long fetchedAt;
    public final LinkedHashMap<String, List<Lesson>> groups = new LinkedHashMap<>();

    public List<String> groupList() {
        List<String> list = new ArrayList<>(groups.keySet());
        list.sort((a, b) -> a.compareToIgnoreCase(b));
        return list;
    }

    public List<Lesson> lessons(String group) {
        List<Lesson> list = groups.get(group);
        return list == null ? new ArrayList<>() : list;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("date", date);
        root.put("day", day);
        root.put("week", week);
        root.put("source", source);
        root.put("fetchedAt", fetchedAt);
        JSONObject g = new JSONObject();
        for (Map.Entry<String, List<Lesson>> e : groups.entrySet()) {
            JSONArray arr = new JSONArray();
            for (Lesson l : e.getValue()) arr.put(l.toJson());
            g.put(e.getKey(), arr);
        }
        root.put("groups", g);
        return root;
    }

    public static DaySchedule fromJson(String json) throws JSONException {
        DaySchedule d = new DaySchedule();
        JSONObject root = new JSONObject(json);
        d.date = root.optString("date");
        d.day = root.optString("day");
        d.week = root.optString("week");
        d.source = root.optString("source");
        d.fetchedAt = root.optLong("fetchedAt");
        JSONObject g = root.optJSONObject("groups");
        if (g != null) {
            java.util.Iterator<String> it = g.keys();
            while (it.hasNext()) {
                String key = it.next();
                JSONArray arr = g.optJSONArray(key);
                List<Lesson> list = new ArrayList<>();
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) list.add(Lesson.fromJson(arr.getJSONObject(i)));
                }
                d.groups.put(key, list);
            }
        }
        return d;
    }
}
