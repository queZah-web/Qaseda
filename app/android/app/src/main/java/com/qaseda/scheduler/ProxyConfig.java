package com.qaseda.scheduler;

import java.net.URLDecoder;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** بروكسي SOCKS5 أو HTTP أو MTProto، يُقرأ من رابط تليجرام أو من عنوان مكتوب. */
final class ProxyConfig {
    private static final Pattern LINK = Pattern.compile(
            "(?:tg://|(?:https?://)?(?:t|telegram)\\.me/)(socks|proxy)\\?(\\S+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern URL = Pattern.compile(
            "(socks5h?|http)://(?:([^\\s:@/]+):([^\\s@/]*)@)?([^\\s:@/]+):(\\d{1,5})",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAIN = Pattern.compile(
            "([A-Za-z0-9.-]+):(\\d{1,5})(?::([^\\s:]+):(\\S+))?");

    final boolean http;
    final String host;
    final int port;
    final String user;
    final String pass;
    /** مفتاح MTProto، أو null لبقية الأنواع. */
    final byte[] secret;

    private ProxyConfig(boolean http, String host, String port, String user, String pass,
                        byte[] secret) {
        int p;
        try {
            p = Integer.parseInt(port);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("port");
        }
        if (host == null || !host.matches("[A-Za-z0-9.:-]{1,255}") || p < 1 || p > 65535)
            throw new IllegalArgumentException("address");
        this.http = http;
        this.host = host;
        this.port = p;
        this.user = user == null ? "" : user;
        this.pass = pass == null ? "" : pass;
        this.secret = secret;
    }

    boolean isMtProto() {
        return secret != null;
    }

    /** hex أو base64: إما 16 بايت، أو dd + 16، أو ee + 16 + اسم موقع. */
    private static byte[] parseSecret(String s) {
        if (s == null) throw new IllegalArgumentException("secret");
        byte[] b = s.matches("(?:[0-9a-fA-F]{2})+") ? MtProxy.hex(s)
                : Base64.getUrlDecoder().decode(
                        s.replace('+', '-').replace('/', '_').replaceAll("=+$", ""));
        boolean ok = b.length == 16
                || b.length == 17 && b[0] == (byte) 0xdd
                || b.length > 17 && b.length <= 17 + 182 && b[0] == (byte) 0xee;
        if (!ok) throw new IllegalArgumentException("secret");
        return b;
    }

    /** @param plainHttp نوع العنوان المكتوب بدون رابط: HTTP أو SOCKS5 */
    static ProxyConfig parse(String text, boolean plainHttp) {
        Matcher m = LINK.matcher(text);
        if (m.find()) {
            Map<String, String> q = new HashMap<>();
            for (String part : m.group(2).split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0) q.put(part.substring(0, eq), decode(part.substring(eq + 1)));
            }
            byte[] secret = m.group(1).equalsIgnoreCase("proxy") ? parseSecret(q.get("secret")) : null;
            return new ProxyConfig(false, q.get("server"), q.get("port"), q.get("user"), q.get("pass"), secret);
        }
        m = URL.matcher(text);
        if (m.find()) {
            return new ProxyConfig(m.group(1).equalsIgnoreCase("http"), m.group(4), m.group(5),
                    decode(m.group(2)), decode(m.group(3)), null);
        }
        m = PLAIN.matcher(text.trim());
        if (m.matches())
            return new ProxyConfig(plainHttp, m.group(1), m.group(2), m.group(3), m.group(4), null);
        throw new IllegalArgumentException("format");
    }

    private static String decode(String s) {
        if (s == null) return null;
        try {
            return URLDecoder.decode(s.replace("+", "%2B"), "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** للعرض، بدون كلمة السر. */
    String label() {
        return (isMtProto() ? "MTProto " : http ? "HTTP " : "SOCKS5 ") + host + ":" + port;
    }
}
