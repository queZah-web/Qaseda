package com.fastclick.app;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A place on the screen that shows a number, and the least that number must be. */
final class Rule {
    final Rect box;
    long min;

    Rule(Rect box, long min) {
        this.box = box;
        this.min = min;
    }

    static JSONArray json(List<Rule> rules) {
        JSONArray a = new JSONArray();
        try {
            for (Rule r : rules) {
                a.put(new JSONObject().put("l", r.box.left).put("t", r.box.top)
                        .put("r", r.box.right).put("b", r.box.bottom).put("min", r.min));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only possible for non-finite numbers
        }
        return a;
    }

    static List<Rule> list(JSONArray a) {
        List<Rule> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Rect b = new Rect(o.optInt("l"), o.optInt("t"), o.optInt("r"), o.optInt("b"));
            if (!b.isEmpty()) out.add(new Rule(b, Math.max(0, o.optLong("min"))));
        }
        return out;
    }
}
