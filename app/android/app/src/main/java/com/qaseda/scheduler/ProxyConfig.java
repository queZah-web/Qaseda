package com.qaseda.scheduler;

import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** بروكسي SOCKS5 أو HTTP، يُقرأ من رابط تليجرام أو من عنوان مكتوب. */
final class ProxyConfig {
    /** رابط MTProto: خاص بتطبيق التليجرام ولا يمرّر مواقع الويب. */
    static final class MtProtoException extends Exception { }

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

    private ProxyConfig(boolean http, String host, String port, String user, String pass) {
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
    }

    /** @param plainHttp نوع العنوان المكتوب بدون رابط: HTTP أو SOCKS5 */
    static ProxyConfig parse(String text, boolean plainHttp) throws MtProtoException {
        Matcher m = LINK.matcher(text);
        if (m.find()) {
            if (m.group(1).equalsIgnoreCase("proxy")) throw new MtProtoException();
            Map<String, String> q = new HashMap<>();
            for (String part : m.group(2).split("&")) {
                int eq = part.indexOf('=');
                if (eq > 0) q.put(part.substring(0, eq), decode(part.substring(eq + 1)));
            }
            return new ProxyConfig(false, q.get("server"), q.get("port"), q.get("user"), q.get("pass"));
        }
        m = URL.matcher(text);
        if (m.find()) {
            return new ProxyConfig(m.group(1).equalsIgnoreCase("http"), m.group(4), m.group(5),
                    decode(m.group(2)), decode(m.group(3)));
        }
        m = PLAIN.matcher(text.trim());
        if (m.matches())
            return new ProxyConfig(plainHttp, m.group(1), m.group(2), m.group(3), m.group(4));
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
        return (http ? "HTTP " : "SOCKS5 ") + host + ":" + port;
    }
}
