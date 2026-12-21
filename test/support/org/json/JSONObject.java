package org.json;

import java.util.LinkedHashMap;
import java.util.Map;

/** Host-JVM test shim of Android's built-in org.json.JSONObject (subset used by the app core). */
public class JSONObject {

    private final Map<String, Object> map = new LinkedHashMap<>();

    public JSONObject() {
    }

    public JSONObject(String source) throws JSONException {
        Object parsed = JsonSupport.parse(source);
        if (!(parsed instanceof Map)) throw new JSONException("Not a JSON object");
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) parsed;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            map.put(e.getKey(), JsonSupport.wrap(e.getValue()));
        }
    }

    static JSONObject fromMap(Map<String, Object> source) {
        JSONObject obj = new JSONObject();
        for (Map.Entry<String, Object> e : source.entrySet()) {
            obj.map.put(e.getKey(), JsonSupport.wrap(e.getValue()));
        }
        return obj;
    }

    Map<String, Object> raw() {
        return map;
    }

    public JSONObject put(String key, Object value) throws JSONException {
        if (value == null) map.remove(key);
        else map.put(key, value);
        return this;
    }

    public JSONObject put(String key, boolean value) throws JSONException {
        map.put(key, value);
        return this;
    }

    public JSONObject put(String key, int value) throws JSONException {
        map.put(key, value);
        return this;
    }

    public JSONObject put(String key, long value) throws JSONException {
        map.put(key, value);
        return this;
    }

    public JSONObject put(String key, double value) throws JSONException {
        map.put(key, value);
        return this;
    }

    public boolean has(String key) {
        return map.containsKey(key);
    }

    public Object opt(String key) {
        return map.get(key);
    }

    public String optString(String key) {
        return optString(key, "");
    }

    public String optString(String key, String fallback) {
        Object v = map.get(key);
        return v == null ? fallback : String.valueOf(v);
    }

    public int optInt(String key, int fallback) {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).intValue();
        try {
            return Integer.parseInt(optString(key, ""));
        } catch (Exception e) {
            return fallback;
        }
    }

    public long optLong(String key, long fallback) {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.parseLong(optString(key, ""));
        } catch (Exception e) {
            return fallback;
        }
    }

    public boolean optBoolean(String key, boolean fallback) {
        Object v = map.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v != null) {
            String s = String.valueOf(v).trim();
            if (s.equalsIgnoreCase("true")) return true;
            if (s.equalsIgnoreCase("false")) return false;
        }
        return fallback;
    }

    public String getString(String key) throws JSONException {
        Object v = map.get(key);
        if (v == null) throw new JSONException("No value for " + key);
        return String.valueOf(v);
    }

    public int getInt(String key) throws JSONException {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).intValue();
        throw new JSONException("Not an int: " + key);
    }

    public boolean getBoolean(String key) throws JSONException {
        Object v = map.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        throw new JSONException("Not a boolean: " + key);
    }

    public JSONObject getJSONObject(String key) throws JSONException {
        Object v = map.get(key);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Not an object: " + key);
    }

    public int length() {
        return map.size();
    }

    @Override
    public String toString() {
        return JsonSupport.stringify(map);
    }
}
