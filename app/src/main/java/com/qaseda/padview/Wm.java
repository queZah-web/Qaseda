package com.qaseda.padview;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parsing and maths for the output of the "wm" and "dumpsys" commands. */
final class Wm {
    private Wm() {}

    /** The user's own override (e.g. HyperOS set to FHD+), or "reset" when there is none. */
    static String override(String out) {
        Matcher m = Pattern.compile("Override (?:size|density): (\\S+)").matcher(out);
        return m.find() ? m.group(1) : "reset";
    }

    /** The value in effect: the override if set, otherwise the physical one. */
    static String current(String out) {
        String o = override(out);
        if (!o.equals("reset")) return o;
        Matcher m = Pattern.compile("Physical (?:size|density): (\\S+)").matcher(out);
        return m.find() ? m.group(1) : null;
    }

    /** {width, height, density} of a 4:3 screen as wide as the given one, 600dp across (a tablet). */
    static int[] tablet(String size) {
        String[] p = size.split("x");
        int w = Math.min(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
        return new int[] {w, w * 4 / 3, w * 160 / 600};
    }

    static boolean isForeground(String dump, String pkg) {
        return Pattern.compile("(?:topResumedActivity|mResumedActivity|ResumedActivity)[=:].* "
                + Pattern.quote(pkg) + "/").matcher(dump).find();
    }
}
