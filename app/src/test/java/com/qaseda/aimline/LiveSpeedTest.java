package com.qaseda.aimline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;

import com.qaseda.billiards.RealGame;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import com.qaseda.engine.Sim;

import java.util.ArrayList;
import java.util.List;

/** How long the live lines take for a picture, and how closely they keep to a cue that never rests. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1200dp-h540dp-land-xhdpi")
public class LiveSpeedTest {
    private static final int W = 2400, H = 1080;

    @Test public void readsQuickly() {
        RealGame game = new RealGame(RuntimeEnvironment.getApplication());
        game.view().layout(0, 0, W, H);
        game.start(true, 1);
        for (int i = 0; i < 200; i++) game.tick();
        game.scatter();
        game.tick();
        Model model = new Model();
        int[] px = new int[W * H];
        picture(game, px);
        LiveReader eyes = new LiveReader(model, model.prepare(px, W, H));
        eyes.read(px, W, H, null, 4, 1);
        LinesView lines = new LinesView(RuntimeEnvironment.getApplication(), model);
        lines.layout(0, 0, W, H);
        Canvas screen = new Canvas(Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888));
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2, worst = 0;
        long mask = 0, read = 0, sim = 0;
        int n = 0, aimed = 0, guides = 0;
        game.touch(0, ox + k * 1100, oy + k * 300);
        for (int i = 0; i < 90; i++) {
            game.touch(2, ox + k * (1100 - 2 * i), oy + k * (300 + 3 * i));
            game.tick();
            int[] to = eyes.buffer(W * H);
            picture(game, to);
            long t0 = System.nanoTime();
            boolean[] covered = lines.covered(W, H, android.os.SystemClock.uptimeMillis());
            long t1 = System.nanoTime();
            LiveReader.Reading r = eyes.read(to, W, H, covered, LinesView.MASK_SCALE, 17 * i + 20);
            long t2 = System.nanoTime();
            if (r.seen == null || r.seen.aim == null) continue;
            aimed++;
            Model m = new Model();
            m.copy(model);
            m.apply(r.seen, W, H);
            java.util.List<com.qaseda.engine.Sim.Track> way = m.shot(W, H).get();
            long t3 = System.nanoTime();
            lines.present(m, ThreeLines.of(way, m.left() * W, m.top() * H, m.right() * W, m.bottom() * H, r.seen.radius, false), r.guide);
            guides += r.guide ? 1 : 0;
            lines.draw(screen);
            android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 16);
            double off = Math.toDegrees(Math.atan2(r.seen.aim[1], r.seen.aim[0]) - game.angle());
            worst = Math.max(worst, Math.abs(Math.atan2(Math.sin(Math.toRadians(off)), Math.cos(Math.toRadians(off)))) * 57.3);
            if (i < 40) continue;
            n++;
            mask += t1 - t0;
            read += t2 - t1;
            sim += t3 - t2;
        }
        System.out.printf("live speed: mask %.1f, read %.1f, lines %.1f ms a picture; aim seen in %d/90, off by up to %.2f%n",
                mask / 1e6 / n, read / 1e6 / n, sim / 1e6 / n, aimed, worst);
        assertTrue("guide seen " + guides, guides >= 80);
        assertTrue(aimed >= 88);
        assertTrue("worst " + worst, worst < 0.4);
    }

    /** A shot played by hand is told apart from everything else: how the balls lay, and with what it was played. */
    @Test public void noticesHowAShotWasPlayed() {
        RealGame game = new RealGame(RuntimeEnvironment.getApplication());
        game.view().layout(0, 0, W, H);
        game.start(true, 1);
        for (int i = 0; i < 250; i++) game.tick();
        game.scatter();
        game.tick();
        Model model = new Model();
        int[] px = new int[W * H];
        picture(game, px);
        LiveReader eyes = new LiveReader(model, model.prepare(px, W, H));
        eyes.read(px, W, H, null, 4, 1);
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
        long at = 100;
        game.spin(0.5, -0.4);
        game.touch(0, ox + k * 1100, oy + k * 300);
        game.touch(2, ox + k * 1000, oy + k * 420);
        game.touch(1, ox + k * 1000, oy + k * 420);
        double aim = 0;
        game.touch(0, ox + k * 147, oy + k * 270);
        for (int i = 1; i <= 8; i++) {
            game.touch(2, ox + k * 147, oy + k * (270 + 30 * i));
            game.tick();
            picture(game, px = eyes.buffer(W * H));
            LiveReader.Reading r = eyes.read(px, W, H, null, 4, at += 17);
            assertTrue(r.played == null);
            aim = game.angle();
        }
        double power = game.power();
        game.touch(1, ox + k * 147, oy + k * 510);
        LiveReader.Reading r = null;
        for (int i = 0; i < 700 && (r == null || r.played == null); i++) {
            game.tick();
            at += 17;
            if (i % 5 != 0) continue;
            picture(game, px = eyes.buffer(W * H));
            r = eyes.read(px, W, H, null, 4, at);
        }
        assertTrue("noticed", r != null && r.played != null);
        System.out.printf("live shot: angle %.2f (%.2f) power %.2f (%.2f) spin %.2f %.2f (0.50 -0.40)%n", Math.toDegrees(r.played[0]),
                Math.toDegrees(aim), r.played[1], power, r.played[2], r.played[3]);
        assertEquals(aim, r.played[0], 0.01);
        assertEquals(power, r.played[1], 0.06);
        assertEquals(0.5, r.played[2], 0.06);
        assertEquals(-0.4, r.played[3], 0.06);
        assertEquals(15, r.before.balls.size());
    }

    /** What counts is where the ball that is hit goes: a hair's breadth at the cue is a ball's width there. */
    @Test public void sendsTheOtherBallWhereItGoes() throws Exception {
        RealGame game = new RealGame(RuntimeEnvironment.getApplication());
        game.view().layout(0, 0, W, H);
        game.start(true, 1);
        for (int i = 0; i < 250; i++) game.tick();
        game.scatter();
        game.tick();
        Model model = new Model();
        int[] px = new int[W * H];
        picture(game, px);
        LiveReader eyes = new LiveReader(model, model.prepare(px, W, H));
        LiveReader.Reading r = eyes.read(px, W, H, null, 4, 1);
        LinesView lines = new LinesView(RuntimeEnvironment.getApplication(), model);
        lines.layout(0, 0, W, H);
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
        List<Double> misses = new ArrayList<>(), touch = new ArrayList<>(), cushion = new ArrayList<>();
        double measured = 0;
        java.util.Random random = new java.util.Random(8);
        for (int i = 0; i < 40; i++) {
            game.touch(0, ox + k * 1100, oy + k * 300);
            game.touch(2, ox + k * (600 + 800 * random.nextDouble()), oy + k * (220 + 450 * random.nextDouble()));
            game.touch(1, ox + k * 1100, oy + k * 300);
            game.tick();
            List<Sim.Track> way = null;
            Bitmap b = null;
            // Twice, so that the second look is at a table with our own lines on it.
            for (int look = 0; look < 2; look++) {
                b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                game.view().draw(c);
                if (way != null) lines.draw(c);
                b.getPixels(px = eyes.buffer(W * H), 0, W, 0, 0, W, H);
                android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 300);
                r = eyes.read(px, W, H, way == null ? null : lines.covered(W, H, android.os.SystemClock.uptimeMillis() - 200), LinesView.MASK_SCALE, 100 + 300 * i + 20 * look);
                Model m = new Model();
                m.copy(model);
                m.apply(r.seen, W, H);
                m.power = 1;
                way = ThreeLines.of(m.shot(W, H).get(), m.left() * W, m.top() * H, m.right() * W, m.bottom() * H, r.seen.radius, false);
                lines.present(m, way, r.guide);
            }
            if (i == 5) {
                Canvas c = new Canvas(b);
                game.view().draw(c);
                lines.draw(c);
                try (java.io.FileOutputStream o = new java.io.FileOutputStream("build/preview-three.png")) {
                    b.compress(Bitmap.CompressFormat.PNG, 100, o);
                }
            }
            if (way.size() < 2) continue;
            // The truth, from the game's own numbers.
            double a = game.angle(), px0 = game.match().pos[0][0], py0 = game.match().pos[0][1], near = 1e9, real = 0;
            for (int q = 1; q < 16; q++) {
                double x = game.match().pos[q][0] - px0, y = game.match().pos[q][1] - py0;
                double along = x * Math.cos(a) + y * Math.sin(a), off = x * Math.sin(a) - y * Math.cos(a), two = 2 * com.qaseda.engine.Match.R;
                if (along <= 0 || Math.abs(off) >= two) continue;
                double d = along - Math.sqrt(two * two - off * off);
                if (d >= near) continue;
                near = d;
                real = Math.atan2(y - d * Math.sin(a), x - d * Math.cos(a));
            }
            // Off a cushion first: another matter.
            if (near > 1e8) continue;
            double[] p = way.get(1).points.get(0), e = way.get(1).points.get(1);
            double drawn = Math.atan2(e[1] - p[1], e[0] - p[0]), miss = Math.toDegrees(Math.abs(Math.atan2(Math.sin(drawn - real), Math.cos(drawn - real))));
            misses.add(miss);
            if (r.touch > 0) measured = 254 * r.touch;
            // Against what the game itself works out for the hardest shot: where the balls meet, and where the other one first turns.
            List<Sim.Track> real2 = game.match().simulate(a, 1, 0, 0, false).result.tracks;
            double[] meet = {px0 + near * Math.cos(a), py0 + near * Math.sin(a)};
            touch.add(nearest(way.get(0), ox + k * (360 + 1.153 * meet[0]), oy + k * (203 + 1.153 * meet[1])));
            Sim.Track other = null;
            double close = 1e9;
            for (Sim.Track t : real2) {
                double far = Math.hypot(t.points.get(0)[0] - meet[0], t.points.get(0)[1] - meet[1]);
                if (t.ball != 0 && far < close) {
                    close = far;
                    other = t;
                }
            }
            double[] turn = other.points.get(1);
            for (int q = 1; q < other.points.size() - 1; q++) {
                double[] u = other.points.get(q - 1), v = other.points.get(q), w2 = other.points.get(q + 1);
                turn = v;
                if (Math.abs(Math.sin(Math.atan2(w2[1] - v[1], w2[0] - v[0]) - Math.atan2(v[1] - u[1], v[0] - u[0]))) > 0.1) break;
            }
            cushion.add(nearest(way.get(1), ox + k * (360 + 1.153 * turn[0]), oy + k * (203 + 1.153 * turn[1])));
        }
        misses.sort(null);
        int n = misses.size();
        System.out.printf("live target: the other ball's line is off by %.2f degrees in the middle, %.2f in nine of ten, of %d shots%n",
                misses.get(n / 2), misses.get(n * 9 / 10), n);
        touch.sort(null);
        cushion.sort(null);
        System.out.printf("live places: balls %.2f big when they touch (game %.2f); line past the real meeting point by %.1f px (nine of ten %.1f), past the real first turn by %.1f (%.1f)%n",
                measured, 254 * com.qaseda.engine.Match.R / 1000, touch.get(n / 2), touch.get(n * 9 / 10), cushion.get(n / 2), cushion.get(n * 9 / 10));
        assertEquals(254 * com.qaseda.engine.Match.R / 1000, measured, 0.1);
        assertTrue(touch.get(n * 9 / 10) < 3);
        assertTrue(cushion.get(n / 2) < 8);
        assertTrue(n > 15);
        assertTrue(misses.get(n / 2) < 0.8);
        // Where the ball is only just grazed, no picture can tell whether it is hit at all.
        assertTrue(misses.get(n * 9 / 10) < 1.6);
    }

    private static double nearest(Sim.Track t, double x, double y) {
        double best = 1e9;
        for (int i = 1; i < t.points.size(); i++) {
            double[] a = t.points.get(i - 1), b = t.points.get(i);
            double dx = b[0] - a[0], dy = b[1] - a[1], u = Math.max(0, Math.min(1, ((x - a[0]) * dx + (y - a[1]) * dy) / Math.max(1e-9, dx * dx + dy * dy)));
            best = Math.min(best, Math.hypot(a[0] + u * dx - x, a[1] + u * dy - y));
        }
        return best;
    }

    /** Words that pop up over the table are not taken for balls. */
    @Test public void wordsOverTheTableAreNoBalls() {
        RealGame game = new RealGame(RuntimeEnvironment.getApplication());
        game.view().layout(0, 0, W, H);
        game.start(true, 1);
        for (int i = 0; i < 250; i++) game.tick();
        game.scatter();
        game.tick();
        Model model = new Model();
        int[] px = new int[W * H];
        picture(game, px);
        LiveReader eyes = new LiveReader(model, model.prepare(px, W, H));
        LiveReader.Reading first = eyes.read(px, W, H, null, 4, 1);
        assertEquals(16, first.seen.balls.size());
        double[] aim = first.seen.aim;
        for (int i = 0; i < 12; i++) {
            Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            game.view().draw(c);
            android.graphics.Paint p = new android.graphics.Paint(1);
            if (i < 8) {
                p.setColor(0xDC101628);
                c.drawRoundRect(947, 362 + 10 * (i % 3), 1455, 454 + 10 * (i % 3), 46, 46, p);
                p.setColor(0xFFFFFFFF);
                p.setTextSize(50);
                c.drawText("YOUR TURN 888", 1010, 425 + 10 * (i % 3), p);
            }
            b.getPixels(px = eyes.buffer(W * H), 0, W, 0, 0, W, H);
            LiveReader.Reading r = eyes.read(px, W, H, null, 4, 100 + 17 * i);
            assertTrue("balls " + r.seen.balls.size() + " in " + i, r.moving || r.seen.balls.size() == 16);
            if (!r.moving && r.seen.aim != null) assertEquals(aim[1], r.seen.aim[1], 0.002);
            if (i == 11) assertTrue(!r.moving);
        }
    }

    /** In a game whose spin works differently, a few shots with spin set the lines right. */
    @Test public void learnsHowSpinWorks() {
        java.util.Random r = new java.util.Random(4);
        com.qaseda.engine.Learner learner = new com.qaseda.engine.Learner();
        com.qaseda.engine.Planner.Scene game = new com.qaseda.engine.Planner.Scene();
        game.maxSpeed = 3.2;
        com.qaseda.engine.Sim.Physics real = new com.qaseda.engine.Sim.Physics();
        real.side = 0.5;
        double first = 0, last = 0;
        for (int shot = 0; shot < 16; shot++) {
            com.qaseda.engine.Planner.Scene a = new com.qaseda.engine.Planner.Scene(), b = new com.qaseda.engine.Planner.Scene();
            a.right = 1153;
            a.bottom = 536;
            a.r = 20;
            a.cue = new double[] {150 + 200 * r.nextDouble(), 100 + 300 * r.nextDouble()};
            a.balls.add(new double[] {600 + 100 * r.nextDouble(), 100 + 300 * r.nextDouble()});
            a.balls.add(new double[] {900 + 100 * r.nextDouble(), 100 + 300 * r.nextDouble()});
            double angle = 2 * Math.PI * r.nextDouble(), power = 0.3 + 0.5 * r.nextDouble();
            double sx = 1.6 * r.nextDouble() - 0.8, sy = 1.2 * r.nextDouble() - 0.6;
            double[][] balls = {a.cue, a.balls.get(0), a.balls.get(1)};
            double[][] end = balls.clone(), drawn = balls.clone();
            for (com.qaseda.engine.Sim.Track t : com.qaseda.engine.Sim.play(0, 0, 1153, 536, 20, balls, Math.cos(angle), Math.sin(angle),
                    power * 3.2, 1.3 * sx, 1.3 * sy, false, real).tracks) end[t.ball] = t.end();
            for (com.qaseda.engine.Sim.Track t : com.qaseda.engine.Sim.play(0, 0, 1153, 536, 20, balls, Math.cos(angle), Math.sin(angle),
                    game.speed(power), game.spin * sx, game.spin * sy, false, game.physics).tracks) drawn[t.ball] = t.end();
            if (end[0][0] < 15 || end[0][0] > 1138 || end[0][1] < 15 || end[0][1] > 521) {
                shot--;
                continue;
            }
            double off = Math.min(400, Math.hypot(end[0][0] - drawn[0][0], end[0][1] - drawn[0][1]));
            if (shot < 5) first += off / 5;
            if (shot >= 8) last += off / 8;
            b.cue = end[0];
            b.balls.add(end[1]);
            b.balls.add(end[2]);
            learner.add(a, angle, power, sx, sy, b);
            learner.fit(game, 400);
        }
        System.out.printf("live spin: cue ball ends %.0f px off at first, %.0f later; side %.2f (0.50), spin %.2f (1.30)%n",
                first, last, game.physics.side, game.spin);
        assertTrue(last < 0.5 * first);
    }

    private static void picture(RealGame game, int[] px) {
        Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        game.view().draw(new Canvas(b));
        b.getPixels(px, 0, W, 0, 0, W, H);
        b.recycle();
    }

    /** A finger turns the cue, slows, rests and turns back; lines reach the screen 50 ms after the picture. */
    @Test public void keepsUpWithTheCue() {
        int late = 50;
        double plain = 0, led = 0, over = 0, rest = 0;
        int n = 0;
        ArrayList<double[]> shown = new ArrayList<>();
        Lead lead = new Lead();
        java.util.Random r = new java.util.Random(1);
        for (int t = 1000; t < 9000; t += 16 + r.nextInt(2)) {
            double read = aim(t) + Math.toRadians(0.02) * r.nextGaussian();
            shown.add(new double[] {t + late, lead.next(read, t, t + late), read});
        }
        for (double[] s : shown) {
            double real = aim(s[0]);
            plain += Math.abs(s[2] - real);
            led += Math.abs(s[1] - real);
            over = Math.max(over, Math.abs(s[1] - real));
            if (aim(s[0] - 200) == real) rest = Math.max(rest, Math.abs(s[1] - real));
            n++;
        }
        System.out.printf("live lead: off by %.3f degrees without, %.3f with, %.2f at most, %.3f at rest%n",
                Math.toDegrees(plain / n), Math.toDegrees(led / n), Math.toDegrees(over), Math.toDegrees(rest));
        assertTrue(led < 0.5 * plain);
        assertTrue(Math.toDegrees(rest) < 0.15);
        assertEquals(1, new Lead().next(1, 5, 90), 0);
    }

    private static double aim(double t) {
        double p = t % 2000;
        // 40 degrees there, a rest, and back again.
        double there = p < 800 ? (1 - Math.cos(Math.PI * p / 800)) / 2 : p < 1200 ? 1 : (1 + Math.cos(Math.PI * (p - 1200) / 800)) / 2;
        return Math.toRadians(40) * there;
    }
}
