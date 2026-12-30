package com.qaseda.scheduler;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

public class ProxyTest {
    private static ProxyConfig parse(String s) throws Exception {
        return ProxyConfig.parse(s, false);
    }

    @Test
    public void readsTelegramLinksAndAddresses() throws Exception {
        ProxyConfig c = parse("جرب هذا https://t.me/socks?server=1.2.3.4&port=1080&user=a%40b&pass=p+1 شغال");
        assertEquals("SOCKS5 1.2.3.4:1080", c.label());
        assertEquals("a@b", c.user);
        assertEquals("p+1", c.pass);
        assertEquals("SOCKS5 x.com:99", parse("tg://socks?server=x.com&port=99").label());
        assertEquals("HTTP h.com:8080", parse("http://u:p@h.com:8080").label());
        assertEquals("p", parse("socks5://u:p@h.com:8080").pass);
        assertEquals("SOCKS5 1.1.1.1:5", parse(" 1.1.1.1:5 ").label());
        assertEquals("u", parse("1.1.1.1:5:u:p").user);
        assertEquals("HTTP 1.1.1.1:5", ProxyConfig.parse("1.1.1.1:5", true).label());
    }

    @Test
    public void rejectsOthers() throws Exception {
        for (String bad : new String[] {"", "hello", "1.1.1.1:0", "1.1.1.1:70000", "t.me/socks?server=a",
                "https://t.me/proxy?server=1.2.3.4&port=443&secret=ee00", "https://t.me/proxy?server=1.2.3.4&port=443"})
            assertThrows(bad, IllegalArgumentException.class, () -> parse(bad));
    }

    @Test
    public void readsMtProtoSecrets() throws Exception {
        String key = "0123456789abcdef0123456789abcdef";
        String link = "https://t.me/proxy?server=a.com&port=443&secret=";
        assertEquals("MTProto a.com:443", parse(link + key).label());
        assertEquals(17, parse(link + "dd" + key).secret.length);
        byte[] tls = parse(link + "ee" + key + "676f6f676c652e636f6d").secret;
        assertEquals("google.com", new String(tls, 17, tls.length - 17));
        String b64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(tls);
        assertArrayEquals(tls, parse("tg://proxy?server=a.com&port=443&secret=" + b64).secret);
        assertFalse(parse("1.1.1.1:5").isMtProto());
    }

    @Test
    public void clientHelloIsWellFormed() {
        byte[] h = MtProxy.clientHello("www.google.com");
        assertEquals(517, h.length);
        assertEquals(512, (h[3] & 0xff) << 8 | h[4] & 0xff);
        assertEquals(508, (h[7] & 0xff) << 8 | h[8] & 0xff);
    }

    @Test
    public void relaysOnlyTelegram() {
        assertTrue(ProxyRelay.allowed("vesta.web.telegram.org", 443));
        assertFalse(ProxyRelay.allowed("eviltelegram.org", 443));
        assertFalse(ProxyRelay.allowed("my.telegram.org", 80));
    }

    /** بروكسي SOCKS5 وهمي بكلمة سر، يرجّع كل ما يصله. */
    private static ServerSocket fakeSocks(String[] seen) throws IOException {
        ServerSocket s = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            while (true) try (Socket c = s.accept()) {
                DataInputStream in = new DataInputStream(c.getInputStream());
                OutputStream out = c.getOutputStream();
                in.readByte();
                in.readFully(new byte[in.readByte()]);
                out.write(new byte[] {5, 2});
                in.readByte();
                String login = str(in) + ":" + str(in);
                boolean ok = login.equals("u:p");
                out.write(new byte[] {1, (byte) (ok ? 0 : 1)});
                if (!ok) continue;
                in.readFully(new byte[4]);
                seen[0] = str(in) + ":" + in.readUnsignedShort();
                out.write(new byte[] {5, 0, 0, 1, 0, 0, 0, 0, 0, 0});
                int b;
                while ((b = in.read()) >= 0) out.write(b);
            } catch (IOException e) {
                if (s.isClosed()) return;
            }
        });
        t.setDaemon(true);
        t.start();
        return s;
    }

    private static String str(DataInputStream in) throws IOException {
        byte[] b = new byte[in.readUnsignedByte()];
        in.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private static String connect(ProxyRelay relay, String target, String body) throws IOException {
        try (Socket c = new Socket("127.0.0.1", relay.port())) {
            c.setSoTimeout(5000);
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream()));
            c.getOutputStream().write(("CONNECT " + target + " HTTP/1.1\r\n\r\n").getBytes());
            String status = in.readLine();
            in.readLine();
            if (!status.contains("200")) return status;
            c.getOutputStream().write((body + "\n").getBytes());
            return in.readLine();
        }
    }

    @Test
    public void relaysThroughSocksWithLogin() throws Exception {
        String[] seen = new String[1];
        try (ServerSocket socks = fakeSocks(seen)) {
            String at = "@127.0.0.1:" + socks.getLocalPort();
            try (ProxyRelay r = new ProxyRelay(parse("socks5://u:p" + at))) {
                assertEquals("ping", connect(r, "my.telegram.org:443", "ping"));
                assertEquals("my.telegram.org:443", seen[0]);
                assertTrue(connect(r, "example.com:443", "x").contains("403"));
            }
            try (ProxyRelay r = new ProxyRelay(parse("socks5://u:wrong" + at))) {
                assertTrue(connect(r, "my.telegram.org:443", "x").contains("502"));
            }
        }
    }
}
