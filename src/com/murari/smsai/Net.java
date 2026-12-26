package com.murari.smsai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** HTTPS requests. Retries dropped connections, but not a server that is simply slow. */
final class Net implements Http {
    private static final int MAX_PAGE_BYTES = 1_500_000;
    private static final Pattern CHARSET = Pattern.compile("(?i)charset\\s*=\\s*[\"']?([\\w-]+)");

    @Override public Response post(String url, Map<String, String> headers, String json, long timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        IOException last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                if (attempt > 0) Thread.sleep(2000L * attempt);
                long left = deadline - System.currentTimeMillis();
                if (left < 500 && last != null) break;
                return once(url, headers, json, left);
            } catch (java.net.SocketTimeoutException e) {
                if (!String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("connect")) throw e;
                last = e;
            } catch (IOException e) {
                last = e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Stopped", e);
            }
        }
        throw last;
    }

    @Override public Response get(String url, long timeoutMs) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Only https pages are opened");
        // A page address must not reach the router or other devices at home.
        for (InetAddress a : InetAddress.getAllByName(new URL(url).getHost())) if (!isPublic(a)) throw new IOException("Not a public address");
        return once(url, Collections.<String, String>emptyMap(), null, timeoutMs);
    }

    static boolean isPublic(InetAddress a) {
        byte[] b = a.getAddress();
        boolean shared = b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;   // 100.64.0.0/10, inside the mobile network
        boolean uniqueLocal = b.length == 16 && (b[0] & 0xfe) == 0xfc;
        return !(a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress() || a.isMulticastAddress() || shared || uniqueLocal);
    }

    /** A POST if there is a body, otherwise a GET. */
    private static Response once(String url, Map<String, String> headers, String json, long timeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout((int) Math.max(1, Math.min(10_000, timeoutMs)));
            c.setReadTimeout((int) Math.max(1, timeoutMs));
            for (Map.Entry<String, String> h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
            if (json == null) {
                c.setInstanceFollowRedirects(false);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; Dotline/1.9)");
                c.setRequestProperty("Accept", "text/html,text/plain,application/json;q=0.9");
                c.setRequestProperty("Accept-Language", ReadPage.languages(Locale.getDefault()));
            } else {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream o = c.getOutputStream()) { o.write(body); }
            }
            int code = c.getResponseCode();
            String type = String.valueOf(c.getContentType()).toLowerCase(Locale.ROOT);
            if (json == null && code == 200 && !type.matches(".*(text/|json|xml|null).*")) {
                c.disconnect();
                return new Response(415, "Not a text page: " + type);
            }
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            boolean whole = true;
            if (in != null) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (json == null && out.size() > MAX_PAGE_BYTES) { whole = false; break; }
                }
                if (whole) in.close(); else c.disconnect();
            }
            return new Response(code, new String(out.toByteArray(), json == null ? charset(type, out.toByteArray()) : StandardCharsets.UTF_8), c.getHeaderField("Location"));
        } catch (IOException e) {
            c.disconnect();   // on success the connection stays open, so the next call skips the handshake
            throw e;
        }
    }

    private static Charset charset(String type, byte[] page) {
        Matcher m = CHARSET.matcher(type);
        if (!m.find()) m = CHARSET.matcher(new String(page, 0, Math.min(page.length, 2048), StandardCharsets.ISO_8859_1));
        try { return m.find(0) ? Charset.forName(m.group(1)) : StandardCharsets.UTF_8; } catch (IllegalArgumentException e) { return StandardCharsets.UTF_8; }
    }
}
