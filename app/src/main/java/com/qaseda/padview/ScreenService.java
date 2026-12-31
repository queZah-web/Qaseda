package com.qaseda.padview;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Runs as the shell user, started by Shizuku; outlives the app so it can always restore the screen. */
public class ScreenService extends IScreen.Stub {
    /** Holds the user's original settings while 4:3 is on, so a crash or reboot cannot lose them. */
    private static final File SAVED = new File("/data/local/tmp/padview.saved");
    private static final int AWAY_LIMIT_SECONDS = 10;
    private static final int LAUNCH_LIMIT_SECONDS = 60;

    private int session;

    public ScreenService() {}

    @Override
    public void destroy() {
        restore();
        System.exit(0);
    }

    @Override
    public synchronized String start(String pkg) {
        try {
            String error = restore();
            if (error != null) return error;
            String size = run("wm size");
            String current = Wm.current(size);
            if (current == null) return size;
            Files.write(SAVED.toPath(), (Wm.override(size) + " " + Wm.override(run("wm density")))
                    .getBytes(StandardCharsets.UTF_8));

            int[] t = Wm.tablet(current);
            String wanted = t[0] + "x" + t[1];
            String out = run("wm size " + wanted) + run("wm density " + t[2]);
            if (!wanted.equals(Wm.current(run("wm size")))) {
                restore();
                return out.isEmpty() ? "wm size" : out;
            }
            int mine = ++session;
            new Thread(() -> watch(pkg, mine)).start();
            return null;
        } catch (Exception e) {
            restore();
            return e.toString();
        }
    }

    @Override
    public synchronized String restore() {
        session++;
        if (!SAVED.exists()) return null;
        try {
            String[] saved = new String(Files.readAllBytes(SAVED.toPath()), StandardCharsets.UTF_8)
                    .trim().split(" ");
            boolean ok = saved.length == 2;
            String size = ok ? saved[0] : "reset";
            String density = ok ? saved[1] : "reset";
            String out = run("wm size " + size) + run("wm density " + density);
            if (!size.equals(Wm.override(run("wm size")))) return out.isEmpty() ? "wm size" : out;
            SAVED.delete();
            return null;
        } catch (Exception e) {
            return e.toString();
        }
    }

    private void watch(String pkg, int mine) {
        boolean seen = false;
        int away = 0;
        while (away < (seen ? AWAY_LIMIT_SECONDS : LAUNCH_LIMIT_SECONDS)) {
            try {
                Thread.sleep(1000);
                synchronized (this) {
                    if (session != mine) return;
                }
                if (Wm.isForeground(run("dumpsys activity activities"), pkg)) {
                    seen = true;
                    away = 0;
                } else {
                    away++;
                }
            } catch (Exception e) {
                away++;
            }
        }
        synchronized (this) {
            if (session == mine) restore();
        }
    }

    private static String run(String command) throws Exception {
        Process p = new ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return out;
    }
}
