package com.qaseda.bot;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

/**
 * Runs the bot in an embedded Node.js and remembers what it last reported.
 * Node can only start once per process, so it stays alive and is told to
 * start or stop the bot. All methods must be called on the main thread.
 */
final class Engine {
    interface Listener { void onEvent(JSONObject event); }

    private static final int MAX_LOG = 100;
    private static final long NODE_STACK_BYTES = 8 * 1024 * 1024;
    private static Engine instance;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<JSONObject> log = new ArrayDeque<>();
    private OutputStream commands;
    private Listener service;
    private Listener screen;

    /** stopped, connecting, signin, online or waiting. */
    private String status = "stopped";
    private long since = System.currentTimeMillis();
    private JSONObject detail = new JSONObject();

    static Engine get(Context context) {
        if (instance == null) instance = new Engine(context.getApplicationContext());
        return instance;
    }

    private Engine(Context context) { this.context = context; }

    void setService(Listener listener) { service = listener; }
    void setScreen(Listener listener) { screen = listener; }
    String status() { return status; }

    void startBot(JSONObject settings) {
        try {
            if (commands == null) boot();
            setStatus("connecting", new JSONObject());
            send(new JSONObject().put("command", "start").put("settings", settings));
        } catch (IOException | JSONException e) {
            report("offline", e.getMessage());
        }
    }

    void stopBot() { command("stop"); }
    void retryNow() { if (status.equals("waiting")) command("retry"); }

    JSONObject snapshot() {
        try {
            return new JSONObject().put("status", status).put("since", since)
                    .put("detail", detail).put("log", new JSONArray(log));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void command(String name) {
        if (commands == null) return;
        try {
            send(new JSONObject().put("command", name));
        } catch (IOException | JSONException e) {
            report("offline", e.getMessage());
        }
    }

    private void send(JSONObject message) throws IOException {
        commands.write((message + "\n").getBytes(StandardCharsets.UTF_8));
        commands.flush();
    }

    private void boot() throws IOException {
        File engine = unpack();
        File profiles = new File(context.getFilesDir(), "auth-cache");
        ParcelFileDescriptor[] toNode = ParcelFileDescriptor.createPipe();
        ParcelFileDescriptor[] fromNode = ParcelFileDescriptor.createPipe();
        String[] arguments = {
                "node", new File(engine, "bot.js").getPath(),
                String.valueOf(toNode[0].detachFd()), String.valueOf(fromNode[1].detachFd()),
                profiles.getPath()
        };
        commands = new ParcelFileDescriptor.AutoCloseOutputStream(toNode[1]);

        new Thread(null, () -> {
            System.loadLibrary("node");
            System.loadLibrary("qaseda");
            runNode(arguments);
        }, "node", NODE_STACK_BYTES).start();

        new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new ParcelFileDescriptor.AutoCloseInputStream(fromNode[0]), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    JSONObject event = new JSONObject(line);
                    main.post(() -> onEvent(event));
                }
            } catch (IOException | JSONException e) {
                main.post(() -> report("offline", e.getMessage()));
            }
        }, "node-events").start();
    }

    private static native int runNode(String[] arguments);

    /** Copies the engine out of the APK, once per installed version. */
    private File unpack() throws IOException {
        File folder = new File(context.getFilesDir(), "engine");
        File marker = new File(folder, "installed");
        String version = String.valueOf(new File(context.getPackageCodePath()).lastModified());
        if (marker.exists() && version.equals(readText(marker))) return folder;
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
        AssetManager assets = context.getAssets();
        for (String name : new String[]{"bot.js", "data.pack"}) {
            try (InputStream in = assets.open("engine/" + name);
                 OutputStream out = new FileOutputStream(new File(folder, name))) {
                byte[] buffer = new byte[65536];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            }
        }
        try (OutputStream out = new FileOutputStream(marker)) {
            out.write(version.getBytes(StandardCharsets.UTF_8));
        }
        return folder;
    }

    private static String readText(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[64];
            int n = in.read(buffer);
            return n > 0 ? new String(buffer, 0, n, StandardCharsets.UTF_8) : "";
        }
    }

    private void report(String type, String reason) {
        try {
            onEvent(new JSONObject().put("type", type).put("reason", String.valueOf(reason)));
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void onEvent(JSONObject event) {
        switch (event.optString("type")) {
            case "connecting": setStatus("connecting", event); break;
            case "signin": setStatus("signin", event); break;
            case "online": setStatus("online", event); break;
            case "offline": setStatus("waiting", event); break;
            case "stopped": case "invalid": setStatus("stopped", event); break;
        }
        try {
            event.put("at", System.currentTimeMillis());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        log.addFirst(event);
        if (log.size() > MAX_LOG) log.removeLast();
        if (service != null) service.onEvent(event);
        if (screen != null) screen.onEvent(event);
    }

    private void setStatus(String next, JSONObject event) {
        status = next;
        since = System.currentTimeMillis();
        detail = event;
    }
}
