package com.qaseda.commander;

import java.util.*;

public class CardsCheck {
    static void ok(boolean c, String m) { System.out.println((c ? "ok   " : "FAIL ") + m); if (!c) System.exit(1); }
    public static void main(String[] a) {
        List<Cards.Word> w = new ArrayList<>();
        w.add(new Cards.Word("x6", 100, 600, 130, 620)); w.add(new Cards.Word("x", 250, 601, 262, 620)); w.add(new Cards.Word("2O", 264, 600, 290, 620)); w.add(new Cards.Word("X1l", 400, 599, 440, 621)); w.add(new Cards.Word("52%", 900, 560, 950, 590)); w.add(new Cards.Word("x3", 700, 300, 730, 320));
        List<Cards.Count> c = Cards.counts(w);
        ok(c.size() == 3 && c.get(0).n == 6 && c.get(1).n == 20 && c.get(2).n == 11, "counts read, outlier dropped");
        ok(Cards.near(c, 130, 660, 90, 90) == 6 && Cards.near(c, 600, 660, 90, 90) == -1, "count matched to card");
        ok(Cards.boxes(c, 1280, 720).size() == 3 && Cards.boxes(c, 1280, 720).get(0)[1] > 610, "picture under the number");
        ok(Cards.boxes(new ArrayList<>(), 1280, 720).isEmpty(), "no counts");
    }
}
