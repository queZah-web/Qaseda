package com.qaseda.aimline;

import java.util.ArrayList;
import java.util.List;

/** Finds the balls on the cloth in a screenshot. Balls are solid discs; drawn lines are thin. */
final class Detector {
    static final class Ball {
        double x, y, r, white, dark;
        /** Share that is pale and nearly colourless, right out to the rim. */
        double light;
        /** Share of clearly coloured pixels. */
        double colored;
        /** How much of the edge is pale on two opposite sides, as a stripe seen from its front is. */
        double caps;
        /** The ball's own colour with brightness taken out, or null if it shows none. */
        double[] hue;
        /** The same for the outer part only: a stripe's white reaches the edge, a number's disc mostly not. */
        double rim;
        /** Share of the ball that is white, leaving out what an aiming line covers. */
        double pale;
        int color;
        boolean black;
    }

    /** Cue ball first when one was recognised. */
    final List<Ball> balls = new ArrayList<>();
    boolean cueFound;
    /** Unit direction of the shot, or null if the cue was not recognised. */
    double[] aim;
    double radius;
    /** The message or window lying over the table, {left, top, right, bottom}, or null. */
    double[] veil;

    private final int[] px;
    /** Whether white lines from the cue ball show where it will go, rather than the cue itself. */
    private final boolean guideIsWhite;
    private final int w, h, left, top, cw, ch;
    private int cloth;
    private Taught taught;
    private static final int WHITE = 0, WOOD = 1, SOLID = 2;
    /** Length of the stroke the last refine used, or 0 if it was too short to help. */
    private double fitted;

    private Detector(int[] px, int w, int h, int left, int top, int right, int bottom, boolean guideIsWhite) {
        this.guideIsWhite = guideIsWhite;
        this.px = px;
        this.w = w;
        this.h = h;
        this.left = Math.max(0, left);
        this.top = Math.max(0, top);
        cw = Math.min(w, right) - this.left;
        ch = Math.min(h, bottom) - this.top;
    }

    /** @param guess expected ball radius in pixels; anything within about half of it is accepted */
    static Detector scan(int[] px, int w, int h, int left, int top, int right, int bottom, double guess) {
        return scan(px, w, h, left, top, right, bottom, guess, false);
    }

    static Detector scan(int[] px, int w, int h, int left, int top, int right, int bottom, double guess,
            boolean guideIsWhite) {
        Detector d = new Detector(px, w, h, left, top, right, bottom, guideIsWhite);
        if (d.cw > 8 * guess && d.ch > 8 * guess && guess > 2) d.find(guess);
        // Balls much smaller than expected hide each other where they touch: look again for ones of that size.
        if (d.balls.size() > 4 && d.radius < 0.9 * guess && d.radius > 0.6 * guess) {
            Detector again = new Detector(px, w, h, left, top, right, bottom, guideIsWhite);
            again.find(d.radius);
            // Only what touches another ball can have been hidden; anything else new is a mark on the cloth.
            List<Ball> all = new ArrayList<>(again.balls);
            again.balls.removeIf(b -> !d.near(b, d.balls, 0.6) && (b.r < 0.85 * d.radius || !d.near(b, all, 2.4)));
            if (again.balls.size() > d.balls.size() && (again.cueFound || !d.cueFound)) return again;
        }
        return d;
    }

    /** Whether another of these balls lies within so many radii. */
    private boolean near(Ball b, List<Ball> balls, double reach) {
        for (Ball o : balls) if (o != b && Math.hypot(o.x - b.x, o.y - b.y) < reach * radius) return true;
        return false;
    }

    /** Another picture of the same balls lying still: only where the cue points is looked for. */
    static Detector again(int[] px, Detector last, double[] aim) {
        Detector d = new Detector(px, last.w, last.h, last.left, last.top, last.left + last.cw, last.top + last.ch, last.guideIsWhite);
        d.taught = last.taught;
        d.cloth = last.cloth;
        d.radius = last.radius;
        d.balls.addAll(last.balls);
        d.cueFound = last.cueFound;
        if (!d.cueFound) return d;
        // The cue is seldom far from where it was a picture ago.
        if (aim != null) {
            d.hint = Math.atan2(-aim[1], -aim[0]);
            d.findAim(d.balls.get(0));
            if (d.stickSeen) return d;
            d.hint = Double.NaN;
            d.aim = null;
        }
        d.findAim(d.balls.get(0));
        return d;
    }

    /** Where the stick is to be expected, as seen from the cue ball, or NaN. */
    private double hint = Double.NaN;
    private boolean stickSeen;

    private boolean expected(double a) {
        if (Double.isNaN(hint)) return true;
        // Also the opposite way, to tell a stick from a line that passes through.
        return Math.abs(Math.sin(a - hint)) < 0.2;
    }

    int cloth() {
        return cloth;
    }

    /** What is to be seen in one circle, wherever it is on the screen. */
    static Ball look(int[] px, int w, int h, double x, double y, double r) {
        Detector d = new Detector(px, w, h, 0, 0, w, h, false);
        Ball b = new Ball();
        b.x = x;
        b.y = y;
        b.r = r;
        d.paint(b);
        return b;
    }

    /** Finds the balls of a game whose looks have been learned. */
    static Detector scan(int[] px, Taught t, boolean guideIsWhite) {
        Detector d = new Detector(px, t.w, t.h, t.left, t.top, t.right, t.bottom, guideIsWhite);
        d.taught = t;
        d.cloth = commonColor(px, d.w, d.left, d.top, d.left + d.cw, d.top + d.ch);
        d.radius = t.radius;
        List<double[]> at = t.find(px);
        d.findVeil();
        at.removeIf(b -> d.underVeil(b[0], b[1]));
        int cue = t.cueBall(px, at), black = t.blackBall(px, at, cue);
        for (int i = 0; i < at.size(); i++) {
            Ball b = new Ball();
            b.x = at.get(i)[0];
            b.y = at.get(i)[1];
            b.r = t.radius;
            d.paint(b);
            b.black = i == black;
            d.balls.add(i == cue ? 0 : d.balls.size(), b);
        }
        d.cueFound = cue >= 0;
        if (d.cueByStick()) {
            d.findAim(d.balls.get(0));
            d.dropStick();
        } else if (d.cueFound) {
            List<Ball> alike = new ArrayList<>();
            for (Ball b : d.balls) if (t.cueLikeness(px, new double[] {b.x, b.y}) > 0.4) alike.add(b);
            d.confirmCue(alike);
            d.findAim(d.balls.get(0));
            d.dropStick();
        }
        return d;
    }

    private void find(double guess) {
        cloth = commonColor(px, w, left, top, left + cw, top + ch);
        float[] depth = depthMap(cloth);
        int[] deep = new int[1024];
        int deepest = 0;
        for (int i = 0; i < depth.length; i++) {
            if (depth[i] < 0.65 * guess) continue;
            if (deepest == deep.length) deep = java.util.Arrays.copyOf(deep, 2 * deepest);
            deep[deepest++] = i;
        }
        // Ball centres are the deepest points; take them deepest first.
        double min = 0.65 * guess, max = 1.6 * guess;
        while (balls.size() < 24) {
            int best = -1;
            for (int k = 0; k < deepest; k++) {
                int i = deep[k];
                if (depth[i] >= min && (best < 0 || depth[i] > depth[best])) best = i;
            }
            if (best < 0) break;
            double d = depth[best];
            // Average the plateau, as the deepest point is often several pixels wide.
            double sx = 0, sy = 0;
            int bx = best % cw, by = best / cw, count = 0, reach = (int) Math.ceil(1.5 * guess);
            for (int y = Math.max(0, by - reach); y <= Math.min(ch - 1, by + reach); y++) {
                for (int x = Math.max(0, bx - reach); x <= Math.min(cw - 1, bx + reach); x++) {
                    double away = Math.hypot(x - bx, y - by);
                    if (away <= 0.5 * guess && depth[y * cw + x] >= d - 1) {
                        sx += x;
                        sy += y;
                        count++;
                    }
                    if (away <= reach) depth[y * cw + x] = 0;
                }
            }
            if (d > max || nearPocket(sx / count, sy / count, guess)) continue;
            Ball b = new Ball();
            b.x = left + sx / count;
            b.y = top + sy / count;
            b.r = d;
            balls.add(b);
        }
        if (balls.isEmpty()) return;
        double[] sizes = balls.stream().mapToDouble(b -> b.r).sorted().toArray();
        radius = sizes[sizes.length / 2];
        // A ring drawn around the aiming point is larger than any ball.
        balls.removeIf(b -> b.r > 1.25 * radius);
        findVeil();
        balls.removeIf(b -> underVeil(b.x, b.y));
        if (balls.isEmpty()) return;
        for (Ball b : balls) center(b, cloth);
        double[] scores = new double[balls.size()];
        for (int i = 0; i < scores.length; i++) scores[i] = BallNet.get().near(px, w, h, balls.get(i).x, balls.get(i).y, radius);
        double least = BallNet.limit(scores);
        for (int i = scores.length - 1; i >= 0; i--) if (scores[i] < least) balls.remove(i);
        if (least > Double.NEGATIVE_INFINITY) rescue(depth);
        for (Ball b : balls) paint(b);
        // There is only one black ball: the darkest, if it is dark enough.
        Ball darkest = balls.get(0);
        for (Ball b : balls) if (b.dark > darkest.dark) darkest = b;
        darkest.black = darkest.dark > 0.35;
        balls.sort((a, b) -> Double.compare(b.white, a.white));
        // Mostly pale, and with the least colour: a stripe seen from its end is nearly white too.
        Ball cue = null;
        for (Ball b : balls) {
            if ((b.white > 0.75 || b.light > 0.62) && (cue == null || b.colored < cue.colored)) cue = b;
        }
        cueFound = cue != null && cue.colored < 0.2;
        if (cueFound) {
            balls.remove(cue);
            balls.add(0, cue);
        }
        if (cueByStick()) {
            // Only a cue that was shown by hand is known well enough to overrule the closer look.
            double way = stickWay;
            stickWay = Double.NaN;
            findAim(balls.get(0));
            if (aim == null) {
                // Right at a cushion too little of the cue is on the screen for that, but where it ends was seen.
                stickWay = way;
                findAim(balls.get(0));
            }
            dropStick();
            return;
        }
        if (!cueFound) return;
        List<Ball> alike = new ArrayList<>();
        for (Ball b : balls) if ((b.white > 0.6 || b.light > 0.5) && b.colored < 0.3) alike.add(b);
        confirmCue(alike);
        findAim(balls.get(0));
        dropStick();
    }

    /** Balls at a cushion or a pocket melt into it, so that little of them stands out; the net still knows them. */
    private void rescue(float[] depth) {
        int reach = (int) Math.ceil(0.8 * radius);
        int[] deep = java.util.stream.IntStream.range(0, depth.length).filter(i -> depth[i] >= 0.4 * radius).toArray();
        for (int look = 0; look < 12 && balls.size() < 24; look++) {
            int best = -1;
            for (int i : deep) if (depth[i] >= 0.4 * radius && (best < 0 || depth[i] > depth[best])) best = i;
            if (best < 0) return;
            int bx = best % cw, by = best / cw;
            for (int y = Math.max(0, by - reach); y <= Math.min(ch - 1, by + reach); y++) {
                for (int x = Math.max(0, bx - reach); x <= Math.min(cw - 1, bx + reach); x++) depth[y * cw + x] = 0;
            }
            double x = left + bx, y = top + by, score = BallNet.get().score(px, w, h, x, y, radius);
            if (!alone(x, y, 1.2) || underVeil(x, y)) continue;
            for (double step : new double[] {0.35, 0.15, 0.07}) {
                double fromX = x, fromY = y;
                for (int i = 0; i < 8; i++) {
                    double u = fromX + step * radius * Math.cos(Math.PI * i / 4), v = fromY + step * radius * Math.sin(Math.PI * i / 4);
                    double s = BallNet.get().score(px, w, h, u, v, radius);
                    if (s <= score) continue;
                    score = s;
                    x = u;
                    y = v;
                }
            }
            if (score < BallNet.SURE + 4 || !alone(x, y, 1.6)) continue;
            Ball b = new Ball();
            b.x = x;
            b.y = y;
            b.r = radius;
            balls.add(b);
        }
    }

    private boolean alone(double x, double y, double radii) {
        for (Ball b : balls) if (Math.hypot(b.x - x, b.y - y) < radii * radius) return false;
        return true;
    }

    /** The cue ends at the cue ball and at no other: surer than any colour. False if no cue is to be seen. */
    private boolean cueByStick() {
        Ball best = null;
        double most = 0, colour = 0, seen = 0;
        List<Ball> ends = new ArrayList<>();
        List<double[]> how = new ArrayList<>();
        for (Ball b : balls) {
            double[] s = b.black ? null : endOfStick(b);
            if (s == null) continue;
            double like = taught != null ? taught.cueLikeness(px, new double[] {b.x, b.y}) : Math.max(b.white, b.light);
            ends.add(b);
            how.add(new double[] {s[1], like, s[0]});
            if (s[0] * (0.2 + like) > most) {
                most = s[0] * (0.2 + like);
                best = b;
                stickWay = s[1];
                colour = like;
                seen = s[0];
            }
        }
        // Another ball may lie where the cue ends at the back. In front it is thinner.
        for (int i = 0; i < ends.size(); i++) {
            Ball b = ends.get(i);
            double dx = b.x - best.x, dy = b.y - best.y, c = Math.cos(stickWay), s = Math.sin(stickWay);
            if (Math.cos(how.get(i)[0] - stickWay) > -0.97 || dx * c + dy * s < 0 || Math.abs(dx * s - dy * c) > 2 * radius) continue;
            if (how.get(i)[1] < colour - 0.05 || width(b, how.get(i)[0]) > 0.85 * width(best, stickWay)) continue;
            best = b;
            stickWay = how.get(i)[0];
            colour = how.get(i)[1];
            seen = how.get(i)[2];
            break;
        }
        // The cue may lie over a ball right behind the cue ball, which is the one further ahead.
        for (int i = 0; i < ends.size(); i++) {
            Ball b = ends.get(i);
            double dx = b.x - best.x, dy = b.y - best.y, c = Math.cos(stickWay), s = Math.sin(stickWay);
            double ahead = -(dx * c + dy * s) / radius;
            if (ahead < 1 || ahead > 9 && how.get(i)[1] < colour + 0.15 || how.get(i)[2] < 0.7 * seen) continue;
            // By whichever of the two shows the direction better.
            double u = Math.cos(how.get(i)[0]), v = Math.sin(how.get(i)[0]);
            if (Math.min(Math.abs(dx * s - dy * c), Math.abs(dx * v - dy * u)) > 0.9 * radius) continue;
            if (Math.cos(how.get(i)[0] - stickWay) < 0.97 || how.get(i)[1] <= colour) continue;
            best = b;
            stickWay = how.get(i)[0];
            colour = how.get(i)[1];
        }
        if (best == null) return false;
        if (taught == null && cueFound) {
            // What only might be a cue does not make a coloured ball the cue ball.
            double white = Math.max(balls.get(0).white, balls.get(0).light);
            if (colour < 0.7 * white) {
                stickWay = Double.NaN;
                return false;
            }
        }
        balls.remove(best);
        balls.add(0, best);
        cueFound = true;
        return true;
    }

    /** The direction of the cue seen from the cue ball as first found, or NaN. */
    private double stickWay = Double.NaN;

    private boolean stickAt(double x, double y) {
        return taught != null && taught.knowsStick() ? taught.stickAt(px, x, y)
                : isWood(at((int) Math.round(x), (int) Math.round(y)));
    }

    /** How surely a straight cue starts at this ball, and in which direction; null if none does. */
    private double[] endOfStick(Ball b) {
        double best = 0, way = 0, r = radius;
        double[] enter = new double[balls.size()], leave = new double[balls.size()];
        for (int i = 0; i < 720; i++) {
            double a = Math.PI * i / 360, dx = Math.cos(a), dy = Math.sin(a), from = -1, last = 0, free = 0;
            int on = 0, over = 0, others = 0;
            // Where this direction crosses other balls.
            for (Ball o : balls) {
                double ox = (o.x - b.x) / r, oy = (o.y - b.y) / r, along = ox * dx + oy * dy, off = ox * dy - oy * dx;
                if (o == b || Math.abs(off) >= 1.1) continue;
                double half = Math.sqrt(1.21 - off * off);
                if (along + half < 1.15) continue;
                enter[others] = along - half;
                leave[others++] = along + half;
            }
            boolean edge = false;
            for (double t = 1.15; t < 20; t += 0.15) {
                double x = b.x + t * r * dx, y = b.y + t * r * dy;
                if (x < 2 || y < 2 || x >= w - 2 || y >= h - 2) {
                    edge = true;
                    break;
                }
                boolean crossing = false;
                for (int o = 0; o < others; o++) crossing |= t > enter[o] && t < leave[o];
                if (crossing) {
                    // The cue passes over a ball, which says nothing.
                    if (from < 0) {
                        free += 0.15;
                    } else {
                        last = t;
                        over++;
                    }
                } else if (stickAt(x, y) && !thick(x, y, 0.8 * r * dx, 0.8 * r * dy)) {
                    if (from < 0) from = t;
                    last = t;
                    on++;
                } else if (from < 0 ? t > 4 + free : t - last > 0.7) {
                    break;
                }
            }
            if (from < 0) continue;
            double length = last - from;
            if (length < (edge ? 2.2 : 5) || (on + over) * 0.15 < 0.75 * length || on * 0.15 < 1.8) continue;
            // The white guide can have a shade of the cue, and ends at a ball too, but is much thinner.
            double score = width(b, a) * (Math.min(5, length) - 0.5 * (from - 1.15 - 0.7 * free));
            if (score > best) {
                best = score;
                way = a;
            }
        }
        // It ends here: a ball it passes over has it on both sides. The guide ahead is thinner.
        return best <= 0 || width(b, way + Math.PI) > 0.75 * width(b, way)
                || width(b, way + Math.PI, 1.2, 2.4) > 0.8 * width(b, way) ? null : new double[] {best, way};
    }

    private boolean alike(double x, double y, double u, double v) {
        int a = at((int) Math.round(x), (int) Math.round(y)), b = at((int) Math.round(u), (int) Math.round(v));
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) < 45;
    }

    /** Beside the cue lies the cloth, or beyond the cloth anything but more of the same, as a rail would be. */
    private boolean thick(double x, double y, double u, double v) {
        if (!inCloth(x, y)) return alike(x, y, x - v, y + u) || alike(x, y, x + v, y - u);
        return solidAt(x - v, y + u) && solidAt(x + v, y - u) && !shadowAt(x - v, y + u) && !shadowAt(x + v, y - u);
    }

    private boolean inCloth(double x, double y) {
        return x >= left && y >= top && x < left + cw && y < top + ch;
    }

    /** How wide the cue's shades are along this direction near the ball, in radii. */
    private double width(Ball b, double a) {
        return width(b, a, 1.5, 5);
    }

    private double width(Ball b, double a, double from, double to) {
        double dx = Math.cos(a), dy = Math.sin(a), sum = 0;
        int n = 0;
        for (double t = from; t < to; t += 0.2, n++) {
            double x = b.x + t * radius * dx, y = b.y + t * radius * dy;
            for (double o = -0.6; o <= 0.61; o += 0.06) if (stickAt(x - o * radius * dy, y + o * radius * dx)) sum += 0.06;
        }
        return sum / n;
    }

    /** Looks for a large patch of one shade that is not the table, in which words would pass for balls. */
    private void findVeil() {
        int step = Math.max(2, (int) Math.round(radius / 2)), cols = cw / step, rows = ch / step;
        int[] shade = new int[cols * rows];
        for (int i = 0; i < shade.length; i++) {
            int x = left + i % cols * step + step / 2, y = top + i / cols * step + step / 2;
            shade[i] = solidAt(x, y) ? at(x, y) & 0xFFFFFF : -1;
        }
        boolean[] in = new boolean[shade.length];
        int wide = 12, high = 4;
        for (int y = 0; y + high <= rows; y++) {
            for (int x = 0; x + wide <= cols; x++) {
                int first = shade[y * cols + x], like = 0;
                if (first < 0 || shade[y * cols + x + 1] < 0 || shade[(y + 1) * cols + x] < 0) continue;
                for (int i = 0; i < wide * high; i++) if (near(shade[(y + i / wide) * cols + x + i % wide], first)) like++;
                if (like < 0.55 * wide * high) continue;
                for (int i = 0; i < wide * high; i++) in[(y + i / wide) * cols + x + i % wide] = true;
            }
        }
        for (int i = 0; i < in.length; i++) {
            if (!in[i]) continue;
            double x = left + i % cols * step, y = top + i / cols * step;
            if (veil == null) veil = new double[] {x, y, x, y};
            veil[0] = Math.min(veil[0], x);
            veil[1] = Math.min(veil[1], y);
            veil[2] = Math.max(veil[2], x + step);
            veil[3] = Math.max(veil[3], y + step);
        }
    }

    private static boolean near(int a, int b) {
        return a >= 0 && Math.abs((a >> 16) - (b >> 16)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) < 40;
    }

    private boolean underVeil(double x, double y) {
        double edge = 1.6 * radius;
        return veil != null && x > veil[0] - edge && y > veil[1] - edge && x < veil[2] + edge && y < veil[3] + edge;
    }

    /** The cue and its shadow are about as wide as a ball: what shows nothing beside them is none. */
    private void dropStick() {
        if (aim == null) return;
        Ball cue = balls.get(0);
        balls.removeIf(b -> {
            double along = ((b.x - cue.x) * -aim[0] + (b.y - cue.y) * -aim[1]) / radius;
            double beside = ((b.y - cue.y) * aim[0] - (b.x - cue.x) * aim[1]) / radius;
            if (b == cue || along < 1.5 || Math.abs(beside) > 1.5) return false;
            int all = 0, solid = 0;
            for (double u = -0.85; u <= 0.86; u += 0.1) {
                for (double v = -0.85; v <= 0.86; v += 0.1) {
                    if (u * u + v * v > 0.73 || Math.abs(beside + v) < 0.5) continue;
                    double x = b.x + radius * (u * aim[0] - v * aim[1]), y = b.y + radius * (u * aim[1] + v * aim[0]);
                    all++;
                    if (solidAt(x, y) && !shadowAt(x, y)) solid++;
                }
            }
            return all > 20 && solid < 0.6 * all;
        });
    }

    /** Whether this is the cloth, only darker. */
    private boolean shadowAt(double x, double y) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y), c = at(ix, iy);
        boolean on = ix >= left && iy >= top && ix < left + cw && iy < top + ch;
        int t = taught != null && on ? taught.near(ix, iy) : cloth;
        double r = t >> 16 & 255, g = t >> 8 & 255, b = t & 255;
        double k = ((c >> 16 & 255) * r + (c >> 8 & 255) * g + (c & 255) * b) / Math.max(1, r * r + g * g + b * b);
        return k > 0.35 && k < 1 && Math.abs((c >> 16 & 255) - k * r) + Math.abs((c >> 8 & 255) - k * g) + Math.abs((c & 255) - k * b) < 30;
    }

    /** A stripe that shows its white end can pass for the cue ball, but the cue points at only one of them. */
    private void confirmCue(List<Ball> alike) {
        if (alike.size() < 2) return;
        Ball best = balls.get(0);
        double near = stickGap(best);
        for (Ball b : alike) {
            double gap = b.black || b == balls.get(0) ? 99 : stickGap(b);
            // One that merely lies further along the same line has the real cue ball in between.
            if (gap >= near - 1) continue;
            near = gap;
            best = b;
        }
        balls.remove(best);
        balls.add(0, best);
    }

    /** How far from the ball the cue that points at it ends, in ball radii; 50 if none does. */
    private double stickGap(Ball b) {
        boolean learned = taught != null && taught.knowsStick();
        double a = learned ? taught.stick(px, new double[] {b.x, b.y}, Double.NaN) : Double.NaN;
        learned &= !Double.isNaN(a);
        if (!learned) a = findStick(b);
        if (Double.isNaN(a)) return 50;
        if (b != balls.get(0)) {
            // Among others, their colours could look like a cue.
            for (Ball o : balls) {
                double along = ((o.x - b.x) * Math.cos(a) + (o.y - b.y) * Math.sin(a)) / b.r;
                double beside = Math.abs((o.y - b.y) * Math.cos(a) - (o.x - b.x) * Math.sin(a)) / b.r;
                if (o != b && along > 0 && along < 7 && beside < 1.1) return 50;
            }
        }
        int run = 0;
        for (double t = 1.2; t < 30; t += 0.1) {
            double x = b.x + t * b.r * Math.cos(a), y = b.y + t * b.r * Math.sin(a);
            run = (learned ? taught.stickAt(px, x, y) : isWood(at((int) Math.round(x), (int) Math.round(y)))) ? run + 1 : 0;
            if (run >= 25) return t - 2.4;
        }
        return 49;
    }

    private boolean nearPocket(double x, double y, double r) {
        double px = Math.min(x, cw - x), py = Math.min(y, ch - y);
        // The middle pockets are on the long sides.
        double middle = cw > ch ? Math.hypot(x - cw / 2.0, py) : Math.hypot(px, y - ch / 2.0);
        return Math.hypot(px, py) < 1.8 * r || middle < 1.5 * r;
    }

    /** Moves a ball's centre to the middle of its own pixels, which is finer than the depth map. */
    private void center(Ball b, int cloth) {
        for (int pass = 0; pass < 2; pass++) {
            double sx = 0, sy = 0, reach = 1.08 * radius;
            int n = 0;
            for (int y = (int) (b.y - reach); y <= b.y + reach; y++) {
                for (int x = (int) (b.x - reach); x <= b.x + reach; x++) {
                    if (Math.hypot(x - b.x, y - b.y) > reach || likeCloth(at(x, y), cloth)) continue;
                    sx += x;
                    sy += y;
                    n++;
                }
            }
            if (n == 0) return;
            b.x = sx / n;
            b.y = sy / n;
        }
    }

    /** The average of the most common shade in an area. */
    static int commonColor(int[] px, int w, int x0, int y0, int x1, int y1) {
        int[] count = new int[4096];
        int best = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                int key = key(px[y * w + x]);
                if (++count[key] > count[best]) best = key;
            }
        }
        long r = 0, g = 0, b = 0, n = 0;
        for (int y = y0; y < y1; y += 2) {
            for (int x = x0; x < x1; x += 2) {
                int c = px[y * w + x];
                if (key(c) != best) continue;
                r += c >> 16 & 255;
                g += c >> 8 & 255;
                b += c & 255;
                n++;
            }
        }
        return (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    }

    /** Whether this is cloth, allowing for it being lit unevenly and for shadows on it. */
    static boolean likeCloth(int c, int cloth) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        int cr = cloth >> 16 & 255, cg = cloth >> 8 & 255, cb = cloth & 255;
        double k = (double) (r * cr + g * cg + b * cb) / (cr * cr + cg * cg + cb * cb);
        if (k < 0.42 || k > 1.3) return false;
        double dr = r - k * cr, dg = g - k * cg, db = b - k * cb;
        return dr * dr + dg * dg + db * db < 26 * 26;
    }

    private static int key(int c) {
        return (c >> 20 & 15) << 8 | (c >> 12 & 15) << 4 | (c >> 4 & 15);
    }

    /** Distance from every pixel that is not cloth to the nearest bare cloth; bare outside the cloth too. */
    private float[] depthMap(int cloth) {
        float[] d = new float[cw * ch];
        // Neighbouring pixels are mostly the same shade, so the last answer often holds.
        int last = ~px[top * w + left];
        boolean bare = false;
        for (int y = 0; y < ch; y++) {
            for (int x = 0, i = y * cw, p = (top + y) * w + left; x < cw; x++, i++, p++) {
                int c = px[p];
                if (c != last) {
                    last = c;
                    bare = likeCloth(c, cloth);
                }
                if (!bare) d[i] = 1e6f;
            }
        }
        float s = 1.4142f;
        for (int y = 0; y < ch; y++) {
            for (int x = 0, i = y * cw; x < cw; x++, i++) {
                float v = d[i];
                if (v == 0) continue;
                if (x == 0 || y == 0 || x == cw - 1) v = Math.min(v, 1);
                else {
                    v = Math.min(v, Math.min(d[i - 1], d[i - cw]) + 1);
                    v = Math.min(v, Math.min(d[i - cw - 1], d[i - cw + 1]) + s);
                }
                d[i] = v;
            }
        }
        for (int y = ch - 1; y >= 0; y--) {
            for (int x = cw - 1, i = y * cw + x; x >= 0; x--, i--) {
                float v = d[i];
                if (v == 0) continue;
                if (x == 0 || y == ch - 1 || x == cw - 1) v = Math.min(v, 1);
                else {
                    v = Math.min(v, Math.min(d[i + 1], d[i + cw]) + 1);
                    v = Math.min(v, Math.min(d[i + cw + 1], d[i + cw - 1]) + s);
                }
                d[i] = v;
            }
        }
        return d;
    }

    private void paint(Ball b) {
        double weight = 1e-6, r = 0, g = 0, bl = 0;
        int n = 0, white = 0, dark = 0, reach = (int) (0.75 * b.r);
        for (int y = -reach; y <= reach; y++) {
            for (int x = -reach; x <= reach; x++) {
                if (x * x + y * y > reach * reach) continue;
                int c = at((int) b.x + x, (int) b.y + y);
                int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
                n++;
                if (isWhite(c)) white++;
                if (Math.max(cr, Math.max(cg, cb)) < 75) dark++;
                double k = Math.max(cr, Math.max(cg, cb)) - Math.min(cr, Math.min(cg, cb));
                weight += k;
                r += k * cr;
                g += k * cg;
                bl += k * cb;
            }
        }
        b.white = (double) white / n;
        int cr = (int) (r / weight), cg = (int) (g / weight), cb = (int) (bl / weight);
        // A black ball's own colour would not show up as a line on the cloth.
        boolean grey = Math.max(cr, Math.max(cg, cb)) < 110 || weight / n < 40;
        b.dark = (double) dark / n;
        int pale = 0, all = 0, rim = (int) (0.9 * b.r);
        int cx = (int) Math.round(b.x), cy = (int) Math.round(b.y);
        List<double[]> lines = linesAcross(b);
        for (int y = -rim; y <= rim; y++) {
            for (int x = -rim; x <= rim; x++) {
                if (x * x + y * y > rim * rim) continue;
                boolean covered = false;
                for (double[] l : lines) {
                    covered |= Math.abs(l[0] * y - l[1] * x - l[2]) < 0.28 * b.r;
                }
                if (covered) continue;
                all++;
                if (isWhite(at(cx + x, cy + y))) pale++;
            }
        }
        if (all == 0) all = 1;
        int light = 0, disc = 0, edge = 0, edgeLight = 0, colored = 0;
        double hr = 0, hg = 0, hb = 0;
        for (int y = -rim; y <= rim; y++) {
            for (int x = -rim; x <= rim; x++) {
                if (x * x + y * y > rim * rim) continue;
                disc++;
                int c = at(cx + x, cy + y), max = Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
                int min = Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255));
                boolean pale2 = max > 110 && max - min < 0.3 * max, outer = x * x + y * y > 0.49 * b.r * b.r;
                if (outer) edge++;
                if (outer && pale2) edgeLight++;
                if (max > 125 && max - min < 0.24 * max) light++;
                if (max > 60 && max - min > 0.45 * max) {
                    colored++;
                    hr += c >> 16 & 255;
                    hg += c >> 8 & 255;
                    hb += c & 255;
                }
            }
        }
        b.light = (double) light / disc;
        b.colored = (double) colored / disc;
        double strongest = Math.max(hr, Math.max(hg, hb));
        if (colored > 0.02 * disc) b.hue = new double[] {hr / strongest, hg / strongest, hb / strongest, strongest / colored / 255};
        int pairs = 0;
        for (int i = 0; i < 60; i++) {
            double ex = 0.82 * b.r * Math.cos(Math.PI * i / 60), ey = 0.82 * b.r * Math.sin(Math.PI * i / 60);
            if (paleAt(b.x + ex, b.y + ey) && paleAt(b.x - ex, b.y - ey)) pairs++;
        }
        b.caps = pairs / 60.0;
        b.rim = (double) edgeLight / Math.max(1, edge);
        b.pale = (double) pale / all;
        b.color = grey ? 0xFFB8BECC
                : 0xFF000000 | cr << 16 | cg << 8 | cb;
    }

    /**
     * Thin white lines that run on outside the ball: the game's aiming lines, not the ball's own
     * white. Each is a unit direction and its offset from the centre.
     */
    private List<double[]> linesAcross(Ball b) {
        List<double[]> lines = new ArrayList<>();
        for (int i = 0; i < 120; i++) {
            double a = 2 * Math.PI * i / 120, dx = Math.cos(a), dy = Math.sin(a);
            for (double o = -0.9; o <= 0.91; o += 0.1) {
                int on = 0, beside = 0, n = 0;
                for (double t = 1.15; t <= 1.75; t += 0.06) {
                    n++;
                    if (whiteAt(b, dx, dy, t, o)) on++;
                    if (whiteAt(b, dx, dy, t, o - 0.45)) beside++;
                    if (whiteAt(b, dx, dy, t, o + 0.45)) beside++;
                }
                if (on >= 0.9 * n && beside <= 0.3 * n) lines.add(new double[] {dx, dy, o * b.r});
            }
        }
        return lines;
    }

    private boolean whiteAt(Ball b, double dx, double dy, double along, double across) {
        return isWhite(at((int) Math.round(b.x + b.r * (along * dx - across * dy)),
                (int) Math.round(b.y + b.r * (along * dy + across * dx))));
    }

    private void findAim(Ball cue) {
        double stick = taught != null && taught.knowsStick() ? taught.stick(px, new double[] {cue.x, cue.y}, hint) : Double.NaN;
        if (Double.isNaN(stick)) stick = findStick(cue);
        if (!Double.isNaN(stickWay) && !(Math.cos(stick - stickWay) > 0.95)) stick = stickWay;
        stickSeen = !Double.isNaN(stick);
        // Another look all around follows.
        if (!stickSeen && !Double.isNaN(hint)) return;
        if (Double.isNaN(stick)) {
            findWhite(cue, 0, Math.PI, false);
            // The thicker of two opposite white strokes is the cue itself, or the gap to its tip; one
            // alone is the cue if it is thick. Then the shot goes the other way.
            if (aim != null && !guideIsWhite) {
                double here = strokeWidth(cue, aim), there = strokeWidth(cue, new double[] {-aim[0], -aim[1]});
                if (there > 0.12 && there < 0.9 ? here > there : here > 0.5) aim = new double[] {-aim[0], -aim[1]};
            }
            if (aim == null) findAnyLine(cue);
        } else {
            // Both the stick and the game's white line ahead of it show the aim; the longer one shows
            // it more precisely.
            findWhite(cue, stick + Math.PI, Math.toRadians(4), false);
            double line = fitted;
            stick = refine(cue, stick, WOOD);
            if (aim == null || fitted > line) aim = new double[] {-Math.cos(stick), -Math.sin(stick)};
        }
    }

    /** How wide the white is along this direction, in ball radii. */
    private double strokeWidth(Ball cue, double[] d) {
        int hit = 0, n = 0;
        for (double t = 1.6; t <= 4; t += 0.1) {
            n++;
            for (double o = -0.8; o <= 0.8; o += 0.05) if (whiteAt(cue, d[0], d[1], t, o)) hit++;
        }
        return 0.05 * hit / n;
    }

    /**
     * For games with other colours: whatever long thin thing starts at the cue ball and is not cloth.
     * The thicker of two opposite ones is the cue; a single one is the cue only if it is thick.
     */
    private void findAnyLine(Ball cue) {
        int steps = 1440;
        double[] length = new double[steps], width = new double[steps];
        int best = -1;
        for (int i = 0; i < steps; i++) {
            double a = 2 * Math.PI * i / steps, dx = Math.cos(a), dy = Math.sin(a), sum = 0;
            int hits = 0, misses = 0;
            for (double t = 1.35; t <= 14 && misses < 14; t += 0.1) {
                double x = cue.x + cue.r * t * dx, y = cue.y + cue.r * t * dy;
                if (x < left || y < top || x >= left + cw || y >= top + ch) break;
                double wide = 0;
                if (solidAt(x, y)) {
                    for (double o = 0.06; o <= 0.9 && solidAt(x - o * cue.r * dy, y + o * cue.r * dx); o += 0.06) wide += 0.06;
                    for (double o = 0.06; o <= 0.9 && solidAt(x + o * cue.r * dy, y - o * cue.r * dx); o += 0.06) wide += 0.06;
                    wide += 0.06;
                }
                // Wider than any cue: a ball.
                if (wide > 0 && wide < 0.95) {
                    hits++;
                    sum += wide;
                    misses = 0;
                } else {
                    misses++;
                }
            }
            length[i] = hits;
            width[i] = hits == 0 ? 0 : sum / hits;
            if (hits >= 20 && (best < 0 || hits > length[best])) best = i;
        }
        if (best < 0) return;
        double a = middle(length, best, steps);
        int other = -1;
        for (int k = -steps / 90; k <= steps / 90; k++) {
            int i = Math.floorMod((int) Math.round(a / (2 * Math.PI) * steps) + steps / 2 + k, steps);
            if (length[i] >= 15 && (other < 0 || length[i] > length[other])) other = i;
        }
        boolean behind = other >= 0 ? width[best] > width[other] : width[best] > 0.38;
        a = refine(cue, a, SOLID);
        aim = new double[] {behind ? -Math.cos(a) : Math.cos(a), behind ? -Math.sin(a) : Math.sin(a)};
    }

    /** The middle of the directions around the best that are nearly as good. */
    private static double middle(double[] length, int best, int steps) {
        int lo = 0, hi = 0;
        while (lo > -30 && length[Math.floorMod(best + lo - 1, steps)] >= 0.9 * length[best]) lo--;
        while (hi < 30 && length[Math.floorMod(best + hi + 1, steps)] >= 0.9 * length[best]) hi++;
        return 2 * Math.PI * (best + (lo + hi) / 2.0) / steps;
    }

    private boolean solidAt(double x, double y) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        return taught == null ? !likeCloth(at(ix, iy), cloth) : !taught.bare(ix, iy, at(ix, iy));
    }

    /** Direction from the cue ball in which a wooden cue lies, or NaN. */
    private double findStick(Ball cue) {
        int best = 0, first = 0, last = 0, steps = 1440;
        int[] runs = new int[steps];
        for (int i = 0; i < steps; i++) {
            double a = 2 * Math.PI * i / steps, dx = Math.cos(a), dy = Math.sin(a);
            if (!expected(a)) continue;
            int run = 0, longest = 0;
            for (double t = 1.2; t <= 22; t += 0.15) {
                // All of a cue's width, as a drawn line can be this colour too.
                boolean wood = true;
                for (double o = -0.14; o <= 0.15 && wood; o += 0.14) {
                    wood = isWood(at((int) Math.round(cue.x + cue.r * (t * dx - o * dy)),
                            (int) Math.round(cue.y + cue.r * (t * dy + o * dx))));
                }
                run = wood ? run + 1 : 0;
                longest = Math.max(longest, run);
            }
            runs[i] = longest;
        }
        for (int i = 0; i < steps; i++) {
            // A cue lies on one side only; a line may pass right through.
            boolean through = false;
            for (int k = -4; k <= 4; k++) through |= runs[(i + steps / 2 + k + steps) % steps] > 15;
            if (through) continue;
            if (runs[i] > best) {
                best = runs[i];
                first = i;
            }
            if (runs[i] == best) last = i;
        }
        // Six radii: three balls in a row would be needed to look like that.
        if (best < 40) return Double.NaN;
        return 2 * Math.PI * (last - first < steps / 20 ? (first + last) / 2.0 : first) / steps;
    }

    private static boolean isWood(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return r > 130 && r > g + 25 && g > b + 20 && b > 35;
    }

    /**
     * Finds a white line from the cue ball within spread of the given angle. Behind the ball it is
     * the cue, or the gap to its tip; ahead of it, the game's own aiming line.
     */
    private void findWhite(Ball cue, double around, double spread, boolean behind) {
        // Follow each direction until the white ends: the longest run is the most precise one.
        int best = 0, first = 0, last = 0, steps = 2880;
        for (int i = 0; i < steps; i++) {
            double a = 2 * Math.PI * i / steps, dx = Math.cos(a), dy = Math.sin(a);
            if (Math.abs(Math.atan2(Math.sin(a - around), Math.cos(a - around))) > spread) continue;
            int hit = 0, misses = 0;
            for (double t = 1.5; t <= 20 && misses < 15; t += 0.1) {
                int before = hit;
                for (double o = -0.2; o <= 0.2; o += 0.1) {
                    if (isWhite(at((int) Math.round(cue.x + cue.r * (t * dx - o * dy)),
                            (int) Math.round(cue.y + cue.r * (t * dy + o * dx))))) hit++;
                }
                misses = hit == before ? misses + 1 : 0;
            }
            if (hit > best) {
                best = hit;
                first = i;
            }
            if (hit == best) last = i;
        }
        // At least two ball radii of solid white, or rather more of a thin line.
        if (best < (behind ? 100 : 45)) return;
        double a = 2 * Math.PI * (last - first < steps / 20 ? (first + last) / 2.0 : first) / steps;
        a = refine(cue, a, WHITE);
        int way = behind ? -1 : 1;
        aim = new double[] {way * Math.cos(a), way * Math.sin(a)};
    }

    /** Fits a line through the middle of the stroke of this kind near this angle; its slope is the aim. */
    /** The slope of the line through these points, minding not those that stray from the rest. */
    private static double slope(double[] x, double[] y, int n, double stray) {
        double slope = 0, base = 0;
        for (int round = 0; round < 4; round++) {
            double limit = round == 0 ? 1e9 : Math.max(stray, stray * (8 >> round)), sx = 0, sy = 0, sxx = 0, sxy = 0;
            int used = 0;
            for (int i = 0; i < n; i++) {
                if (Math.abs(y[i] - base - slope * x[i]) > limit) continue;
                used++;
                sx += x[i];
                sy += y[i];
                sxx += x[i] * x[i];
                sxy += x[i] * y[i];
            }
            if (used < 0.4 * n || used < 3) break;
            slope = (used * sxy - sx * sy) / (used * sxx - sx * sx);
            base = (sy - slope * sx) / used;
        }
        return slope;
    }

    private double refine(Ball cue, double a, int kind) {
        fitted = 0;
        double reach = (kind == WHITE ? 20 : 34) * cue.r, band = (kind == WHITE ? 0.5 : 0.8) * cue.r;
        double widest = (kind == WHITE ? 0.6 : 1.1) * cue.r, gap = (kind == WHITE ? 0.4 : 1) * cue.r;
        for (int pass = 0; pass < 2; pass++) {
            double dx = Math.cos(a), dy = Math.sin(a);
            double[] ts = new double[(int) reach + 2], os = new double[ts.length];
            int misses = 0, count = 0;
            for (double t = 1.4 * cue.r; t <= reach && misses < gap; t += 1) {
                double off = 0, sum = 0;
                int n = 0;
                for (double o = -band; o <= band; o += 0.25) {
                    double x = cue.x + t * dx - o * dy, y = cue.y + t * dy + o * dx;
                    double k = kind == WHITE ? whiteness(x, y) : kind == SOLID ? solidAt(x, y) ? 1 : 0
                            : taught != null && taught.knowsStick() ? taught.stickAt(px, x, y) ? 1 : 0
                            : isWood(at((int) Math.round(x), (int) Math.round(y))) ? 1 : 0;
                    off += k * o;
                    sum += k;
                    if (k > 0.5) n++;
                }
                misses = n > 0 ? 0 : count > 0 || t > 6 * cue.r ? misses + 1 : 0;
                // Wider than a line: a ring or a ball at its end. What leaves that goes another way.
                if (kind == WHITE && n * 0.25 > widest && count > 3 * cue.r) break;
                if (n == 0 || n * 0.25 > widest) continue;
                ts[count] = t;
                os[count++] = off / sum;
            }
            // Too short to have a slope of its own.
            if (count < 2 * cue.r) return a;
            fitted = count;
            a += Math.atan(slope(ts, os, count, 0.1 * cue.r));
        }
        return a;
    }

    private boolean paleAt(double x, double y) {
        int c = at((int) Math.round(x), (int) Math.round(y));
        int max = Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
        return max > 95 && max - Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)) < 0.3 * max;
    }

    /** How white it is between pixels, 0..1, so that a soft edge is placed finely. */
    private double whiteness(double x, double y) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double fx = x - ix, fy = y - iy, sum = 0;
        for (int i = 0; i < 4; i++) {
            int c = at(ix + (i & 1), iy + (i >> 1));
            int least = Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255));
            sum += ((i & 1) == 0 ? 1 - fx : fx) * (i < 2 ? 1 - fy : fy) * Math.max(0, least - 90) / 165.0;
        }
        return sum;
    }

    /**
     * Which balls are striped. White on two opposite edges settles it. Otherwise, as each colour comes
     * twice, the one of two alike showing more white is the stripe; without its twin a ball is judged
     * by where the widest gap between all the balls lies.
     */
    boolean[] stripes() {
        int n = balls.size(), first = cueFound ? 1 : 0;
        boolean[] out = new boolean[n];
        double[] white = new double[n];
        List<Double> sorted = new ArrayList<>();
        for (int i = first; i < n; i++) {
            Ball b = balls.get(i);
            white[i] = whiteness(b);
            if (!b.black) sorted.add(white[i]);
        }
        sorted.sort(null);
        double limit = 0.28, widest = 0;
        for (int i = 1; i < sorted.size(); i++) {
            double lo = Math.max(0.05, sorted.get(i - 1)), hi = Math.min(0.42, sorted.get(i));
            if (hi - lo > widest) {
                widest = hi - lo;
                limit = (lo + hi) / 2;
            }
        }
        // No clear gap: numbers on the solid balls blur it.
        if (widest < 0.15) limit = 0.26;
        for (int i = first; i < n; i++) {
            Ball b = balls.get(i);
            if (b.black) continue;
            int twin = twin(i);
            if (b.caps > 0.06) out[i] = true;
            else if (twin >= 0 && Math.abs(white[i] - white[twin]) > 0.02) out[i] = white[i] > white[twin];
            else out[i] = white[i] > limit;
        }
        return out;
    }

    private static double whiteness(Ball b) {
        return 0.5 * b.light + 0.5 * b.rim + 3 * b.caps;
    }

    double[] whiteness() {
        return balls.stream().mapToDouble(Detector::whiteness).toArray();
    }

    /** The other ball of the same colour, or -1. */
    int twin(int i) {
        int twin = -1;
        double near = 0.12;
        for (int j = cueFound ? 1 : 0; j < balls.size(); j++) {
            if (j == i || balls.get(j).black) continue;
            double d = apart(balls.get(i).hue, balls.get(j).hue);
            if (d < near) {
                near = d;
                twin = j;
            }
        }
        return twin;
    }

    /** How different two balls' colours are; large if one shows none. */
    static double apart(double[] a, double[] b) {
        if (a == null || b == null) return 9;
        double d = 0.25 * Math.abs(a[3] - b[3]);
        for (int k = 0; k < 3; k++) d += Math.abs(a[k] - b[k]);
        return d;
    }

    private int at(int x, int y) {
        return x < 0 || y < 0 || x >= w || y >= h ? 0 : px[y * w + x];
    }

    static boolean isWhite(int c) {
        return Math.min(c >> 16 & 255, Math.min(c >> 8 & 255, c & 255)) > 185;
    }
}
