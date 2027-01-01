package com.qaseda.aimline;

import java.util.ArrayList;
import java.util.List;

/** Shot geometry only: no Android types, so it runs in plain unit tests. */
final class Shot {
    private static final double EPS = 1e-6;
    /** Pocket capture distances from the cloth corner / rail middle, in ball radii. */
    private static final double CORNER_POCKET = 2.2;
    private static final double SIDE_POCKET = 1.7;

    /** Ball-centre positions, as x,y pairs. */
    final List<double[]> cue = new ArrayList<>();
    final List<double[]> object = new ArrayList<>();
    /** Direction the cue ball leaves in after contact; empty when there is none. */
    final List<double[]> deflection = new ArrayList<>();
    /** Cue-ball centre at contact, or null if the target is missed. */
    double[] ghost;
    boolean cuePocketed;
    boolean objectPocketed;

    private final double left, top, right, bottom, r;

    private Shot(double left, double top, double right, double bottom, double r) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.r = r;
    }

    /** @param target object-ball centre, or null to trace the cue ball alone */
    static Shot trace(double left, double top, double right, double bottom, double r,
            double[] cueBall, double[] aim, double[] target, int bounces) {
        Shot s = new Shot(left, top, right, bottom, r);
        double dx = aim[0] - cueBall[0], dy = aim[1] - cueBall[1];
        double len = Math.hypot(dx, dy);
        if (len < EPS || right - left <= 2 * r || bottom - top <= 2 * r) return s;
        s.cuePocketed = s.run(s.cue, s.inside(cueBall), dx / len, dy / len,
                target == null ? null : s.inside(target), bounces);
        return s;
    }

    private double[] inside(double[] p) {
        return new double[] {
                Math.max(left + r, Math.min(right - r, p[0])),
                Math.max(top + r, Math.min(bottom - r, p[1]))};
    }

    /** Follows one ball; returns true if it drops into a pocket. */
    private boolean run(List<double[]> path, double[] p, double dx, double dy,
            double[] target, int bounces) {
        path.add(p);
        for (int i = 0; i <= bounces; i++) {
            double tx = dx > EPS ? (right - r - p[0]) / dx
                    : dx < -EPS ? (left + r - p[0]) / dx : Double.MAX_VALUE;
            double ty = dy > EPS ? (bottom - r - p[1]) / dy
                    : dy < -EPS ? (top + r - p[1]) / dy : Double.MAX_VALUE;
            double wall = Math.max(0, Math.min(tx, ty));
            double pocket = pocketHit(p, dx, dy);
            double ball = target == null ? Double.MAX_VALUE
                    : circleHit(p, dx, dy, target[0], target[1], 2 * r);

            if (ball <= wall && ball <= pocket) {
                ghost = at(p, dx, dy, ball);
                path.add(ghost);
                double nx = (target[0] - ghost[0]) / (2 * r);
                double ny = (target[1] - ghost[1]) / (2 * r);
                objectPocketed = run(object, target, nx, ny, null, bounces);
                double dot = dx * nx + dy * ny;
                double cx = dx - dot * nx, cy = dy - dot * ny;
                double speed = Math.hypot(cx, cy);
                if (speed > 0.02) {
                    deflection.add(ghost);
                    // Longer stub for thinner cuts, which keep more cue-ball speed.
                    deflection.add(inside(at(ghost, cx / speed, cy / speed, 12 * r * speed)));
                }
                return false;
            }
            if (pocket <= wall) {
                path.add(at(p, dx, dy, pocket));
                return true;
            }
            p = at(p, dx, dy, wall);
            path.add(p);
            if (tx <= wall + EPS) dx = -dx;
            if (ty <= wall + EPS) dy = -dy;
        }
        return false;
    }

    private double pocketHit(double[] p, double dx, double dy) {
        double mid = (left + right) / 2, best = Double.MAX_VALUE;
        for (double y : new double[] {top, bottom}) {
            best = Math.min(best, circleHit(p, dx, dy, left, y, CORNER_POCKET * r));
            best = Math.min(best, circleHit(p, dx, dy, right, y, CORNER_POCKET * r));
            best = Math.min(best, circleHit(p, dx, dy, mid, y, SIDE_POCKET * r));
        }
        return best;
    }

    /** Distance along the ray to the circle, or MAX_VALUE if it is missed or moving away. */
    private static double circleHit(double[] p, double dx, double dy,
            double cx, double cy, double radius) {
        double ox = cx - p[0], oy = cy - p[1];
        double along = ox * dx + oy * dy;
        if (along <= EPS) return Double.MAX_VALUE;
        double off = ox * dy - oy * dx;
        double h = radius * radius - off * off;
        return h < 0 ? Double.MAX_VALUE : Math.max(0, along - Math.sqrt(h));
    }

    private static double[] at(double[] p, double dx, double dy, double t) {
        return new double[] {p[0] + dx * t, p[1] + dy * t};
    }
}
