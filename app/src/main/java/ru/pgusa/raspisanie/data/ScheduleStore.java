package ru.pgusa.raspisanie.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;

import ru.pgusa.raspisanie.model.DaySchedule;
import ru.pgusa.raspisanie.util.Bells;

public class ScheduleStore {
    private static final String PREFS = "raspisanie";
    private static final String K_JSON = "schedule_json";
    private static final String K_GROUP = "group";
    private static final String K_BELLS = "bells";
    private static final String K_CUSTOM_URL = "custom_url";
    private static final String K_ERROR = "last_error";
    private static final String K_CHECKED_AT = "checked_at";
    private static final String K_GROUPS = "known_groups";
    private static final String K_DAYS = "days_json";
    private static final String K_THEME = "theme_mode";

    private final SharedPreferences prefs;

    public ScheduleStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public DaySchedule schedule() {
        String json = prefs.getString(K_JSON, null);
        if (json == null || json.isEmpty()) return null;
        try {
            return DaySchedule.fromJson(json);
        } catch (JSONException e) {
            return null;
        }
    }

    public void saveSchedule(DaySchedule schedule, String source) {
        try {
            schedule.source = source;
            prefs.edit().putString(K_JSON, schedule.toJson().toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    public int themeMode() {
        return prefs.getInt(K_THEME, 0);
    }

    public void setThemeMode(int mode) {
        prefs.edit().putInt(K_THEME, mode).apply();
    }

    public String group() {
        return prefs.getString(K_GROUP, "");
    }

    public void setGroup(String group) {
        prefs.edit().putString(K_GROUP, group).apply();
    }

    public String bells() {
        String v = prefs.getString(K_BELLS, null);
        return v == null ? Bells.DEFAULT : v;
    }

    public void setBells(String spec) {
        prefs.edit().putString(K_BELLS, spec).apply();
    }

    public String customUrl() {
        return prefs.getString(K_CUSTOM_URL, "");
    }

    public void setCustomUrl(String url) {
        prefs.edit().putString(K_CUSTOM_URL, url == null ? "" : url.trim()).apply();
    }

    public String lastError() {
        return prefs.getString(K_ERROR, "");
    }

    public void setError(String message) {
        prefs.edit().putString(K_ERROR, message == null ? "" : message).apply();
    }

    public java.util.List<DaySchedule> days() {
        java.util.List<DaySchedule> list = new java.util.ArrayList<>();
        String json = prefs.getString(K_DAYS, null);
        if (json == null) {
            DaySchedule single = schedule();
            if (single != null) list.add(single);
            return list;
        }
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                list.add(DaySchedule.fromJson(arr.getJSONObject(i).toString()));
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    public void saveDays(java.util.List<DaySchedule> days, String source) {
        org.json.JSONArray arr = new org.json.JSONArray();
        for (DaySchedule d : days) {
            d.source = source;
            try {
                arr.put(d.toJson());
            } catch (JSONException ignored) {
            }
        }
        prefs.edit().putString(K_DAYS, arr.toString()).apply();
        if (!days.isEmpty()) {
            try {
                prefs.edit().putString(K_JSON, days.get(0).toJson().toString()).apply();
            } catch (JSONException ignored) {
            }
        }
    }

    public long checkedAt() {
        return prefs.getLong(K_CHECKED_AT, 0);
    }

    public void setCheckedAt(long value) {
        prefs.edit().putLong(K_CHECKED_AT, value).apply();
    }

    public java.util.List<String> knownGroups() {
        java.util.List<String> result = new java.util.ArrayList<>();
        String json = prefs.getString(K_GROUPS, "");
        if (json == null || json.isEmpty()) return result;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                String g = arr.optString(i, "");
                if (!g.isEmpty()) result.add(g);
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    public void rememberGroups(java.util.List<String> groups) {
        java.util.List<String> all = knownGroups();
        boolean changed = false;
        for (String g : groups) {
            if (g != null && !g.isEmpty() && !all.contains(g)) {
                all.add(g);
                changed = true;
            }
        }
        if (!changed) return;
        java.util.Collections.sort(all);
        org.json.JSONArray arr = new org.json.JSONArray();
        for (String g : all) arr.put(g);
        prefs.edit().putString(K_GROUPS, arr.toString()).apply();
    }
}
