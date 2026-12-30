package com.fastclick.app;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Click sequences saved by name, one JSON file each. */
final class Profiles {
    static final class Profile {
        final File file;
        final String name;
        private final JSONObject data;

        Profile(File file, JSONObject data) {
            this.file = file;
            this.data = data;
            name = data.optString("name", file.getName());
        }

        int buttons() {
            return steps(data.optJSONArray("steps")).size();
        }

        int numbers() {
            return data.optBoolean("numbers") ? Rule.list(data.optJSONArray("rules")).size() : 0;
        }

        int rounds() {
            return data.optInt("rounds");
        }
    }

    static List<Profile> all(Context c) {
        List<Profile> out = new ArrayList<>();
        File[] files = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return out;
        for (File f : files) {
            try {
                out.add(new Profile(f, new JSONObject(
                        new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8))));
            } catch (IOException | JSONException e) {
                // An unreadable file is left alone and simply not listed.
            }
        }
        out.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    static Profile named(Context c, String name) {
        for (Profile p : all(c)) if (p.name.equals(name)) return p;
        return null;
    }

    /** Saves the current buttons and settings, replacing a file with the same name. */
    static void save(Context c, String name) throws IOException {
        Prefs prefs = new Prefs(c);
        Profile old = named(c, name);
        File f = old != null ? old.file : new File(dir(c), System.currentTimeMillis() + ".json");
        try {
            String text = new JSONObject()
                    .put("name", name)
                    .put("interval", prefs.interval())
                    .put("limit", prefs.limit())
                    .put("rounds", prefs.rounds())
                    .put("steps", json(prefs.steps()))
                    .put("numbers", prefs.mode() == Prefs.NUMBERS)
                    .put("anyNumber", prefs.anyNumber())
                    .put("readTime", prefs.readTime())
                    .put("rules", Rule.json(prefs.rules()))
                    .put("search", json(prefs.search())).toString();
            // Write aside first, so a failure never damages the saved file.
            File tmp = new File(dir(c), "new.tmp");
            Files.write(tmp.toPath(), text.getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (JSONException e) {
            throw new IOException(e);
        }
        prefs.profile(name);
    }

    /** Makes a saved file the current sequence. */
    static void use(Context c, Profile p) {
        Prefs prefs = new Prefs(c);
        prefs.interval(clamp(p.data.optInt("interval", 50), Prefs.MIN_INTERVAL, Prefs.MAX_INTERVAL));
        prefs.limit(Math.max(0, p.data.optInt("limit")));
        prefs.rounds(Math.max(0, p.data.optInt("rounds")));
        prefs.steps(steps(p.data.optJSONArray("steps")));
        boolean numbers = p.data.optBoolean("numbers");
        prefs.mode(numbers ? Prefs.NUMBERS : Prefs.POINTS);
        if (numbers) {
            prefs.anyNumber(p.data.optBoolean("anyNumber"));
            prefs.readTime(clamp(p.data.optInt("readTime", 3000), 0, Step.MAX_INTERVAL));
            prefs.rules(Rule.list(p.data.optJSONArray("rules")));
            prefs.search(steps(p.data.optJSONArray("search")));
        }
        prefs.profile(p.name);
    }

    static JSONArray json(List<Step> steps) {
        JSONArray a = new JSONArray();
        try {
            for (Step s : steps) {
                a.put(new JSONObject().put("x", s.x).put("y", s.y).put("count", s.count)
                        .put("interval", s.interval).put("wait", s.wait));
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only possible for non-finite numbers
        }
        return a;
    }

    static List<Step> steps(JSONArray a) {
        List<Step> out = new ArrayList<>();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            Step s = new Step(o.optInt("x"), o.optInt("y"));
            s.count = clamp(o.optInt("count", 1), 1, Step.MAX_COUNT);
            int interval = o.optInt("interval");
            s.interval = interval <= 0 ? 0 : clamp(interval, Prefs.MIN_INTERVAL, Step.MAX_INTERVAL);
            s.wait = clamp(o.optInt("wait"), 0, Step.MAX_WAIT);
            out.add(s);
        }
        return out;
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "profiles");
        d.mkdirs();
        return d;
    }

    private Profiles() {}
}
