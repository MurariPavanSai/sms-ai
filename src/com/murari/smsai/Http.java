package com.murari.smsai;

import java.io.IOException;
import java.util.Map;

/** The only way out to the internet. An interface, so tests can fake it. */
interface Http {
    final class Response {
        final int code; final String body, location;
        Response(int code, String body) { this(code, body, null); }
        Response(int code, String body, String location) { this.code = code; this.body = body == null ? "" : body; this.location = location; }
    }

    Response post(String url, Map<String, String> headers, String json, long timeoutMs) throws IOException;

    /** Fetches one public web page. Does not follow redirects: the caller checks each address first. */
    Response get(String url, long timeoutMs) throws IOException;
}
