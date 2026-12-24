package com.murari.smsai;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Voice calls: the conversation with Gemini and the WebSocket underneath, with a pretend Gemini and a pretend server. */
public class LiveTest extends Fake {
    LiveTest() { super(c -> { throw new IOException("no internet here"); }); }

    /** Gemini's end of the connection. */
    static final class Gemini implements Live.Wire {
        final BlockingQueue<String> toApp = new LinkedBlockingQueue<>(); final BlockingQueue<JSONObject> fromApp = new LinkedBlockingQueue<>();
        volatile String why = ""; volatile boolean closed;
        public void send(String t) throws IOException { if (closed) throw new IOException("Closed"); fromApp.add(new JSONObject(t)); }
        public String receive() throws IOException { try { while (true) { String s = toApp.poll(10, TimeUnit.MILLISECONDS); if (s != null) return s.equals("END") ? null : s; if (closed) return null; } } catch (InterruptedException e) { throw new IOException(e); } }
        public String reason() { return why; }
        public void close() { closed = true; }
        JSONObject next() throws Exception { JSONObject o = fromApp.poll(3, TimeUnit.SECONDS); check(o != null, "nothing was sent to Gemini"); return o; }
        void say(JSONObject content) { toApp.add(new JSONObject().put("serverContent", content).toString()); }
        void call(String id, String name, JSONObject args) { toApp.add(new JSONObject().put("toolCall", new JSONObject().put("functionCalls", new JSONArray().put(new JSONObject().put("id", id).put("name", name).put("args", args)))).toString()); }
    }
    static class Ear implements Live.Caller {
        final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        public void ready(String m) { events.add("ready " + m); }
        public void play(byte[] s) { events.add("play " + Arrays.toString(s)); }
        public void hush() { events.add("hush"); }
        public void words(boolean caller, String t) { events.add((caller ? "caller " : "ai ") + t); }
        String next() throws Exception { String s = events.poll(3, TimeUnit.SECONDS); check(s != null, "the caller got nothing"); return s; }
    }
    static final class Talk {
        final Fake net; final Ear ear = new Ear(); final List<Gemini> wires = Collections.synchronizedList(new ArrayList<>()); final List<String> dialled = Collections.synchronizedList(new ArrayList<>());
        final Live live; volatile String last = "still talking"; final Thread thread;
        /** refuse: how many models turn the call down before one accepts. */
        Talk(Fake net, String key, int refuse, List<Tool> tools) {
            this.net = net;
            live = new Live((host, path, headers) -> {
                dialled.add(host + path + " " + headers);
                Gemini g = new Gemini(); wires.add(g);
                if (wires.size() <= refuse) { g.why = "1011 quota"; g.toApp.add("END"); } else g.toApp.add("{\"setupComplete\":{}}");
                return g;
            }, net, ear, key, "Lisbon, Portugal", tools != null ? tools : Live.tools(net, net, "k", "tav", "Lisbon, Portugal", null));
            thread = new Thread(() -> last = live.run());
            thread.start();
            live.answered();
        }
        Gemini gemini() { return wires.get(wires.size() - 1); }
        void end() throws Exception { live.end(); thread.join(3000); check(!thread.isAlive(), "the call did not end"); }
    }

    public static void main(String[] a) throws Exception {
        whoIsAnswered(); pickingUp(); sound(); conversation(); toolsOnACall(); handover(); failures(); handshake(); frames();
        done("LiveTest");
    }

    static void whoIsAnswered() {
        String mine = "90000 00001";
        for (String same : new String[]{"9000000001", "+919000000001", "09000000001", "+91 90000-00001"}) same(Live.refusal(true, mine, same, "k", 0), null);
        for (String other : new String[]{"9000000002", "+919000000011", "", null, "00001", "Private", "9000000001x2"}) check(Live.refusal(true, mine, other, "k", 0) != null, "answered " + other);
        for (String none : new String[]{"", null, "12345"}) { check(Live.refusal(true, none, none, "k", 0) != null, "answered without a saved number"); check(Live.refusal(true, none, "9000000001", "k", 0) != null, "answered without a saved number"); }
        has(Live.refusal(false, mine, mine, "k", 0), "switched off"); has(Live.refusal(true, mine, mine, " ", 0), "key"); has(Live.refusal(true, mine, mine, null, 0), "key");
        same(Live.refusal(true, mine, mine, "k", Live.DAILY_SECONDS - 1), null); has(Live.refusal(true, mine, mine, "k", Live.DAILY_SECONDS), "hour");
    }

    /** While the phone rings, Gemini is connected but hears and says nothing. */
    static void pickingUp() throws Exception {
        Gemini g = new Gemini(); Ear ear = new Ear(); g.toApp.add("{\"setupComplete\":{}}");
        Live live = new Live((h, p, x) -> g, new LiveTest(), ear, "k", "c", Collections.<Tool>emptyList()); Thread t = new Thread(live::run); t.start();
        same(ear.next(), "ready gemini-live-1"); check(g.next().has("setup"), "setup");
        live.hear(new byte[]{1, 1}); sleep(60); check(g.fromApp.isEmpty(), "nothing is sent before the call is picked up");
        live.answered(); live.answered(); sleep(60);
        has(g.next().toString(), "Say hello"); check(g.fromApp.isEmpty(), "greeted only once");
        live.hear(new byte[]{1, 1}); check(g.next().getJSONObject("realtimeInput").has("audio"), "now it listens");
        live.end(); t.join(3000); check(!t.isAlive(), "ended");
    }

    static byte[] wav(int rate, int channels, int bits, short... samples) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(58 + samples.length * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes()).putInt(50).put("WAVE".getBytes()).put("LIST".getBytes()).putInt(5).put(new byte[6]);   // an extra part of odd length
        b.put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) channels).putInt(rate).putInt(0).putShort((short) 0).putShort((short) bits).put("data".getBytes()).putInt(-1);
        for (short x : samples) b.putShort(x);
        return b.array();
    }
    static void sound() throws Exception {
        same(Arrays.toString(Sound.to24k(wav(24000, 1, 16, (short) 1, (short) -2, (short) 300))), "[1, 0, -2, -1, 44, 1]");
        same(Arrays.toString(Sound.to24k(wav(12000, 1, 16, (short) 0, (short) 100))), "[0, 0, 50, 0, 100, 0, 100, 0]");
        same(Arrays.toString(Sound.to24k(wav(48000, 2, 16, (short) 7, (short) 99, (short) 8, (short) 99, (short) 9, (short) 99, (short) 5, (short) 99))), "[7, 0, 9, 0]");
        same(Sound.to24k(wav(22050, 1, 16, new short[22050])).length, 48000);
        byte[] good = wav(24000, 1, 16, (short) 1);
        for (byte[] bad : new byte[][]{{}, new byte[60], "ID3 not a wave".getBytes(), wav(24000, 1, 8, (short) 1), wav(24000, 6, 16, (short) 1), wav(0, 1, 16, (short) 1), Arrays.copyOf(good, 30)}) {
            boolean threw = false; try { Sound.to24k(bad); } catch (IOException e) { threw = true; } check(threw, "bad sound is refused");
        }
    }

    static void conversation() throws Exception {
        Talk t = new Talk(new LiveTest(), "se cret\n", 0, null);
        t.live.hear(new byte[]{9, 9});   // too early: must not reach Gemini before the setup
        same(t.ear.next(), "ready gemini-live-1");
        JSONObject setup = t.gemini().next().getJSONObject("setup");
        same(setup.getString("model"), "models/gemini-live-1");
        same(setup.getJSONObject("generationConfig").getJSONArray("responseModalities").getString(0), "AUDIO");
        has(t.gemini().next().getJSONObject("realtimeInput").getString("text"), "hello");
        // the key: in a header, without the pasted line break, and nowhere else
        has(t.dialled.get(0), "x-goog-api-key=secret");
        lacks(t.dialled.get(0).substring(0, t.dialled.get(0).indexOf(' ')), "secret");
        lacks(setup.toString(), "secret");

        while (!ready(t)) sleep(5);
        t.live.hear(new byte[]{1, 2, 3, -4});
        JSONObject sound = next(t.gemini(), "audio").getJSONObject("audio");
        same(sound.getString("mimeType"), "audio/pcm;rate=16000");
        same(Arrays.toString(Base64.getDecoder().decode(sound.getString("data"))), "[1, 2, 3, -4]");

        t.gemini().say(new JSONObject().put("inputTranscription", new JSONObject().put("text", "hi there")));
        same(t.ear.next(), "caller hi there");
        t.gemini().say(new JSONObject().put("modelTurn", new JSONObject().put("parts", new JSONArray().put(new JSONObject().put("text", "a thought")).put(audio(5, 6)).put(audio(7, 8)))).put("outputTranscription", new JSONObject().put("text", "Hello")));
        same(t.ear.next(), "ai Hello"); same(t.ear.next(), "play [5, 6]"); same(t.ear.next(), "play [7, 8]");
        t.gemini().say(new JSONObject().put("interrupted", true));
        same(t.ear.next(), "hush");
        t.gemini().toApp.add("{\"usageMetadata\":{},\"somethingNew\":1}");   // unknown messages are ignored
        t.gemini().say(new JSONObject().put("turnComplete", true));
        t.end();
        check(t.gemini().closed, "the connection to Gemini must close when the caller hangs up");
        same(t.last, null);   // the caller hung up: there is nobody left to talk to
        lacks(t.net.notes.toString(), "secret"); lacks(t.net.notes.toString(), "hi there");   // the caller's words are not logged
        t.live.hear(new byte[]{1, 1});   // late sound does no harm

        // sound that arrives while Gemini is still being set up is dropped, not sent
        Gemini slow = new Gemini(); Ear ear = new Ear();
        Live live = new Live((h, p, x) -> slow, new LiveTest(), ear, "k", "c", Collections.<Tool>emptyList());
        live.answered(); new Thread(live::run).start();
        check(slow.next().has("setup"), "the setup comes first");
        live.hear(new byte[]{9, 9}); sleep(30); check(slow.fromApp.isEmpty(), "nothing before Gemini is ready");
        slow.toApp.add("{\"setupComplete\":{}}"); same(ear.next(), "ready gemini-live-1"); check(slow.next().getJSONObject("realtimeInput").has("text"), "then the greeting");
        live.end();

        t = new Talk(new LiveTest(), "k", 0, null); same(t.ear.next(), "ready gemini-live-1");
        t.gemini().why = "1008 session too long"; t.gemini().toApp.add("END"); t.thread.join(3000);
        check(!t.thread.isAlive(), "ends when Gemini ends it"); has(t.net.notes.toString(), "ended by Gemini: 1008 session too long"); same(t.last, Live.LOST);
    }
    static boolean ready(Talk t) throws Exception { t.live.hear(new byte[]{0, 0}); return !t.gemini().fromApp.isEmpty(); }
    static JSONObject audio(int... b) { byte[] x = new byte[b.length]; for (int i = 0; i < b.length; i++) x[i] = (byte) b[i]; return new JSONObject().put("inlineData", new JSONObject().put("mimeType", "audio/pcm;rate=24000").put("data", Base64.getEncoder().encodeToString(x))); }
    /** The next message of this kind, skipping silent sound. */
    static JSONObject next(Gemini g, String kind) throws Exception { while (true) { JSONObject o = g.next(), r = o.optJSONObject("realtimeInput"); if (kind.equals("audio")) { if (r != null && r.has("audio") && !r.toString().contains("\"AAA=\"")) return r; } else if (o.has(kind)) return o.getJSONObject(kind); } }

    static void toolsOnACall() throws Exception {
        // Everything of the owner's is switched on in the pretend phone, and still none of it may be offered to a caller.
        LiveTest net = new LiveTest() {
            @Override public Http.Response get(String url, long ms) { calls.add(new Call(url, Collections.<String, String>emptyMap(), new JSONObject()));
                return url.contains("geocoding") ? ok("{\"results\":[{\"name\":\"Lisbon\",\"admin1\":\"Lisboa\",\"country\":\"Portugal\",\"latitude\":13,\"longitude\":80,\"feature_code\":\"PPLA\"}]}") : new Http.Response(500, "secret page"); }
        };
        net.on.addAll(java.util.EnumSet.allOf(Phone.Part.class));
        List<String> names = new ArrayList<>(); for (Tool t : Live.tools(net, net, "k", "tav", "Lisbon", null)) { names.add(t.name); check(!t.personal && !t.removes, t.name + " must not be personal"); }
        same(names.toString(), "[web_search, weather, places_and_directions]");
        Talk t = new Talk(net, "k", 0, null); same(t.ear.next(), "ready gemini-live-1");
        JSONArray offered = t.gemini().next().getJSONObject("setup").getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations");
        same(offered.length(), 3); same(offered.getJSONObject(1).getString("name"), "weather"); check(offered.getJSONObject(0).getJSONObject("parameters").has("properties"), "parameters");
        for (String private_ : new String[]{"recent_notifications", "send_sms", "reply_to_notification", "add_calendar_event", "find_contact", "read_calendar", "missed_calls", "set_reminder", "save_note", "delete_note", "phone_status"}) {
            lacks(offered.toString(), "\"" + private_ + "\"");
            t.gemini().call("p", private_, new JSONObject().put("name", "Amma").put("text", "x"));   // asked for anyway, by a trick
            JSONObject r = next(t.gemini(), "toolResponse").getJSONArray("functionResponses").getJSONObject(0);
            has(r.getJSONObject("response").getString("error"), "There is no tool");
        }
        same(net.asked.toString(), "[]"); same(net.did.toString(), "[]");

        t.gemini().call("w1", "weather", new JSONObject());   // the service fails: Gemini hears that, and not the page
        JSONObject r = next(t.gemini(), "toolResponse").getJSONArray("functionResponses").getJSONObject(0);
        same(r.getString("id"), "w1"); same(r.getString("name"), "weather"); has(r.getJSONObject("response").getString("error"), "code 500"); lacks(r.toString(), "secret page");
        t.gemini().toApp.add("{\"toolCall\":{\"functionCalls\":[{\"id\":\"w2\",\"name\":\"weather\"}]}}");   // no args at all
        same(next(t.gemini(), "toolResponse").getJSONArray("functionResponses").getJSONObject(0).getString("id"), "w2");
        t.end();

        Tool slow = new Tool("slow", "d", 0) { @Override Out run(JSONObject x, long deadline) throws Exception { check(deadline - System.currentTimeMillis() <= Live.TOOL_MS, "a time limit"); Thread.sleep(150); return new Out("late", "slow"); } };
        Tool good = new Tool("good", "d", 1, "q", "x") { @Override Out run(JSONObject x, long deadline) { return new Out("answer to " + x.getString("q"), "good"); } };
        Tool broken = new Tool("broken", "d", 0) { @Override Out run(JSONObject x, long deadline) { throw new IllegalStateException("private detail"); } };
        t = new Talk(new LiveTest(), "k", 0, Arrays.asList(slow, good, broken)); same(t.ear.next(), "ready gemini-live-1");
        t.gemini().call("s1", "slow", new JSONObject()); t.gemini().call("s2", "slow", new JSONObject());
        t.gemini().toApp.add("{\"toolCallCancellation\":{\"ids\":[\"s1\"]}}");
        t.gemini().call("g", "good", new JSONObject().put("q", "me"));
        r = next(t.gemini(), "toolResponse"); same(r.getJSONArray("functionResponses").getJSONObject(0).getJSONObject("response").getString("result"), "answer to me");   // not held up by the slow one
        r = next(t.gemini(), "toolResponse"); same(r.getJSONArray("functionResponses").getJSONObject(0).getString("id"), "s2");
        sleep(100); check(t.gemini().fromApp.isEmpty(), "a cancelled tool must not answer");
        t.gemini().call("b", "broken", new JSONObject());
        r = next(t.gemini(), "toolResponse"); lacks(r.toString(), "private detail"); has(r.toString(), "It failed");
        lacks(t.net.notes.toString(), "private detail"); has(t.net.notes.toString(), "Voice tool good");
        t.end();
    }

    /** A caller can pass requests on, but hears nothing of what comes out of them. */
    static void handover() throws Exception {
        LiveTest net = new LiveTest(); net.on.addAll(java.util.EnumSet.allOf(Phone.Part.class));
        List<String> out = Collections.synchronizedList(new ArrayList<>());
        Handover.Desk desk = new Handover.Desk() { public void text(String s) { out.add("sms " + s); } public void ask(String r) { out.add("ask " + r); } };
        List<Tool> tools = Live.tools(net, net, "k", "tav", "Lisbon", desk); StringBuilder names = new StringBuilder();
        for (Tool t : tools) { names.append(t.name).append(' '); check(!t.personal && !t.removes, t.name); }
        same(names.toString(), "web_search weather places_and_directions text_to_caller do_by_text ");
        Talk t = new Talk(net, "k", 0, tools); same(t.ear.next(), "ready gemini-live-1");
        String setup = t.gemini().next().getJSONObject("setup").toString(); has(setup, "pass a request on with do_by_text"); lacks(setup, "works only by SMS to this number");
        t.gemini().call("h1", "do_by_text", new JSONObject().put("request", "text Ravi that I am late"));
        String r = next(t.gemini(), "toolResponse").toString(); has(r, "You will not learn the result"); same(out.toString(), "[ask text Ravi that I am late]");
        t.gemini().call("h2", "do_by_text", new JSONObject().put("request", "text Ravi that I am late")); next(t.gemini(), "toolResponse"); same(out.size(), 1);   // the same request twice goes on once
        t.gemini().call("h3", "text_to_caller", new JSONObject().put("text", "**Caf\u00e9 Lua**, Rua Um 5 " + big(400))); next(t.gemini(), "toolResponse"); check(out.get(1).startsWith("sms From your call: Caf\u00e9 Lua, Rua Um 5") && out.get(1).length() == 304, out.get(1));
        t.gemini().call("h4", "do_by_text", new JSONObject()); has(next(t.gemini(), "toolResponse").toString(), "Missing request");
        t.gemini().call("h5", "do_by_text", new JSONObject().put("request", "three")); next(t.gemini(), "toolResponse"); t.gemini().call("h6", "do_by_text", new JSONObject().put("request", "four")); has(next(t.gemini(), "toolResponse").toString(), "3 requests in one call"); same(out.size(), 3);
        lacks(net.notes.toString(), "Ravi"); lacks(net.notes.toString(), "Lua"); same(net.asked.toString(), "[]"); t.end();
        // ten a day, over all calls, and again the next day
        out.clear(); for (int call = 0; call < 5; call++) for (Tool x : new Handover(net, desk).tools()) for (int i = 0; i < 2; i++) try { x.run(new JSONObject().put("text", call + "/" + i).put("request", call + "." + i), 0); } catch (Tool.Problem e) { has(e.getMessage(), "limit"); }
        same(out.size(), 7); net.remember("handedOver", "{\"day\":\"20200101\",\"n\":10}"); new Handover(net, desk).tools().get(1).run(new JSONObject().put("request", "new day"), 0); same(out.size(), 8);
        Handover broken = new Handover(net, new Handover.Desk() { public void text(String s) throws Exception { throw new Tool.Problem("Not sent"); } public void ask(String r2) { } });
        String said = ""; try { broken.tools().get(0).run(new JSONObject().put("text", "x"), 0); } catch (Tool.Problem e) { said = e.getMessage(); } same(said, "Not sent");
    }

    static void failures() throws Exception {
        Talk t = new Talk(new LiveTest(), "k", 2, null);
        same(t.ear.next(), "ready gemini-3.8-live"); same(t.wires.size(), 3);
        check(t.wires.get(0).closed && t.wires.get(1).closed, "refused connections are closed"); has(t.net.notes.toString(), "gemini-live-1: closed: 1011 quota");
        t.end();
        t = new Talk(new LiveTest(), "k", 9, null); t.thread.join(3000);
        same(t.last, Live.UNREACHABLE); has(t.net.notes.toString(), "quota"); check(t.ear.events.isEmpty(), "never ready");
        Live early = new Live((h, p, x) -> { throw new AssertionError("dialled after hanging up"); }, new LiveTest(), new Ear(), "k", "c", Collections.<Tool>emptyList());
        early.end(); same(early.run(), null);
        LiveTest net = new LiveTest();
        Live offline = new Live((h, p, x) -> { throw new java.net.UnknownHostException(h); }, net, new Ear(), "k", "c", Collections.<Tool>emptyList());
        same(offline.run(), Live.UNREACHABLE); has(net.notes.toString(), "gemini-4-live");
        // the caller hangs up while Gemini is still being called
        Gemini never = new Gemini(); Live waiting = new Live((h, p, x) -> never, new LiveTest(), new Ear(), "k", "c", Collections.<Tool>emptyList());
        String[] got = {"?"}; Thread w = new Thread(() -> got[0] = waiting.run()); w.start(); never.next(); waiting.end(); w.join(3000); same(got[0], null);
        // the time limit, also when the caller never says a word
        Gemini g = new Gemini(); g.toApp.add("{\"setupComplete\":{}}");
        Live endless = new Live((h, p, x) -> g, new LiveTest(), new Ear(), "k", "c", Collections.<Tool>emptyList()); endless.answered();
        same(endless.run(200), Live.TOO_LONG); check(g.closed, "closed at the limit");
        // a helper that is gone ends the talk
        Gemini h2 = new Gemini(); h2.toApp.add("{\"setupComplete\":{}}"); LiveTest n2 = new LiveTest();
        Live gone = new Live((h, p, x) -> h2, n2, new Ear() { @Override public void ready(String m) { throw new IllegalStateException("private"); } }, "k", "c", Collections.<Tool>emptyList());
        same(gone.run(), Live.LOST); lacks(n2.notes.toString(), "private"); check(h2.closed, "closed when the helper is gone");
        check(Live.LONGEST_MS < 15 * 60_000, "shorter than Google's limit");
    }

    // --- the WebSocket, against a small real server on this computer
    interface Script { void run(DataInputStream in, OutputStream out, String request) throws Exception; }
    static volatile Throwable serverError;
    static Socket server(boolean goodAccept, String status, Script s) throws Exception {
        ServerSocket door = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        new Thread(() -> {
            try (ServerSocket d = door; Socket c = d.accept()) {
                DataInputStream in = new DataInputStream(c.getInputStream()); StringBuilder b = new StringBuilder();
                while (!b.toString().endsWith("\r\n\r\n")) b.append((char) in.readUnsignedByte());
                String key = b.toString().replaceAll("(?s).*Sec-WebSocket-Key: (\\S+).*", "$1");
                c.getOutputStream().write(("HTTP/1.1 " + status + "\r\nUpgrade: websocket\r\nsec-websocket-accept: " + (goodAccept ? WebSocket.accept(key) : "bm90IHJpZ2h0") + "\r\n\r\n").getBytes("US-ASCII"));
                if (s != null) s.run(in, c.getOutputStream(), b.toString());
            } catch (Throwable e) { serverError = e; }
        }).start();
        return new Socket(InetAddress.getLoopbackAddress(), door.getLocalPort());
    }
    static void handshake() throws Exception {
        same(WebSocket.accept("dGhlIHNhbXBsZSBub25jZQ=="), "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=");   // the example in RFC 6455
        String[] seen = new String[1];
        WebSocket w = new WebSocket(server(true, "101 Switching Protocols", (in, out, rq) -> { seen[0] = rq; out.write(new byte[]{(byte) 0x81, 2, 'o', 'k'}); }), "example.com", "/x?y", Collections.singletonMap("x-goog-api-key", "abc\r\nInjected: yes"));
        same(w.receive(), "ok");
        has(seen[0], "GET /x?y HTTP/1.1\r\nHost: example.com\r\n"); has(seen[0], "x-goog-api-key: abcInjected: yes\r\n");   // a line break in a key cannot add a header
        w.close();
        for (Object[] bad : new Object[][]{{false, "101 Switching Protocols", "Not a WebSocket"}, {true, "403 Forbidden", "403 Forbidden"}, {true, "200 OK", "200 OK"}}) {
            String m = ""; try { new WebSocket(server((Boolean) bad[0], (String) bad[1], null), "h", "/", Collections.<String, String>emptyMap()); } catch (IOException e) { m = e.getMessage(); }
            has(m, (String) bad[2]);
        }
    }
    static byte[] clientFrame(DataInputStream in, int opcode) throws Exception {
        same(in.readUnsignedByte(), 0x80 | opcode); int l = in.readUnsignedByte(); check((l & 128) != 0, "a client must mask what it sends"); long n = l & 127;
        if (n == 126) n = in.readUnsignedShort(); else if (n == 127) n = in.readLong();
        byte[] mask = new byte[4], b = new byte[(int) n]; in.readFully(mask); in.readFully(b); for (int i = 0; i < n; i++) b[i] ^= mask[i & 3]; return b;
    }
    static void frame(OutputStream o, int first, byte[] d) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); b.write(first); int n = d.length;
        if (n < 126) b.write(n); else if (n < 65536) { b.write(126); b.write(n >> 8); b.write(n); } else { b.write(127); for (int i = 7; i >= 0; i--) b.write((int) ((long) n >> 8 * i)); }
        b.write(d); o.write(b.toByteArray());
    }
    static String big(int n) { char[] c = new char[n]; Arrays.fill(c, 'x'); return new String(c); }
    static WebSocket open(Script s) throws Exception { return new WebSocket(server(true, "101 Switching Protocols", s), "h", "/", Collections.<String, String>emptyMap()); }
    static void frames() throws Exception {
        serverError = null;
        WebSocket w = open((in, out, rq) -> {
            for (int n : new int[]{3, 126, 70_000}) { String got = new String(clientFrame(in, 1), "UTF-8"); same(got.length(), n); frame(out, 0x82, got.getBytes("UTF-8")); }   // Gemini answers in binary messages
            frame(out, 0x01, "nam".getBytes()); frame(out, 0x89, "hey".getBytes()); frame(out, 0x00, "ast".getBytes()); frame(out, 0x80, "e \u0B95".getBytes("UTF-8"));   // in pieces, with a ping between
            same(new String(clientFrame(in, 10)), "hey");
            frame(out, 0x8A, new byte[0]); frame(out, 0x88, new byte[]{3, (byte) 240, 'b', 'u', 's', 'y'});
            clientFrame(in, 8);
        });
        for (int n : new int[]{3, 126, 70_000}) { w.send(big(n)); same(w.receive().length(), n); }
        same(w.receive(), "namaste \u0B95"); same(w.receive(), null); same(w.reason(), "1008 busy"); same(w.receive(), null);
        boolean threw = false; try { w.send("x"); } catch (IOException e) { threw = true; } check(threw, "nothing is sent after the end");
        sleep(50); check(serverError == null, "server side: " + serverError);
        for (byte[] bad : new byte[][]{{(byte) 0x81, (byte) 0x82, 1, 2, 3, 4, 5, 6}, {(byte) 0x82, 127, 0, 0, 0, 1, 0, 0, 0, 0}, {(byte) 0x82, 127, -1, 0, 0, 0, 0, 0, 0, 0}, {(byte) 0x83, 0}}) {   // masked, 4 GB, negative, unknown
            threw = false; try { open((in, out, rq) -> { out.write(bad); sleep(100); }).receive(); } catch (IOException e) { threw = true; } check(threw, "bad data ends the connection");
        }
        threw = false; try { open((in, out, rq) -> { }).receive(); } catch (IOException e) { threw = true; } check(threw, "a lost connection is reported");
        WebSocket quiet = open((in, out, rq) -> { try { in.readFully(new byte[500]); } catch (IOException e) { /* closed */ } });
        new Thread(() -> { sleep(100); quiet.close(); }).start();
        same(quiet.receive(), null);   // hanging up wakes the reader
    }
}
