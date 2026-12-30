package com.qaseda.scheduler;

import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** يفتح اتصالات MTProto لصفحة التطبيق. الأحداث: open و data و close. */
final class MtSockets {
    interface Events {
        void on(int id, String type, String base64);
    }

    private static final class Entry {
        final MtProxy socket;
        final ExecutorService writer = Executors.newSingleThreadExecutor();

        Entry(MtProxy socket) {
            this.socket = socket;
        }
    }

    private final Events events;
    private final Map<Integer, Entry> open = new HashMap<>();

    MtSockets(Events events) {
        this.events = events;
    }

    synchronized void open(int id, int dc, ProxyConfig proxy) {
        Entry e = new Entry(new MtProxy(proxy));
        open.put(id, e);
        Thread t = new Thread(() -> run(id, dc, e), "mtproxy");
        t.setDaemon(true);
        t.start();
    }

    private void run(int id, int dc, Entry e) {
        try {
            e.socket.connect(dc);
            events.on(id, "open", "");
            byte[] data;
            while ((data = e.socket.read()) != null)
                events.on(id, "data", Base64.getEncoder().encodeToString(data));
        } catch (IOException ignored) {
            // الصفحة تعيد المحاولة بعد حدث close
        }
        close(id);
        events.on(id, "close", "");
    }

    synchronized void send(int id, String base64) {
        Entry e = open.get(id);
        if (e == null) return;
        byte[] data = Base64.getDecoder().decode(base64);
        e.writer.execute(() -> {
            try {
                e.socket.write(data);
            } catch (IOException ex) {
                close(id);
            }
        });
    }

    synchronized void close(int id) {
        Entry e = open.remove(id);
        if (e == null) return;
        e.writer.shutdown();
        try {
            e.socket.close(); // يوقف خيط القراءة أيضاً
        } catch (IOException ignored) {
            // مغلق أصلاً
        }
    }

    synchronized void closeAll() {
        for (Integer id : open.keySet().toArray(new Integer[0])) close(id);
    }
}
