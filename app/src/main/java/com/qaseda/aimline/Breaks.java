package com.qaseda.aimline;

import com.qaseda.engine.Planner;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Remembers what each way of breaking has brought in this game. Racks are set up alike every time, so
 * a break that potted once is likely to again, which says more than any calculation.
 */
final class Breaks {
    /** How many real breaks the calculation counts for. */
    private static final double TRUST = 1.5;
    private final Map<Integer, double[]> seen = new TreeMap<>();
    private int last = -1;

    Breaks(String record) {
        for (String part : record.split(";")) {
            String[] p = part.split(":");
            if (p.length == 3) seen.put(Integer.parseInt(p[0]), new double[] {Double.parseDouble(p[1]), Double.parseDouble(p[2])});
        }
    }

    Planner.Shot choose(List<Planner.Shot> ways) {
        Planner.Shot best = ways.get(0);
        double most = -9;
        for (Planner.Shot way : ways) {
            double[] s = seen.getOrDefault(way.note, new double[2]);
            double value = (TRUST * way.safety + s[1]) / (TRUST + s[0]);
            if (value <= most) continue;
            most = value;
            best = way;
        }
        last = best.note;
        return best;
    }

    /** Notes how the break just chosen went: balls potted, or less than nothing for a foul. */
    void ended(double worth) {
        if (last < 0) return;
        double[] s = seen.computeIfAbsent(last, k -> new double[2]);
        s[0]++;
        s[1] += worth;
        last = -1;
    }

    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        seen.forEach((way, s) -> out.append(way).append(':').append(s[0]).append(':').append(s[1]).append(';'));
        return out.toString();
    }
}
