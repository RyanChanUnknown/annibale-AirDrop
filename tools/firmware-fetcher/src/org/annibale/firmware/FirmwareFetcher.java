package org.annibale.firmware;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Inflater;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Port of firmware/get_amss20.py (Samsung FUS Smart Download protocol + AES/deflate/LZ4/EROFS recipe
 * decoder). Only the recipe offsets are bundled; the firmware bytes come from Samsung's server and are
 * checked against the recipe SHA-256 before they are returned.
 */
final class FirmwareFetcher {
    interface Progress {
        void log(String message);
    }

    private static final String FUS_URL = "https://neofussvr.sslcs.cdngc.net/";
    private static final String CLOUD_URL = "https://cloud-neofussvr.samsungmobile.com/NF_SmartDownloadBinaryForMass.do?file=";
    private static final String AUTH_KEY_HEX = "422e73733617ae2b198940fd4e32b0a5";
    private static final String UA = "SMART 2.0";

    private FirmwareFetcher() {
    }

    static byte[] fetch(Recipe recipe, Progress progress) throws Exception {
        CookieHandler.setDefault(new CookieManager(null, CookiePolicy.ACCEPT_ALL));
        progress.log("- 连接三星官方服务器（FUS）：" + recipe.model + " " + recipe.region + " " + recipe.fw.split("/")[0]);
        Fus fus = new Fus();
        OpenBinary ob = fus.openBinary(recipe.fw, recipe.model, recipe.region);
        if (ob.size != recipe.packageSize) {
            throw new IOException("固件包大小与位置文件不符（" + ob.size + " != " + recipe.packageSize + "），可能是不同的打包版本");
        }
        long bit = recipe.deflateBit;
        long a = (bit / 8) / 16 * 16;
        long b = (recipe.fetchEnd + 15) / 16 * 16;
        progress.log(String.format(java.util.Locale.US, "- 下载加密包中的 %.1f MB（整包 %.1f GB）...",
                (b - a) / 1048576.0, recipe.packageSize / 1073741824.0));
        long t0 = System.currentTimeMillis();
        byte[] enc = fus.getRange(ob.path, a, b - 1);
        Cipher cipher = Cipher.getInstance("AES/ECB/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(ob.key, "AES"));
        byte[] dec = cipher.doFinal(enc);
        progress.log("  用时 " + ((System.currentTimeMillis() - t0) / 1000) + " 秒，解密并还原固件...");

        int from = (int) (bit / 8 - a);
        int to = (int) (recipe.fetchEnd - a);
        byte[] raw = Arrays.copyOfRange(dec, from, to);
        byte[] ap = inflateFrom(raw, (int) (bit % 8));

        long need = recipe.lz4Start - recipe.deflateOut + recipe.lz4Span;
        if (ap.length < need) throw new IOException("deflate 解出的数据不够（" + ap.length + " < " + need + "）");
        int p = (int) (recipe.lz4Start - recipe.deflateOut);
        Bytes buf = new Bytes();
        if (recipe.lz4Linked) {
            buf.ensure(65536);
            buf.n = 65536;
        }
        long base = recipe.lz4Out - buf.n;
        for (int bi = 0; bi < recipe.lz4Blocks; bi++) {
            if (p + 4 > ap.length) throw new IOException("LZ4 块超出数据范围");
            int w = (ap[p] & 0xff) | ((ap[p + 1] & 0xff) << 8) | ((ap[p + 2] & 0xff) << 16) | ((ap[p + 3] & 0xff) << 24);
            p += 4;
            int bl = w & 0x7fffffff;
            if (p + bl > ap.length) throw new IOException("LZ4 块超出数据范围");
            if ((w & 0x80000000) != 0) {
                buf.append(ap, p, bl);
            } else if (recipe.lz4Linked) {
                lz4Block(ap, p, bl, buf);
            } else {
                Bytes one = new Bytes();
                lz4Block(ap, p, bl, one);
                buf.append(one.a, 0, one.n);
            }
            p += bl + (recipe.lz4BlockChecksum ? 4 : 0);
        }

        byte[] vend = new byte[recipe.vendorLen];
        for (long[] t : recipe.rawRanges) {
            long q = t[0] - base;
            int ln = (int) t[1];
            long vo = t[2] - recipe.vendor0;
            if (q < 0 || q + ln > buf.n || vo < 0 || vo + ln > vend.length) {
                throw new IOException("位置文件与数据不符（LZ4 输出 " + t[0] + "+" + ln + "）");
            }
            System.arraycopy(buf.a, (int) q, vend, (int) vo, ln);
        }
        for (Recipe.Fill f : recipe.fills) {
            byte[] pat = hexToBytes(f.hex);
            long vo = f.voff - recipe.vendor0;
            if (pat.length == 0 || vo < 0 || vo + f.len > vend.length) throw new IOException("位置文件与数据不符（fill）");
            for (int k = 0; k < f.len; k++) vend[(int) vo + k] = pat[k % pat.length];
        }

        byte[] out = new byte[(int) recipe.fileSize];
        for (Recipe.Extent e : recipe.extents) {
            long off0 = e.phys - recipe.vendor0;
            if (off0 < 0 || off0 + e.plen > vend.length) {
                throw new IOException("位置文件与数据不符（vendor " + e.phys + "+" + e.plen + "）");
            }
            int start = (int) off0;
            int end = start + e.plen;
            if (e.z) {
                int s = start;
                while (s < end && vend[s] == 0) s++;
                Bytes decLz = new Bytes();
                lz4Block(vend, s, end - s, decLz);
                if (e.skip < 0 || e.skip + e.llen > decLz.n) throw new IOException("位置文件与数据不符（extent）");
                if (e.logical < 0 || e.logical + e.llen > out.length) throw new IOException("位置文件与数据不符（logical）");
                System.arraycopy(decLz.a, e.skip, out, (int) e.logical, e.llen);
            } else {
                if (e.llen > e.plen) throw new IOException("位置文件与数据不符（extent）");
                if (e.logical < 0 || e.logical + e.llen > out.length) throw new IOException("位置文件与数据不符（logical）");
                System.arraycopy(vend, start, out, (int) e.logical, e.llen);
            }
        }

        String got = sha256Hex(out);
        if (!got.equalsIgnoreCase(recipe.sha256)) {
            throw new IOException("校验失败：SHA-256 " + got + "，应为 " + recipe.sha256);
        }
        return out;
    }

    static String sha256Hex(byte[] data) throws Exception {
        return hex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static final class OpenBinary {
        String path;
        long size;
        byte[] key;
    }

    private static final class Fus {
        String nonce = "";
        String sig = "";
        final Cipher authCipher;

        Fus() throws Exception {
            authCipher = Cipher.getInstance("AES/ECB/NoPadding");
            authCipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(hexToBytes(AUTH_KEY_HEX), "AES"));
            post("NF_SmartDownloadGenerateNonce.do", "");
        }

        String authz() {
            return "FUS nonce=\"" + nonce + "\", signature=\"" + sig + "\", nc=\"\", type=\"\", realm=\"\", newauth=\"1\"";
        }

        String post(String path, String body) throws IOException {
            HttpsURLConnection c = null;
            try {
                c = (HttpsURLConnection) new URL(FUS_URL + path).openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(60000);
                c.setReadTimeout(120000);
                c.setRequestProperty("Authorization", authz());
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", "application/xml");
                c.setRequestProperty("Accept-Encoding", "identity");
                if (body != null && !body.isEmpty()) c.setRequestProperty("Content-Type", "application/xml");
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    if (body != null) os.write(body.getBytes(StandardCharsets.UTF_8));
                }
                int code = c.getResponseCode();
                if (code >= 400) throw new IOException("三星服务器返回 HTTP " + code + "（" + path + "）");
                String header = c.getHeaderField("NONCE");
                if (header != null && !header.isEmpty()) {
                    nonce = header;
                    byte[] raw = nonce.getBytes(StandardCharsets.UTF_8);
                    byte[] block = new byte[16];
                    Arrays.fill(block, (byte) '0');
                    System.arraycopy(raw, 0, block, 0, Math.min(16, raw.length));
                    sig = hex(authCipher.doFinal(block));
                }
                try (InputStream in = c.getInputStream()) {
                    return new String(readAll(in), StandardCharsets.UTF_8);
                }
            } catch (javax.crypto.BadPaddingException | javax.crypto.IllegalBlockSizeException e) {
                throw new IOException("签名错误：" + e.getMessage());
            } finally {
                if (c != null) c.disconnect();
            }
        }

        OpenBinary openBinary(String fw, String model, String region) throws IOException {
            LinkedHashMap<String, String> put = new LinkedHashMap<>();
            put.put("ACCESS_MODE", "1");
            put.put("BINARY_NATURE", "1");
            put.put("REQUEST_TYPE", "2");
            put.put("LOGIC_CHECK", logicCheck(fw, nonce));
            put.put("BINARY_SW_VERSION", fw);
            put.put("BINARY_LOCAL_CODE", region);
            put.put("BINARY_MODEL_NAME", model);
            String x = post("NF_SmartDownloadBinaryInform.do", msg(put, true));
            Map<String, String> kv = dataMap(x);
            String name = kv.get("BINARY_NAME");
            if (name == null || name.isEmpty()) {
                throw new IOException("三星服务器已不提供 " + model + " " + region + " " + fw.split("/")[0]
                        + "（状态 " + firstStatus(x) + "）。需要新版本的位置文件。");
            }
            int n = name.length();
            int start = Math.max(0, n - 25);
            int end = Math.max(start, Math.max(0, n - 9));
            LinkedHashMap<String, String> put2 = new LinkedHashMap<>();
            put2.put("BINARY_NAME", name);
            put2.put("BINARY_SW_VERSION", fw);
            put2.put("DEVICE_LOCAL_CODE", region);
            put2.put("DEVICE_MODEL_TYPE", kv.get("DEVICE_MODEL_TYPE"));
            put2.put("LOGIC_CHECK", logicCheck(name.substring(start, end), nonce));
            post("NF_SmartDownloadBinaryInitForMass.do", msg(put2, false));
            String keySource = logicCheck(fw, kv.get("LOGIC_VALUE_FACTORY"));
            OpenBinary ob = new OpenBinary();
            try {
                ob.key = MessageDigest.getInstance("MD5").digest(keySource.getBytes(StandardCharsets.UTF_8));
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IOException("MD5 不可用");
            }
            ob.path = kv.get("MODEL_PATH") + name;
            try {
                ob.size = Long.parseLong(kv.get("BINARY_BYTE_SIZE"));
            } catch (RuntimeException e) {
                throw new IOException("三星服务器返回的包大小无法解析");
            }
            return ob;
        }

        byte[] getRange(String path, long a, long b) throws IOException {
            IOException last = null;
            for (int attempt = 0; attempt < 5; attempt++) {
                HttpsURLConnection c = null;
                try {
                    c = (HttpsURLConnection) new URL(CLOUD_URL + path).openConnection();
                    c.setConnectTimeout(60000);
                    c.setReadTimeout(120000);
                    c.setRequestProperty("Authorization", authz());
                    c.setRequestProperty("User-Agent", UA);
                    c.setRequestProperty("Accept-Encoding", "identity");
                    c.setRequestProperty("Range", "bytes=" + a + "-" + b);
                    int code = c.getResponseCode();
                    if (code >= 400) throw new IOException("三星服务器返回 HTTP " + code + "（分段下载）");
                    if (code != 206) throw new NonRetryable("服务器不支持分段下载（HTTP " + code + "）");
                    long want = b - a + 1;
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                    byte[] d = out.toByteArray();
                    if (d.length == want) return d;
                    last = new IOException("下载不完整");
                } catch (NonRetryable e) {
                    throw new IOException(e.getMessage());
                } catch (IOException e) {
                    last = e;
                } finally {
                    if (c != null) c.disconnect();
                }
                if (attempt < 4) {
                    try {
                        Thread.sleep(2000L + attempt * 3000L);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("已取消");
                    }
                }
            }
            throw new IOException("下载失败：" + (last != null ? last.getMessage() : "未知错误"));
        }
    }

    private static final class NonRetryable extends IOException {
        NonRetryable(String message) {
            super(message);
        }
    }

    private static String msg(LinkedHashMap<String, String> put, boolean get) {
        StringBuilder b = new StringBuilder();
        b.append("<FUSMsg><FUSHdr><ProtoVer>1.0</ProtoVer><SessionID>0</SessionID><MsgID>1</MsgID></FUSHdr><FUSBody><Put>");
        if (get) b.append("<CmdID>1</CmdID>");
        for (Map.Entry<String, String> e : put.entrySet()) {
            b.append('<').append(e.getKey()).append("><Data>").append(xmlEscape(e.getValue()))
                    .append("</Data></").append(e.getKey()).append('>');
        }
        b.append("</Put>");
        if (get) b.append("<Get><CmdID>2</CmdID><BINARY_SW_VERSION /></Get>");
        b.append("</FUSBody></FUSMsg>");
        return b.toString();
    }

    private static String xmlEscape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String logicCheck(String input, String nonce) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < nonce.length(); i++) {
            int index = nonce.charAt(i) & 15;
            b.append(index < input.length() ? input.charAt(index) : '.');
        }
        return b.toString();
    }

    private static Map<String, String> dataMap(String xml) throws IOException {
        try {
            Document doc = parseXml(xml);
            Map<String, String> map = new HashMap<>();
            NodeList all = doc.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                Element el = (Element) all.item(i);
                for (Node n = el.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (n.getNodeType() == Node.ELEMENT_NODE && "Data".equals(n.getNodeName())) {
                        map.put(el.getTagName(), n.getTextContent());
                        break;
                    }
                }
            }
            return map;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("无法解析三星服务器返回的 XML：" + e.getMessage());
        }
    }

    private static String firstStatus(String xml) {
        try {
            NodeList list = parseXml(xml).getElementsByTagName("Status");
            return list.getLength() == 0 ? "未知" : list.item(0).getTextContent();
        } catch (Exception e) {
            return "未知";
        }
    }

    private static Document parseXml(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        f.setExpandEntityReferences(false);
        return f.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String hex(byte[] data) {
        StringBuilder b = new StringBuilder(data.length * 2);
        for (byte x : data) b.append(Character.forDigit((x >>> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return b.toString();
    }

    private static byte[] hexToBytes(String s) {
        if ((s.length() & 1) != 0) throw new IllegalArgumentException("bad hex");
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static final class Bytes {
        byte[] a = new byte[1024];
        int n;

        void ensure(int extra) {
            if (n + extra > a.length) {
                int cap = Math.max(a.length * 2, n + extra);
                a = Arrays.copyOf(a, cap);
            }
        }

        void append(byte[] src, int off, int len) {
            ensure(len);
            System.arraycopy(src, off, a, n, len);
            n += len;
        }

        void appendByte(int v) {
            ensure(1);
            a[n++] = (byte) v;
        }

        int get(int i) {
            return a[i] & 0xff;
        }

        byte[] toByteArray() {
            return Arrays.copyOf(a, n);
        }
    }

    /** LZ4 block decoder (raw block format), appending to dst. */
    private static void lz4Block(byte[] src, int off, int len, Bytes dst) throws IOException {
        int i = off, end = off + len;
        while (i < end) {
            int t = src[i++] & 0xff;
            int ln = t >>> 4;
            if (ln == 15) {
                while (true) {
                    if (i >= end) throw new IOException("bad LZ4 block");
                    int b = src[i++] & 0xff;
                    ln += b;
                    if (b != 255) break;
                }
            }
            if (ln > 0) {
                if (i + ln > end) throw new IOException("bad LZ4 literal");
                dst.append(src, i, ln);
                i += ln;
            }
            if (i >= end) break;
            if (i + 2 > end) throw new IOException("bad LZ4 offset");
            int offset = (src[i] & 0xff) | ((src[i + 1] & 0xff) << 8);
            i += 2;
            int ml = t & 15;
            if (ml == 15) {
                while (true) {
                    if (i >= end) throw new IOException("bad LZ4 match");
                    int b = src[i++] & 0xff;
                    ml += b;
                    if (b != 255) break;
                }
            }
            ml += 4;
            int st = dst.n - offset;
            if (offset == 0 || st < 0) throw new IOException("bad LZ4 offset");
            if (offset >= ml) {
                dst.ensure(ml);
                System.arraycopy(dst.a, st, dst.a, dst.n, ml);
                dst.n += ml;
            } else {
                for (int k = 0; k < ml; k++) dst.appendByte(dst.get(st + (k % offset)));
            }
        }
    }

    /** Raw inflate whose first block starts at bit k of the first byte; 32 KB window is zeros. */
    private static byte[] inflateFrom(byte[] raw, int k) throws IOException {
        int lit = 0;
        byte[] data = raw;
        if (k != 0) {
            int aa = -1, bb = -1;
            outer:
            for (int b = 0; b < 8; b++) {
                for (int a = 0; a < 8; a++) {
                    if ((10 * a + 19 * b) % 8 == k && (a != 0 || b != 0)) {
                        aa = a;
                        bb = b;
                        break outer;
                    }
                }
            }
            if (aa < 0) throw new IOException("bad deflate start bit");
            ByteArrayOutputStream bits = new ByteArrayOutputStream();
            for (int i = 0; i < aa + bb; i++) {
                bits.write(0);
                bits.write(1);
                bits.write(0);
                if (i >= aa) {
                    int code = 0b110010000;
                    for (int j = 0; j < 9; j++) bits.write((code >> (8 - j)) & 1);
                }
                for (int j = 0; j < 7; j++) bits.write(0);
            }
            byte[] bitArr = bits.toByteArray();
            int j = bitArr.length / 8;
            byte[] grown = new byte[j + 1 + raw.length - 1];
            for (int i = 0; i < j; i++) {
                int v = 0;
                for (int t = 0; t < 8; t++) v |= bitArr[8 * i + t] << t;
                grown[i] = (byte) v;
            }
            int last = 0;
            for (int t = 0; t < k; t++) last |= bitArr[8 * j + t] << t;
            grown[j] = (byte) (last | (raw[0] & (0xff << k) & 0xff));
            System.arraycopy(raw, 1, grown, j + 1, raw.length - 1);
            data = grown;
            lit = bb;
        }
        Inflater inf = new Inflater(true);
        try {
            inf.setDictionary(new byte[32768]);
            inf.setInput(data);
            Bytes out = new Bytes();
            byte[] buf = new byte[65536];
            while (!inf.finished()) {
                int n;
                try {
                    n = inf.inflate(buf);
                } catch (java.util.zip.DataFormatException e) {
                    throw new IOException("deflate 解压失败：" + e.getMessage());
                }
                if (n > 0) {
                    out.append(buf, 0, n);
                    continue;
                }
                if (inf.finished() || inf.needsInput() || inf.needsDictionary()) break;
                break;
            }
            byte[] full = out.toByteArray();
            if (lit > full.length) throw new IOException("deflate 输出异常");
            return Arrays.copyOfRange(full, lit, full.length);
        } finally {
            inf.end();
        }
    }
}
