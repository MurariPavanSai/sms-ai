package com.murari.smsai;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/** One question to Claude ("++"), with the same tools as Gemini. */
final class Claude implements Agent.Chat {
    static final String MODEL = "claude-haiku-5-5";
    private final Http http; private final String key, system;
    private final JSONArray tools = new JSONArray(), messages = new JSONArray();

    Claude(Http http, String key, String system, String question, List<Tool> tools) throws Exception {
        this.http = http; this.key = key; this.system = system;
        for (Tool t : tools) this.tools.put(new JSONObject().put("name", t.name).put("description", t.description).put("input_schema", t.parameters));
        messages.put(new JSONObject().put("role", "user").put("content", question));
    }

    @Override public Agent.Turn next(boolean mayUseTools, long deadline) throws Exception {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-api-key", key);
        h.put("anthropic-version", "2023-06-01");
        // The model thinks before answering and that counts towards max_tokens, so leave room for both.
        JSONObject body = new JSONObject().put("model", MODEL).put("max_tokens", 4000).put("system", system).put("messages", messages)
                .put("output_config", new JSONObject().put("effort", "low"));
        if (tools.length() > 0) body.put("tools", tools).put("tool_choice", new JSONObject().put("type", mayUseTools ? "auto" : "none"));
        Http.Response r = http.post("https://api.anthropic.com/v1/messages", h, body.toString(), Math.min(30_000, Tool.left(deadline)));
        if (r.code != 200) throw new Brain.ApiException("Claude", r.code, r.body);

        JSONArray content = new JSONObject(r.body).optJSONArray("content");
        messages.put(new JSONObject().put("role", "assistant").put("content", content == null ? new JSONArray() : content));
        StringBuilder text = new StringBuilder();
        List<Agent.Call> calls = new ArrayList<>();
        for (int i = 0; content != null && i < content.length(); i++) {
            JSONObject c = content.getJSONObject(i);
            if ("text".equals(c.optString("type"))) text.append(c.optString("text"));
            if (mayUseTools && "tool_use".equals(c.optString("type"))) calls.add(new Agent.Call(c.optString("id"), c.optString("name"), c.optJSONObject("input")));
        }
        return new Agent.Turn(text.toString().trim(), calls, MODEL);
    }

    @Override public void push(String text) throws Exception { messages.put(new JSONObject().put("role", "user").put("content", text)); }

    @Override public void add(List<Agent.Result> done) throws Exception {
        JSONArray content = new JSONArray();
        for (Agent.Result r : done) content.put(new JSONObject().put("type", "tool_result").put("tool_use_id", r.call.id).put("content", r.text).put("is_error", r.error));
        messages.put(new JSONObject().put("role", "user").put("content", content));
    }
}
