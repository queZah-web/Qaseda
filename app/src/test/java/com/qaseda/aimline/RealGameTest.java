package com.qaseda.aimline;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import com.qaseda.billiards.RealGame;
import com.qaseda.engine.Planner;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Plays a whole real game knowing only what the phone would give: its pixels, and touches on it. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w1000dp-h450dp-land-xhdpi")
public class RealGameTest {
    private static final int W = 2000, H = 900;

    private static class Phone implements AutoPlayer.Port {
        final RealGame game = new RealGame(RuntimeEnvironment.getApplication());
        final View v = game.view();
        final Bitmap shot = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        final Model model = new Model();
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final String name;
        /** The phone is held upright, showing the game lying on its side. */
        boolean upright;
        /** Other colours and a chequered cloth, which nothing but being taught could prepare for. */
        boolean strange, practice = true;
        long clock;
        int shots, aimed, aiming, looks;
        double worst;
        int named, namedRight, notMine, drags, wrongCue, miscounted, kinds, kindsRight, groups, groupsRight;
        AutoPlayer.End end;
        double[] power;

        Phone(String name) {
            this.name = name;
            Robolectric.buildActivity(android.app.Activity.class).setup().get().setContentView(v);
            shadowOf(Looper.getMainLooper()).idle();
            v.layout(0, 0, W, H);
        }

        int[] pixels() {
            v.draw(new Canvas(shot));
            int[] px = new int[W * H];
            shot.getPixels(px, 0, W, 0, 0, W, H);
            if (strange) {
                for (int i = 0; i < px.length; i++) {
                    int c = px[i], x = i % W, y = i / W;
                    double k = (x / 55 + y / 55) % 2 == 0 ? 1 : 0.82;
                    px[i] = 0xFF000000 | (int) (k * (c >> 8 & 255)) << 16 | (int) (k * (c & 255)) << 8 | (int) (k * (c >> 16 & 255));
                }
            }
            return px;
        }

        static double turn(double a) {
            return Math.atan2(Math.sin(a), Math.cos(a));
        }

        /** Compares what was seen with where the balls really are. */
        void checkBalls(Planner.Scene s) {
            double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
            int real = 0;
            double[] c = game.match().pos[0];
            if (c != null && s.cue != null && Math.hypot(s.cue[0] - ox - k * (360 + 1.153 * c[0]), s.cue[1] - oy - k * (203 + 1.153 * c[1])) > 15) wrongCue++;
            for (int b = 1; b < 16; b++) {
                double[] p = game.match().pos[b];
                if (p == null) continue;
                real++;
                double x = ox + k * (360 + 1.153 * p[0]), y = oy + k * (203 + 1.153 * p[1]), near = 1e9;
                for (double[] q : s.balls) near = Math.min(near, Math.hypot(q[0] - x, q[1] - y));
                if (near < 20) worst = Math.max(worst, near);
            }
            if (real != s.balls.size()) miscounted++;
            if (s.stripe == null) return;
            int mine = game.match().group[0];
            if (mine != com.qaseda.engine.Match.OPEN) {
                groups++;
                if (s.group == (mine == com.qaseda.engine.Match.SOLIDS ? 1 : 2)) groupsRight++;
                for (int b = 1; b < 16; b++) {
                    double[] p = game.match().pos[b];
                    if (p == null || b == 8 || s.mine == null) continue;
                    for (int i = 0; i < s.mine.length; i++) {
                        double[] q = s.balls.get(i);
                        if (Math.hypot(q[0] - ox - k * (360 + 1.153 * p[0]), q[1] - oy - k * (203 + 1.153 * p[1])) > 8) continue;
                        named++;
                        if (s.mine[i] == (b > 8 == (mine != com.qaseda.engine.Match.SOLIDS))) namedRight++;
                        else if (s.mine[i]) notMine++;
                    }
                }
            }
            for (int b = 1; b < 16; b++) {
                double[] p = game.match().pos[b];
                if (p == null || b == 8) continue;
                for (int i = 0; i < s.stripe.length; i++) {
                    double[] q = s.balls.get(i);
                    if (Math.hypot(q[0] - ox - k * (360 + 1.153 * p[0]), q[1] - oy - k * (203 + 1.153 * p[1])) > 8) continue;
                    kinds++;
                    if (s.stripe[i] == b > 8) kindsRight++;
                }
            }
        }

        void run(long ms) {
            for (long t = 0; t < ms; t += 16) {
                clock += 16;
                game.tick();
                if (game.thinking()) {
                    try {
                        Thread.sleep(2);
                    } catch (InterruptedException e) {
                        throw new AssertionError(e);
                    }
                }
                shadowOf(Looper.getMainLooper()).idle();
            }
        }

        void touch(int action, float x, float y) {
            MotionEvent e = MotionEvent.obtain(0, clock, action, x, y, 0);
            v.onTouchEvent(e);
            e.recycle();
        }

        @Override public void look(Consumer<Planner.Scene> then) {
            queue.add(() -> {
                run(130);
                Planner.Scene s = upright ? model.see(Layout.turned(pixels(), W, H), H, W) : model.see(pixels(), W, H);
                looks++;
                double truth = game.angle();
                if (!Double.isNaN(truth)) {
                    aiming++;
                    double off = s.aim == null ? 9 : Math.abs(turn(Math.atan2(s.aim[1], s.aim[0]) - truth));
                    if (off < 0.006) aimed++;
                    checkBalls(s);
                }
                then.accept(s);
            });
        }

        /** Moves the finger the way Android plays a gesture: at an even speed along the path. */
        @Override public void drag(double[][] p, int ms, Consumer<Boolean> then) {
            drags++;
            queue.add(() -> {
                Path path = GestureService.path(p, ms);
                PathMeasure m = new PathMeasure(path, false);
                float[] at = new float[2];
                int all = ms + 120;
                touch(MotionEvent.ACTION_DOWN, (float) p[0][0], (float) p[0][1]);
                for (int t = 16; t <= all; t += 16) {
                    m.getPosTan(m.getLength() * t / all, at, null);
                    touch(MotionEvent.ACTION_MOVE, at[0], at[1]);
                    run(16);
                }
                m.getPosTan(m.getLength(), at, null);
                touch(MotionEvent.ACTION_UP, at[0], at[1]);
                run(16);
                then.accept(true);
            });
        }

        @Override public void later(long ms, Runnable then) {
            queue.add(() -> {
                run(ms);
                then.run();
            });
        }

        @Override public void compute(Supplier<Planner.Shot> work, Consumer<Planner.Shot> then) {
            queue.add(() -> then.accept(work.get()));
        }

        @Override public void show(Planner.Scene scene, Planner.Shot shot) {
        }

        @Override public void learned(Planner.Scene game) {
            model.learn(game);
        }

        @Override public void steered(String how) {
        }

        @Override public void broke(String record) {
        }

        @Override public long now() {
            return clock;
        }

        @Override public void doing(AutoPlayer.Step step) {
            if (step == AutoPlayer.Step.SHOOTING) shots++;
        }

        @Override public void powerWorks(double[] zero, double[] full) {
            power = zero;
        }

        @Override public void ended(AutoPlayer.End why) {
            end = why;
        }

        /** As a user would: marks each ball a little off, the far end of the cue, and the power control. */
        void teach() {
            run(3000);
            // At our turn, with the balls still: otherwise the picture is not of where they will be.
            while (Double.isNaN(game.angle())) run(200);
            run(300);
            int[] px = pixels();
            double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
            int left = (int) (ox + k * 360), top = (int) (oy + k * 203), right = (int) (ox + k * 1513), bottom = (int) (oy + k * 779.5);
            List<double[]> marks = new java.util.ArrayList<>();
            double radius = 0;
            int black = -1;
            Random rough = new Random(3);
            for (int b = 0; b < 16; b++) {
                double[] p = game.match().pos[b];
                // The opponent may have broken and potted already.
                if (p == null) continue;
                if (b == 8) black = marks.size();
                double x = ox + k * (360 + 1.153 * p[0]) + 5 * rough.nextGaussian(), y = oy + k * (203 + 1.153 * p[1]) + 5 * rough.nextGaussian();
                double[] m = b == 0 ? Taught.snap(px, W, H, x, y, 0.01 * (right - left), 0.032 * (right - left))
                        : Taught.snap(px, W, H, x, y, 0.96 * radius, 1.04 * radius);
                if (b == 0) radius = m[2];
                marks.add(m);
            }
            double a = game.angle() + Math.PI, far = 14 * radius;
            model.looks = Taught.learn(px, W, H, left, top, right, bottom, radius, marks, black,
                    new double[] {marks.get(0)[0] + far * Math.cos(a), marks.get(0)[1] + far * Math.sin(a)});
            model.move(Model.TOP_LEFT, (float) left / W, (float) top / H);
            model.move(Model.BOTTOM_RIGHT, (float) right / W, (float) bottom / H);
            model.move(Model.POWER_ZERO, 157f / W, 262f / H);
            model.move(Model.POWER_FULL, 157f / W, 750f / H);
            model.taught = model.proven = true;
        }

        void play() throws Exception {
            run(3000);
            List<double[][]> places = upright ? model.prepare(Layout.turned(pixels(), W, H), H, W) : model.prepare(pixels(), W, H);
            if (upright) {
                places.replaceAll(p -> p == Model.PULL ? p : new double[][] {Model.flip(p[0]), Model.flip(p[1])});
            }
            assertFalse("no table or power control", places.isEmpty());
            AutoPlayer.Controls c = new AutoPlayer.Controls();
            c.mine = practice ? AutoPlayer.MINE_ALL : AutoPlayer.MINE_AUTO;
            long began = clock;
            c.zero = places.get(0)[0];
            c.full = places.get(0)[1];
            c.others.addAll(places.subList(1, places.size()));
            new AutoPlayer(this, AutoPlayer.PERFECT, 2, c, false, 0, new Random(1)).start();
            // Ten minutes of play is far more than any table takes.
            while (end == null && !game.over() && shots < 60 && clock - began < 600000 && !queue.isEmpty()) queue.poll().run();
            Bitmap b = upright ? Report.draw(Layout.turned(pixels(), W, H), H, W, model, name) : Report.draw(pixels(), W, H, model, name);
            new File("build").mkdirs();
            try (FileOutputStream f = new FileOutputStream("build/preview-real-" + name + ".png")) {
                b.compress(Bitmap.CompressFormat.PNG, 100, f);
            }
            System.out.printf("real %s: %d shots, %.1f touches each, wrong cue %d, aim right in %d/%d looks, balls off by up to %.1f px, miscounted %d, kinds %d/%d, groups %d/%d, own balls %d/%d (%d not ours), potted %d, winner %d, ended %s, power at %s, %.1f s a shot%n", name, shots, (double) drags / Math.max(1, shots), wrongCue,
                    aimed, aiming, worst, miscounted, kindsRight, kinds, groupsRight, groups, namedRight, named, notMine, game.match().potted.size(), game.match().winner, end, java.util.Arrays.toString(power), (clock - began) / 1000.0 / Math.max(1, shots));
        }
    }

    private static void clear(int guide, String name) throws Exception {
        Phone p = new Phone(name);
        p.upright = name.equals("upright");
        p.game.start(true, guide);
        p.strange = name.startsWith("strange");
        if (p.strange || name.startsWith("taught")) p.teach();
        p.play();
        assertTrue("ended " + p.end, p.game.over());
        assertTrue("shots " + p.shots, p.shots <= 30);
        assertTrue("aim " + p.aimed + "/" + p.aiming, p.aimed > 0.5 * p.aiming);
    }

    @Test public void clearsATableWithFullLines() throws Exception {
        clear(0, "full");
    }

    @Test public void clearsATableWithNoLinesAtAll() throws Exception {
        clear(2, "none");
    }

    @Test public void clearsAStrangeTableOnceTaught() throws Exception {
        clear(0, "strange");
    }

    @Test public void clearsAStrangeTableWithoutLines() throws Exception {
        clear(2, "strange2");
    }

    @Test public void clearsAnUprightTable() throws Exception {
        clear(0, "upright");
    }

    /** A match whose display means nothing to the app, as in a game it has never seen. */
    @Test public void playsAStrangeMatchOnceTaught() throws Exception {
        Phone p = new Phone("strange-match");
        p.practice = false;
        p.game.start(false, 1);
        p.strange = true;
        p.teach();
        // Roughly around the places of both players' balls.
        p.model.ours = new float[] {350f / W, 90f / H, 745f / W, 136f / H};
        p.model.theirs = new float[] {1206f / W, 92f / H, 1610f / W, 134f / H};
        p.play();
        assertTrue("ended " + p.end, p.game.over());
        assertTrue("own balls " + p.namedRight + "/" + p.named, p.named > 20 && p.namedRight >= 0.75 * p.named);
        // Missing one of ours for a moment costs little; taking the other player's for ours loses the turn.
        assertTrue("taken for ours " + p.notMine + "/" + p.named, p.notMine <= 0.03 * p.named);
    }

    @Test public void playsAMatch() throws Exception {
        Phone p = new Phone("match");
        p.practice = false;
        p.game.start(false, 1);
        p.play();
        assertTrue("ended " + p.end, p.game.over());
        assertTrue("kinds " + p.kindsRight + "/" + p.kinds, p.kindsRight >= 0.7 * p.kinds);
    }

    @Test public void tellsStripesHoweverTheBallsLie() {
        Phone p = new Phone("stripes");
        Random r = new Random(4);
        p.game.start(true, 2);
        p.run(400);
        p.game.scatter();
        // Until the message about the start has gone.
        p.run(3000);
        p.model.fit(Layout.find(p.pixels(), W, H), W, H);
        p.model.prepare(p.pixels(), W, H);
        double k = Math.min(W / 1870.0, H / 841.0), ox = (W - 1870 * k) / 2, oy = (H - 841 * k) / 2;
        int right = 0, all = 0;
        for (int g = 0; g < 40; g++) {
            p.game.tumble(r);
            p.run(32);
            Detector d = p.model.detect(p.pixels(), W, H, false);
            boolean[] stripes = d.stripes();
            for (int b = 1; b < 16; b++) {
                double[] q = p.game.match().pos[b];
                if (b == 8) continue;
                double x = ox + k * (360 + 1.153 * q[0]), y = oy + k * (203 + 1.153 * q[1]);
                for (Detector.Ball o : d.balls) {
                    if (Math.hypot(o.x - x, o.y - y) > 8) continue;
                    all++;
                    if (stripes[d.balls.indexOf(o)] == b > 8) right++;
                }
            }
        }
        System.out.printf("stripes right %d/%d%n", right, all);
        assertEquals(560, all, 20);
        assertTrue(right + "/" + all, right >= 0.97 * all);
    }

    @Test public void dragsAreOneStrokeThatRestsAtItsEnd() {
        double[][] pts = {{300.3, 200.7}, {411.1, 333.3}, {500.9, 300.123}};
        PathMeasure m = new PathMeasure(GestureService.path(pts, 250), false);
        float[] at = new float[2];
        for (double k = 251.0 / 370; k <= 1; k += 0.01) {
            m.getPosTan((float) (m.getLength() * k), at, null);
            assertEquals(500.9, at[0], 2);
            assertEquals(300.123, at[1], 0.1);
        }
        assertFalse(m.nextContour());
    }
}
