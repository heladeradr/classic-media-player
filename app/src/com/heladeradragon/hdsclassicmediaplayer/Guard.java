package com.heladeradragon.hdsclassicmediaplayer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Crash-loop breaker, persisted in SystemUI's own data dir. Pure Java. Fails closed: if the state
 * cannot be written, no hooks are installed.
 *
 * Safe mode (sticky until the module version changes or the file is deleted) is entered when
 * SystemUI started 3 times within 10 minutes without ever becoming healthy, or when 2 media
 * related crashes happened within one hour.
 */
public final class Guard {
    static final long START_WINDOW = 10 * 60_000L;
    static final long CRASH_WINDOW = 60 * 60_000L;
    static final int MAX_UNHEALTHY_STARTS = 3;
    static final int MAX_CRASHES = 2;

    private final File file;
    private final int version;
    private boolean safe;
    private final List<Long> starts = new ArrayList<>();
    private final List<Long> crashes = new ArrayList<>();

    public Guard(File file, int version) {
        this.file = file;
        this.version = version;
    }

    /** Returns true if hooks may be installed for this process start. */
    public synchronized boolean onStart(long now) {
        try {
            load();
            prune(starts, now, START_WINDOW);
            prune(crashes, now, CRASH_WINDOW);
            if (!safe && (starts.size() >= MAX_UNHEALTHY_STARTS || crashes.size() >= MAX_CRASHES)) {
                safe = true;
            }
            if (!safe) starts.add(now);
            save();
            return !safe;
        } catch (Throwable t) {
            return false;
        }
    }

    public synchronized void onHealthy() {
        try {
            starts.clear();
            save();
        } catch (Throwable ignored) {
        }
    }

    public synchronized void onCrash(long now) {
        try {
            prune(crashes, now, CRASH_WINDOW);
            crashes.add(now);
            if (crashes.size() >= MAX_CRASHES) safe = true;
            save();
        } catch (Throwable ignored) {
        }
    }

    public synchronized boolean isSafeMode() {
        return safe;
    }

    private static void prune(List<Long> list, long now, long window) {
        list.removeIf(t -> t > now || now - t > window);
    }

    private void load() throws IOException {
        safe = false;
        starts.clear();
        crashes.clear();
        if (!file.exists()) return;
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        if (lines.isEmpty() || !lines.get(0).equals("v=" + version)) return;
        for (String line : lines) {
            if (line.equals("safe=1")) safe = true;
            else if (line.startsWith("starts=")) parse(line.substring(7), starts);
            else if (line.startsWith("crashes=")) parse(line.substring(8), crashes);
        }
    }

    private static void parse(String csv, List<Long> out) {
        for (String s : csv.split(",")) {
            try {
                if (!s.isEmpty()) out.add(Long.parseLong(s));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    private void save() throws IOException {
        StringBuilder b = new StringBuilder("v=" + version + "\nsafe=" + (safe ? 1 : 0) + "\nstarts=");
        for (long t : starts) b.append(t).append(',');
        b.append("\ncrashes=");
        for (long t : crashes) b.append(t).append(',');
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(b.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            file.delete();
            if (!tmp.renameTo(file)) throw new IOException("rename failed");
        }
    }
}