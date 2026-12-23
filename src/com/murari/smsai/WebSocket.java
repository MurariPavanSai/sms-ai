package com.murari.smsai;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** A small WebSocket client (RFC 6455). Android has none built in, and this app uses no libraries. */
final class WebSocket implements Live.Wire {
    private static final int MAX_MESSAGE = 8_000_000;
    private final Socket socket; private final DataInputStream in; private final OutputStream out;
    private final SecureRandom random = new SecureRandom();
    private volatile String reason = "";
    private volatile boolean closed;

    /** Opens a secure connection. The headers hold the key, so the server's certificate must be for this very host. */
    static WebSocket open(String host, String path, Map<String, String> headers, int timeoutMs) throws IOException {
        Socket plain = null; IOException last = null;
        for (InetAddress a : InetAddress.getAllByName(host)) {
            Socket s = new Socket();
            try { s.connect(new InetSocketAddress(a, 443), timeoutMs); plain = s; break; } catch (IOException e) { last = e; s.close(); }
        }
        if (plain == null) throw last != null ? last : new IOException("No address for " + host);
        try {
            plain.setSoTimeout(timeoutMs);
            SSLSocket s = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, 443, true);
            SSLParameters p = s.getSSLParameters();
            p.setEndpointIdentificationAlgorithm("HTTPS");   // without this Java accepts any valid certificate, for any host
            s.setSSLParameters(p);
            s.startHandshake();
            return new WebSocket(s, host, path, headers);
        } catch (IOException e) { plain.close(); throw e; }
    }

    WebSocket(Socket socket, String host, String path, Map<String, String> headers) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = new BufferedOutputStream(socket.getOutputStream());
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String key = Base64.getEncoder().encodeToString(nonce);
        StringBuilder b = new StringBuilder("GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: " + key + "\r\n");
        for (Map.Entry<String, String> h : headers.entrySet()) b.append(h.getKey()).append(": ").append(h.getValue().replaceAll("[\\r\\n]", "")).append("\r\n");
        out.write(b.append("\r\n").toString().getBytes(StandardCharsets.UTF_8));
        out.flush();

        String status = line(), accept = "";
        for (String l; !(l = line()).isEmpty(); ) if (l.toLowerCase(java.util.Locale.ROOT).startsWith("sec-websocket-accept:")) accept = l.substring(21).trim();
        if (!status.matches("HTTP/1\\.1 101\\b.*")) throw new IOException("The server answered " + Brain.shorten(status.replaceFirst("^HTTP/1\\.1 ", ""), 80));
        if (!accept.equals(accept(key))) throw new IOException("Not a WebSocket server");
        socket.setSoTimeout(0);   // a quiet caller is normal. The call itself ends the connection
    }

    static String accept(String key) throws IOException {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }

    private String line() throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.readUnsignedByte()) != '\n'; ) { if (b.length() > 8000) throw new IOException("Header too long"); if (c != '\r') b.append((char) c); }
        return b.toString();
    }

    @Override public void send(String text) throws IOException { frame(1, text.getBytes(StandardCharsets.UTF_8)); }

    private synchronized void frame(int opcode, byte[] data) throws IOException {
        if (closed) throw new IOException("Closed");
        int n = data.length;
        out.write(0x80 | opcode);
        if (n < 126) out.write(0x80 | n);
        else if (n < 65536) { out.write(0x80 | 126); out.write(n >> 8); out.write(n); }
        else { out.write(0x80 | 127); for (int i = 7; i >= 0; i--) out.write((int) ((long) n >> 8 * i)); }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        out.write(mask);
        byte[] hidden = new byte[n];
        for (int i = 0; i < n; i++) hidden[i] = (byte) (data[i] ^ mask[i & 3]);
        out.write(hidden);
        out.flush();
    }

    /** Waits for the next whole message. Null once the connection has ended. */
    @Override public String receive() throws IOException {
        ByteArrayOutputStream message = new ByteArrayOutputStream();
        try {
            while (true) {
                int first = in.readUnsignedByte(), second = in.readUnsignedByte(), opcode = first & 15;
                long n = second & 127;
                if (n == 126) n = in.readUnsignedShort(); else if (n == 127) n = in.readLong();
                if (n < 0 || n + message.size() > MAX_MESSAGE || (second & 128) != 0) throw new IOException("Bad frame");
                byte[] data = new byte[(int) n];
                in.readFully(data);
                if (opcode == 9) { frame(10, data); continue; }
                if (opcode == 10) continue;
                if (opcode == 8) {
                    if (n >= 2) reason = ((data[0] & 255) << 8 | data[1] & 255) + " " + Brain.shorten(new String(data, 2, (int) n - 2, StandardCharsets.UTF_8), 200);
                    close();
                    return null;
                }
                if (opcode > 2) throw new IOException("Bad frame");
                message.write(data);
                if ((first & 128) != 0) return new String(message.toByteArray(), StandardCharsets.UTF_8);   // Gemini sends its JSON as binary messages
            }
        } catch (IOException e) {
            if (closed) return null;
            close();
            throw e;
        }
    }

    @Override public String reason() { return reason; }

    @Override public void close() {
        try { if (!closed) frame(8, new byte[]{3, (byte) 232}); } catch (IOException e) { /* it is ending anyway */ }
        closed = true;
        try { socket.close(); } catch (IOException e) { /* already gone */ }
    }
}
