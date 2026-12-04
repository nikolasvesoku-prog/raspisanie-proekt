package ru.pgusa.raspisanie.model;

import org.json.JSONException;
import org.json.JSONObject;

public class Lesson {
    public int n;
    public String subject = "";
    public String teacher = "";
    public String room = "";
    public int subgroup;

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("n", n);
        o.put("subject", subject);
        o.put("teacher", teacher);
        o.put("room", room);
        o.put("subgroup", subgroup);
        return o;
    }

    public static Lesson fromJson(JSONObject o) {
        Lesson l = new Lesson();
        l.n = o.optInt("n");
        l.subject = o.optString("subject");
        l.teacher = o.optString("teacher");
        l.room = o.optString("room");
        l.subgroup = o.optInt("subgroup");
        return l;
    }

    public String title() {
        return subject;
    }
}
