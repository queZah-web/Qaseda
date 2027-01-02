package com.qaseda.engine;

import java.util.ArrayList;
import java.util.List;

/**
 * Plays a whole shot forward until every ball stops. No Android types, so it runs in unit tests.
 * Internally lengths are in table widths and time in seconds; results are in the caller's units.
 */
public final class Sim {
    /** One ball's journey: x, y, seconds from its start to where it stops or drops. */
    public static final class Track {
        public final int ball;
        public final List<double[]> points = new ArrayList<>();
        public boolean pocketed;

        Track(int ball) {
            this.ball = ball;
        }

        /** Whether the ball goes on from where the points end. */
        public boolean open;

        public double[] end() {
            return points.get(points.size() - 1);
        }

        /** The same way, but only as far as this point. */
        public Track upTo(int point) {
            Track t = new Track(ball);
            t.points.addAll(points.subList(0, point + 1));
            t.open = true;
            return t;
        }
    }

    /** Something to hear: a ball meeting another ball, a rail or a pocket. */
    public static final class Event {
        public static final int BALL = 0, RAIL = 1, POCKET = 2;
        public final int type;
        /** Seconds into the shot, and impact speed in table widths per second. */
        public final double time, strength;

        Event(int type, double time, double strength) {
            this.type = type;
            this.time = time;
            this.strength = strength;
        }
    }

    /** The measures of a usual game: a table of 254 by 127, its balls and its pockets, all in table widths. */
    public static final double BALL = 3.800475 / 254, POCKET = 8.0 / 254;

    /** What differs from game to game, each relative to the usual. */
    public static final class Physics {
        /** How fast balls come off a cushion, across it and along it. */
        public double rail = 1, along = 1;
        /** How bouncy balls are with each other. */
        public double ball = 1;
        /** How much side spin does, beside what the same amount of top or back spin does. */
        public double side = 1;
        /** How near its middle a pocket takes a ball, in table widths; 0 for the usual. */
        public double pocket;

        public Physics copy() {
            Physics p = new Physics();
            p.rail = rail;
            p.along = along;
            p.ball = ball;
            p.side = side;
            p.pocket = pocket;
            return p;
        }
    }

    public static final class Result {
        /** The balls that moved, cue ball first. */
        public final List<Track> tracks = new ArrayList<>();
        /** Filled only for detailed runs. */
        public final List<Event> events = new ArrayList<>();
        /** The first ball the cue ball touched, or -1. */
        public int firstHit = -1;
        /** Whether any ball reached a rail after that. */
        public boolean railAfterHit;
        /** Cushions the cue ball met before it. */
        public int railsBeforeHit;
        public double seconds;
    }

    private static final double SLIDE = 1.0, ROLL = 0.35;
    private static final double BALL_BOUNCE = 0.96, RAIL_BOUNCE = 0.8;
    /** Striking at the edge of the tip's safe area turns the ball 1.25 times as fast as rolling. */
    private static final double MAX_SPIN = 1.25;
    private static final double SIDE_GRIP = 0.35, SIDE_KEPT = 0.6;
    /** Pocket capture distances from the cloth corner / rail middle, in ball radii. */
    private static final double CORNER_POCKET = 2.0, SIDE_POCKET = 1.7;
    private static final double MAX_TIME = 25, RECORD_EVERY = 0.006, RECORD_FINE = 0.0015;

    private final int n;
    private final double r, height;
    private final double[] x, y, vx, vy;
    /** Velocity the cloth contact would have if the ball were rolling with its current spin. */
    private final double[] wx, wy;
    private double side;
    private final boolean[] gone, active;
    private final Track[] tracks;
    private final Result result = new Result();
    private final boolean detailed;
    private double time;
    private Physics physics = new Physics();

    private Sim(int n, double r, double height, boolean detailed) {
        this.detailed = detailed;
        this.n = n;
        this.r = r;
        this.height = height;
        x = new double[n];
        y = new double[n];
        vx = new double[n];
        vy = new double[n];
        wx = new double[n];
        wy = new double[n];
        gone = new boolean[n];
        active = new boolean[n];
        tracks = new Track[n];
    }

    /**
     * @param balls x,y of each ball; ball 0 is the cue ball
     * @param speed cue-ball launch speed, in table widths per second
     * @param spinX side spin, -1 (left) to 1 (right)
     * @param spinY -1 (draw) to 1 (follow)
     * @return the balls that moved, cue ball first
     */
    public static List<Track> run(double left, double top, double right, double bottom, double radius,
            double[][] balls, double dirX, double dirY, double speed, double spinX, double spinY) {
        return play(left, top, right, bottom, radius, balls, dirX, dirY, speed, spinX, spinY, false).tracks;
    }

    /** Like {@link #run}, with everything needed to judge the shot; detailed also to replay it. */
    public static Result play(double left, double top, double right, double bottom, double radius,
            double[][] balls, double dirX, double dirY, double speed, double spinX, double spinY,
            boolean detailed) {
        return play(left, top, right, bottom, radius, balls, dirX, dirY, speed, spinX, spinY, detailed, new Physics());
    }

    /** For a game that differs from the usual. */
    public static Result play(double left, double top, double right, double bottom, double radius,
            double[][] balls, double dirX, double dirY, double speed, double spinX, double spinY,
            boolean detailed, Physics physics) {
        double w = right - left, len = Math.hypot(dirX, dirY);
        if (len < 1e-6 || speed <= 0 || radius <= 0 || w <= 4 * radius || bottom - top <= 4 * radius) return new Result();

        Sim s = new Sim(balls.length, radius / w, (bottom - top) / w, detailed);
        s.physics = physics;
        for (int i = 0; i < s.n; i++) {
            s.x[i] = Math.max(s.r, Math.min(1 - s.r, (balls[i][0] - left) / w));
            s.y[i] = Math.max(s.r, Math.min(s.height - s.r, (balls[i][1] - top) / w));
        }
        s.vx[0] = dirX / len * speed;
        s.vy[0] = dirY / len * speed;
        s.wx[0] = s.vx[0] * spinY * MAX_SPIN;
        s.wy[0] = s.vy[0] * spinY * MAX_SPIN;
        s.side = spinX * MAX_SPIN * speed * physics.side;
        s.record(0, true);
        s.play();
        for (Track t : s.tracks) {
            if (t == null) continue;
            s.record(t.ball, true);
            t.pocketed = s.gone[t.ball];
            for (double[] p : t.points) {
                p[0] = left + p[0] * w;
                p[1] = top + p[1] * w;
            }
            s.result.tracks.add(t);
        }
        s.result.seconds = s.time;
        return s.result;
    }

    private void play() {
        while (time < MAX_TIME) {
            double fastest = 0;
            boolean any = false;
            for (int i = 0; i < n; i++) {
                // A ball can stand still for an instant while spin is about to move it.
                active[i] = !gone[i] && (vx[i] != 0 || vy[i] != 0 || wx[i] != 0 || wy[i] != 0);
                any |= active[i];
                if (active[i]) fastest = Math.max(fastest, length(vx[i], vy[i]));
            }
            if (!any) return;
            double dt = Math.min(0.008, 0.3 * r / Math.max(fastest, 1e-9));
            time += dt;
            for (int i = 0; i < n; i++) {
                if (!active[i]) continue;
                friction(i, dt);
                x[i] += vx[i] * dt;
                y[i] += vy[i] * dt;
            }
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    if ((active[i] || active[j]) && !gone[i] && !gone[j]) collide(i, j, dt);
                }
            }
            for (int i = 0; i < n; i++) {
                if (gone[i]) continue;
                if (vx[i] == 0 && vy[i] == 0) {
                    // Note when it stopped, so a replay does not creep.
                    if (active[i]) record(i, true);
                    continue;
                }
                if (inPocket(i)) {
                    gone[i] = true;
                    note(Event.POCKET, length(vx[i], vy[i]));
                    record(i, true);
                    continue;
                }
                rails(i);
                record(i, false);
            }
        }
    }

    private void friction(int i, double dt) {
        double sx = vx[i] - wx[i], sy = vy[i] - wy[i], slip = length(sx, sy);
        // Slip shrinks by 7/2 of the friction: the ball slows while its spin catches up.
        double slide = Math.min(SLIDE * dt, slip * 2 / 7);
        if (slip > 1e-9) {
            vx[i] -= slide * sx / slip;
            vy[i] -= slide * sy / slip;
            wx[i] += 2.5 * slide * sx / slip;
            wy[i] += 2.5 * slide * sy / slip;
        }
        // Compare the slip itself: rounding in the leftover time must not end a slide early.
        if (slip * 2 / 7 > SLIDE * dt) return;
        double left = Math.max(0, dt - slide / SLIDE);
        double v = length(vx[i], vy[i]);
        double k = v <= ROLL * left ? 0 : 1 - ROLL * left / v;
        vx[i] *= k;
        vy[i] *= k;
        wx[i] = vx[i];
        wy[i] = vy[i];
    }

    private void collide(int a, int b, double dt) {
        double dx = x[b] - x[a], dy = y[b] - y[a];
        double c = dx * dx + dy * dy - 4 * r * r;
        if (c >= 0) return;
        double ux = vx[b] - vx[a], uy = vy[b] - vy[a];
        double closing = dx * ux + dy * uy;
        if (closing >= 0) {
            separate(a, b);
            return;
        }
        // Step back to the exact moment of contact, otherwise cut angles come out wrong.
        double uu = ux * ux + uy * uy;
        double back = Math.min(dt, (closing + Math.sqrt(closing * closing - uu * c)) / uu);
        shift(a, -back);
        shift(b, -back);
        dx = x[b] - x[a];
        dy = y[b] - y[a];
        double d = length(dx, dy);
        if (d < 1e-9) return;
        double nx = dx / d, ny = dy / d;
        double push = -(1 + Math.min(1, BALL_BOUNCE * physics.ball)) / 2 * (ux * nx + uy * ny);
        if (a == 0 && result.firstHit < 0) result.firstHit = b;
        note(Event.BALL, push);
        record(a, true);
        record(b, true);
        vx[a] -= push * nx;
        vy[a] -= push * ny;
        vx[b] += push * nx;
        vy[b] += push * ny;
        shift(a, back);
        shift(b, back);
        separate(a, b);
    }

    /** Crowded balls can end a step slightly inside each other; ease them apart. */
    private void separate(int a, int b) {
        double dx = x[b] - x[a], dy = y[b] - y[a], d = length(dx, dy);
        if (d >= 2 * r || d < 1e-9) return;
        double k = (2 * r - d) / 2 / d;
        x[a] -= dx * k;
        y[a] -= dy * k;
        x[b] += dx * k;
        y[b] += dy * k;
    }

    private void shift(int i, double t) {
        x[i] += vx[i] * t;
        y[i] += vy[i] * t;
    }

    private void rails(int i) {
        if (x[i] < r && vx[i] < 0) bounce(i, -1, 0);
        else if (x[i] > 1 - r && vx[i] > 0) bounce(i, 1, 0);
        if (y[i] < r && vy[i] < 0) bounce(i, 0, -1);
        else if (y[i] > height - r && vy[i] > 0) bounce(i, 0, 1);
        x[i] = Math.max(r, Math.min(1 - r, x[i]));
        y[i] = Math.max(r, Math.min(height - r, y[i]));
    }

    /** mx,my points into the rail. */
    private void bounce(int i, int mx, int my) {
        // Return to the rail along the line of travel, so the corner of the path is exact.
        double over = mx != 0 ? (mx > 0 ? x[i] - (1 - r) : r - x[i]) / Math.abs(vx[i])
                : (my > 0 ? y[i] - (height - r) : r - y[i]) / Math.abs(vy[i]);
        shift(i, -over);
        record(i, true);
        if (result.firstHit >= 0) result.railAfterHit = true;
        else if (i == 0) result.railsBeforeHit++;
        double back = Math.min(1, RAIL_BOUNCE * physics.rail), along = Math.min(1, physics.along);
        note(Event.RAIL, Math.abs(mx != 0 ? vx[i] : vy[i]));
        if (mx != 0) {
            vx[i] *= -back;
            wx[i] *= -back;
            vy[i] *= along;
            wy[i] *= along;
        } else {
            vy[i] *= -back;
            wy[i] *= -back;
            vx[i] *= along;
            wx[i] *= along;
        }
        if (i == 0 && side != 0) {
            // Right spin throws the ball to the right of the direction it met the rail in.
            vx[i] += SIDE_GRIP * side * -my;
            vy[i] += SIDE_GRIP * side * mx;
            side *= SIDE_KEPT;
        }
        shift(i, over);
    }

    private boolean inPocket(int i) {
        double py = y[i] < height / 2 ? y[i] : height - y[i];
        double px = Math.min(x[i], 1 - x[i]);
        double corner = physics.pocket > 0 ? physics.pocket : CORNER_POCKET * r, middle = physics.pocket > 0 ? physics.pocket : SIDE_POCKET * r;
        return length(px, py) < corner || length(x[i] - 0.5, py) < middle;
    }

    private void note(int type, double strength) {
        if (detailed) result.events.add(new Event(type, time, strength));
    }

    private void record(int i, boolean force) {
        if (tracks[i] == null) tracks[i] = new Track(i);
        List<double[]> pts = tracks[i].points;
        // A hit can land between crossing the rail and bouncing off it, a hair outside the cloth.
        double px = Math.max(r, Math.min(1 - r, x[i])), py = Math.max(r, Math.min(height - r, y[i]));
        if (!pts.isEmpty()) {
            double d = length(tracks[i].end()[0] - px, tracks[i].end()[1] - py);
            if (force ? d < 1e-9 && time <= tracks[i].end()[2] : d < (detailed ? RECORD_FINE : RECORD_EVERY)) return;
        }
        pts.add(new double[] {px, py, time});
    }

    /** Math.hypot guards against overflow that cannot happen here, and is many times slower. */
    private static double length(double a, double b) {
        return Math.sqrt(a * a + b * b);
    }
}
