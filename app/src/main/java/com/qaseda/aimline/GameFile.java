package com.qaseda.aimline;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Saves the user's own game as a file they can hand to whoever works on it. Nothing is sent anywhere. */
final class GameFile {
    static final String NAME = "AimLine-game.zip";

    private GameFile() {
    }

    /** The files an installed app consists of. */
    static List<File> parts(ApplicationInfo app) {
        List<File> out = new ArrayList<>();
        out.add(new File(app.publicSourceDir));
        if (app.splitPublicSourceDirs != null) for (String s : app.splitPublicSourceDirs) out.add(new File(s));
        return out;
    }

    /** What the game was made with, which decides how it can be changed. */
    static String madeWith(List<File> parts) throws IOException {
        String made = "Android";
        for (File part : parts) {
            try (ZipFile zip = new ZipFile(part)) {
                for (ZipEntry e : Collections.list(zip.entries())) {
                    String n = e.getName();
                    if (n.endsWith("/libunity.so")) return "Unity";
                    if (n.endsWith("/libflutter.so")) return "Flutter";
                    if (n.contains("/libgodot")) return "Godot";
                    if (n.endsWith("/libgdx.so")) return "libGDX";
                    if (n.equals("assets/index.android.bundle")) return "React Native";
                    if (n.startsWith("assets/") && n.endsWith(".html")) made = "HTML";
                }
            }
        }
        return made;
    }

    /** All parts in one archive; they are packed already, so they are only strung together. */
    static void pack(List<File> parts, OutputStream to) throws IOException {
        byte[] some = new byte[1 << 16];
        try (ZipOutputStream zip = new ZipOutputStream(to)) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            for (int i = 0; i < parts.size(); i++) {
                zip.putNextEntry(new ZipEntry(i + "-" + parts.get(i).getName()));
                try (InputStream in = new FileInputStream(parts.get(i))) {
                    for (int n; (n = in.read(some)) > 0; ) zip.write(some, 0, n);
                }
                zip.closeEntry();
            }
        }
    }

    /** Puts the archive among the downloads; Android 10 or later. */
    @TargetApi(29)
    static void save(Context context, List<File> parts) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, NAME);
        v.put(MediaStore.Downloads.MIME_TYPE, "application/zip");
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
        ContentResolver r = context.getContentResolver();
        Uri uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("no downloads");
        try (OutputStream out = r.openOutputStream(uri)) {
            if (out == null) throw new IOException("no file");
            pack(parts, out);
        } catch (IOException e) {
            r.delete(uri, null, null);
            throw e;
        }
    }
}
