package com.qaseda.scheduler;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * اتصال ببروكسي MTProto إلى أحد مراكز بيانات التليجرام.
 * يغلّف البيانات بـ obfuscated2، ومع مفاتيح ee يغلّفها أيضاً بشكل TLS (FakeTLS).
 * الاستعمال: خيط واحد للقراءة وخيط واحد للكتابة.
 */
final class MtProxy implements Closeable {
    static final int TIMEOUT_MS = 15_000;
    private static final int MAX_RECORD = 16_384;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Socket socket = new Socket();
    private final byte[] key;       // 16 بايت
    private final String tlsDomain; // null إذا بدون FakeTLS
    private final ProxyConfig proxy;
    private DataInputStream in;
    private OutputStream out;
    private Cipher encrypt;
    private Cipher decrypt;
    private int recordLeft;

    MtProxy(ProxyConfig proxy) {
        this.proxy = proxy;
        byte[] s = proxy.secret;
        key = s.length == 16 ? s : Arrays.copyOfRange(s, 1, 17);
        tlsDomain = s.length > 17 ? new String(s, 17, s.length - 17, StandardCharsets.US_ASCII) : null;
    }

    void connect(int dc) throws IOException {
        socket.connect(new InetSocketAddress(proxy.host, proxy.port), TIMEOUT_MS);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(TIMEOUT_MS);
        in = new DataInputStream(socket.getInputStream());
        out = socket.getOutputStream();
        try {
            byte[] prefix = {};
            if (tlsDomain != null) {
                tlsHandshake();
                prefix = new byte[] {0x14, 3, 3, 0, 1, 1};
            }
            byte[] init = obfuscatedInit(dc);
            out.write(concat(prefix, tlsDomain == null ? init : record(init, 0, init.length)));
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        }
        socket.setSoTimeout(0);
    }

    void setReadTimeout(int ms) throws IOException {
        socket.setSoTimeout(ms);
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    // ---------- obfuscated2 ----------

    private byte[] obfuscatedInit(int dc) throws GeneralSecurityException {
        byte[] init = new byte[64];
        ByteBuffer view = ByteBuffer.wrap(init).order(ByteOrder.LITTLE_ENDIAN);
        do RANDOM.nextBytes(init); while (reserved(view));
        view.putInt(56, 0xdddddddd); // padded intermediate
        view.putShort(60, (short) dc);

        byte[] reversed = new byte[48];
        for (int i = 0; i < 48; i++) reversed[i] = init[55 - i];
        encrypt = ctr(Arrays.copyOfRange(init, 8, 40), Arrays.copyOfRange(init, 40, 56));
        decrypt = ctr(Arrays.copyOfRange(reversed, 0, 32), Arrays.copyOfRange(reversed, 32, 48));
        byte[] sealed = encrypt.update(init);
        System.arraycopy(sealed, 56, init, 56, 8);
        return init;
    }

    /** بدايات يفهمها السيرفر كبروتوكول آخر. */
    private static boolean reserved(ByteBuffer b) {
        int first = b.getInt(0);
        return b.get(0) == (byte) 0xef || b.getInt(4) == 0
                || first == 0x44414548 || first == 0x54534f50 // HEAD POST
                || first == 0x20544547 || first == 0x4954504f // GET OPTI
                || first == 0xeeeeeeee || first == 0xdddddddd || first == 0x02010316;
    }

    private Cipher ctr(byte[] part, byte[] iv) throws GeneralSecurityException {
        byte[] full = MessageDigest.getInstance("SHA-256").digest(concat(part, key));
        Cipher c = Cipher.getInstance("AES/CTR/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(full, "AES"), new IvParameterSpec(iv));
        return c;
    }

    void write(byte[] data) throws IOException {
        byte[] sealed = encrypt.update(data);
        if (sealed == null) return;
        if (tlsDomain == null) {
            out.write(sealed);
            return;
        }
        for (int at = 0; at < sealed.length; at += MAX_RECORD)
            out.write(record(sealed, at, Math.min(MAX_RECORD, sealed.length - at)));
    }

    /** يرجع البيانات المتوفرة، أو null إذا انغلق الاتصال. */
    byte[] read() throws IOException {
        byte[] buffer = new byte[MAX_RECORD];
        int limit = buffer.length;
        if (tlsDomain != null) {
            while (recordLeft == 0) {
                int type = in.read();
                if (type < 0) return null;
                in.readUnsignedShort();
                int length = in.readUnsignedShort();
                if (type == 0x17) recordLeft = length;
                else if (type == 0x14) in.readFully(new byte[length]);
                else throw new IOException("unexpected TLS record " + type);
            }
            limit = Math.min(limit, recordLeft);
        }
        int n = in.read(buffer, 0, limit);
        if (n < 0) return null;
        if (tlsDomain != null) recordLeft -= n;
        return decrypt.update(buffer, 0, n);
    }

    private static byte[] record(byte[] data, int at, int length) {
        return ByteBuffer.allocate(5 + length)
                .put((byte) 0x17).putShort((short) 0x0303).putShort((short) length)
                .put(data, at, length).array();
    }

    // ---------- FakeTLS ----------

    private void tlsHandshake() throws IOException, GeneralSecurityException {
        byte[] hello = clientHello(tlsDomain);
        byte[] digest = hmac(hello);
        ByteBuffer tail = ByteBuffer.wrap(digest).order(ByteOrder.LITTLE_ENDIAN);
        tail.putInt(28, tail.getInt(28) ^ (int) (System.currentTimeMillis() / 1000));
        System.arraycopy(digest, 0, hello, 11, 32);
        out.write(hello);

        // ServerHello ثم ChangeCipherSpec ثم أول سجل بيانات
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        for (int expected : new int[] {0x16, 0x14, 0x17}) {
            byte[] head = new byte[5];
            in.readFully(head);
            if (head[0] != expected) throw new IOException("unexpected TLS reply");
            byte[] body = new byte[(head[3] & 0xff) << 8 | head[4] & 0xff];
            in.readFully(body);
            reply.write(head);
            reply.write(body);
        }
        byte[] all = reply.toByteArray();
        if (all.length < 43) throw new IOException("short TLS reply");
        byte[] got = Arrays.copyOfRange(all, 11, 43);
        Arrays.fill(all, 11, 43, (byte) 0);
        if (!MessageDigest.isEqual(got, hmac(concat(digest, all))))
            throw new IOException("proxy secret mismatch");
    }

    private byte[] hmac(byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    /** ClientHello بنفس شكل تطبيق التليجرام الرسمي، بطول 517 بايت، وحقل random أصفار. */
    static byte[] clientHello(String domain) {
        byte[] g = new byte[7]; // GREASE
        RANDOM.nextBytes(g);
        for (int i = 0; i < g.length; i++) g[i] = (byte) (g[i] & 0xf0 | 0x0a);
        if (g[2] == g[3]) g[3] ^= 0x10; // امتدادان مختلفان
        byte[] session = new byte[32];
        RANDOM.nextBytes(session);
        byte[] name = domain.getBytes(StandardCharsets.US_ASCII);

        byte[] ext = concat(
                grease(g[2]), hex("0000"),
                hex("0000"), sized(sized(concat(hex("00"), sized(name)))),
                hex("00170000ff01000100"),
                hex("000a000a0008"), grease(g[4]), hex("001d00170018"),
                hex("000b00020100" + "00230000" + "0010000e000c02683208687474702f312e31"
                        + "000500050100000000"
                        + "000d0012001004030804040105030805050108060601" + "00120000"),
                hex("0033002b0029"), grease(g[4]), hex("000100001d0020"), x25519Point(),
                hex("002d00020101" + "002b000b0a"), grease(g[6]), hex("0304030303020301"),
                hex("001b0003020002"),
                grease(g[3]), hex("000100"));
        byte[] start = concat(
                hex("0303"), new byte[32], hex("20"), session,
                hex("0020"), grease(g[0]),
                hex("130113021303c02bc02fc02cc030cca9cca8c013c014009c009d002f0035"),
                hex("0100"));
        // امتداد padding حتى يصير الطول الكلي 517
        int pad = 517 - 9 - start.length - 2 - ext.length - 4;
        if (pad >= 0) ext = concat(ext, hex("0015"), sized(new byte[pad]));
        byte[] body = concat(start, sized(ext));
        return concat(hex("160301"), sized(concat(hex("0100"), sized(body))));
    }

    private static byte[] grease(byte b) {
        return new byte[] {b, b};
    }

    /** مفتاح عام صالح على المنحنى، حتى لا يتميّز عن الحقيقي. */
    private static byte[] x25519Point() {
        BigInteger p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
        BigInteger half = p.subtract(BigInteger.ONE).shiftRight(1);
        while (true) {
            BigInteger x = new BigInteger(255, RANDOM).mod(p);
            BigInteger y2 = x.multiply(x).add(x.multiply(BigInteger.valueOf(486662)))
                    .add(BigInteger.ONE).multiply(x).mod(p);
            if (!y2.modPow(half, p).equals(BigInteger.ONE)) continue;
            byte[] le = new byte[32];
            for (int i = 0; i < 32; i++) le[i] = x.shiftRight(8 * i).byteValue();
            return le;
        }
    }

    private static byte[] sized(byte[] b) {
        return ByteBuffer.allocate(2 + b.length).putShort((short) b.length).put(b).array();
    }

    static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }

    // ---------- الفحص ----------

    /** يسأل سيرفر التليجرام سؤالاً بدون تسجيل دخول (req_pq_multi) ويتأكد من الجواب. */
    static boolean reachesTelegram(ProxyConfig proxy) {
        try (MtProxy c = new MtProxy(proxy)) {
            c.connect(2);
            c.setReadTimeout(TIMEOUT_MS);
            byte[] nonce = new byte[16];
            RANDOM.nextBytes(nonce);
            c.write(ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(40).putLong(0).putLong((System.currentTimeMillis() / 1000) << 32)
                    .putInt(20).putInt(0xbe7e8ef1).put(nonce).array());
            ByteArrayOutputStream got = new ByteArrayOutputStream();
            while (got.size() < 44) {
                byte[] part = c.read();
                if (part == null) return false;
                got.write(part);
            }
            byte[] b = got.toByteArray();
            // الطول 4 + المعرّفات 16 + الطول 4 + resPQ 4 + nonce 16
            return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).getInt(24) == 0x05162463
                    && Arrays.equals(nonce, Arrays.copyOfRange(b, 28, 44));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
