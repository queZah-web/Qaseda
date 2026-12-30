package com.qaseda.scheduler;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

/**
 * وسيط محلي (HTTP CONNECT على 127.0.0.1) يمرّر اتصالات التليجرام إلى البروكسي.
 * موجود لأن WebView لا يدعم اسم المستخدم وكلمة السر في SOCKS5.
 * البيانات تمر مشفّرة بـ TLS، فلا يقرأها البروكسي.
 */
final class ProxyRelay implements Closeable {
    private static final int HANDSHAKE_MS = 15_000;

    private final ProxyConfig proxy;
    private final ServerSocket server;

    ProxyRelay(ProxyConfig proxy) throws IOException {
        this.proxy = proxy;
        server = new ServerSocket(0, 50, InetAddress.getByAddress(new byte[] {127, 0, 0, 1}));
        run(this::acceptLoop);
    }

    int port() {
        return server.getLocalPort();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }

    private static void run(Runnable r) {
        Thread t = new Thread(r, "proxy-relay");
        t.setDaemon(true);
        t.start();
    }

    private void acceptLoop() {
        while (!server.isClosed()) {
            try {
                Socket client = server.accept();
                run(() -> serve(client));
            } catch (IOException e) {
                if (server.isClosed()) return;
            }
        }
    }

    /** التطبيق يتصل بالتليجرام فقط، فلا نمرّر غيره. */
    static boolean allowed(String host, int port) {
        String h = host.toLowerCase(Locale.ROOT);
        return port == 443 && h.endsWith(".telegram.org");
    }

    private void serve(Socket client) {
        try (Socket c = client; Socket up = new Socket()) {
            c.setSoTimeout(HANDSHAKE_MS);
            String[] request = readHead(c.getInputStream()).split("\r\n", 2)[0].split(" ");
            OutputStream out = c.getOutputStream();
            int colon = request.length > 1 ? request[1].lastIndexOf(':') : -1;
            if (colon < 1 || !request[0].equals("CONNECT")) {
                reply(out, "405 Method Not Allowed");
                return;
            }
            String host = request[1].substring(0, colon);
            int port = Integer.parseInt(request[1].substring(colon + 1));
            if (!allowed(host, port)) {
                reply(out, "403 Forbidden");
                return;
            }
            try {
                up.connect(new InetSocketAddress(proxy.host, proxy.port), HANDSHAKE_MS);
                up.setSoTimeout(HANDSHAKE_MS);
                if (proxy.http) connectHttp(up, host, port);
                else connectSocks(up, host, port);
            } catch (IOException e) {
                reply(out, "502 Bad Gateway");
                return;
            }
            c.setSoTimeout(0);
            up.setSoTimeout(0);
            reply(out, "200 OK");
            run(() -> pump(c, up));
            pump(up, c);
        } catch (IOException | NumberFormatException ignored) {
            // انقطع الاتصال، والتطبيق يعيد المحاولة
        }
    }

    private static void reply(OutputStream out, String status) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int b = in.read();
            if (b < 0) throw new EOFException();
            head.write(b);
            if (b == "\r\n\r\n".charAt(matched)) matched++;
            else matched = b == '\r' ? 1 : 0;
            if (head.size() > 16_384) throw new IOException("head too long");
        }
        return new String(head.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private void connectHttp(Socket up, String host, int port) throws IOException {
        String target = host + ":" + port;
        String head = "CONNECT " + target + " HTTP/1.1\r\nHost: " + target + "\r\n";
        if (!proxy.user.isEmpty()) {
            head += "Proxy-Authorization: Basic " + Base64.getEncoder().encodeToString(
                    (proxy.user + ":" + proxy.pass).getBytes(StandardCharsets.UTF_8)) + "\r\n";
        }
        up.getOutputStream().write((head + "\r\n").getBytes(StandardCharsets.US_ASCII));
        if (!readHead(up.getInputStream()).matches("(?s)HTTP/1\\.[01] 200.*"))
            throw new IOException("proxy refused");
    }

    private void connectSocks(Socket up, String host, int port) throws IOException {
        DataInputStream in = new DataInputStream(up.getInputStream());
        OutputStream out = up.getOutputStream();
        boolean auth = !proxy.user.isEmpty();
        out.write(auth ? new byte[] {5, 2, 0, 2} : new byte[] {5, 1, 0});
        if (in.readUnsignedByte() != 5) throw new IOException("not socks5");
        int method = in.readUnsignedByte();
        if (method == 2 && auth) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(1);
            writeString(b, proxy.user);
            writeString(b, proxy.pass);
            out.write(b.toByteArray());
            in.readUnsignedByte();
            if (in.readUnsignedByte() != 0) throw new IOException("bad login");
        } else if (method != 0) {
            throw new IOException("login required");
        }
        // نرسل اسم الموقع لا عنوانه، حتى لا يؤثر حجب الـ DNS المحلي
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(new byte[] {5, 1, 0, 3});
        writeString(b, host);
        b.write(port >> 8);
        b.write(port);
        out.write(b.toByteArray());
        in.readUnsignedByte();
        if (in.readUnsignedByte() != 0) throw new IOException("proxy refused");
        in.readUnsignedByte();
        int type = in.readUnsignedByte();
        int length = type == 1 ? 4 : type == 4 ? 16 : in.readUnsignedByte();
        in.readFully(new byte[length + 2]);
    }

    private static void writeString(ByteArrayOutputStream out, String s) throws IOException {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 255) throw new IOException("too long");
        out.write(bytes.length);
        out.write(bytes);
    }

    private static void pump(Socket from, Socket to) {
        byte[] buffer = new byte[16_384];
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            int n;
            while ((n = in.read(buffer)) >= 0) out.write(buffer, 0, n);
        } catch (IOException ignored) {
            // يُغلق الطرفان أدناه
        }
        try {
            from.close();
            to.close();
        } catch (IOException ignored) {
            // مغلق أصلاً
        }
    }
}
