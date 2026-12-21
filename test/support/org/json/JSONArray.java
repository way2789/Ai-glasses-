package org.json;

import java.util.ArrayList;
import java.util.List;

/** Host-JVM test shim of Android's built-in org.json.JSONArray (subset used by the app core). */
public class JSONArray {

    private final List<Object> list = new ArrayList<>();

    public JSONArray() {
    }

    public JSONArray(String source) throws JSONException {
        Object parsed = JsonSupport.parse(source);
        if (!(parsed instanceof List)) throw new JSONException("Not a JSON array");
        @SuppressWarnings("unchecked")
        List<Object> l = (List<Object>) parsed;
        for (Object o : l) list.add(JsonSupport.wrap(o));
    }

    static JSONArray fromList(List<Object> source) {
        JSONArray arr = new JSONArray();
        for (Object o : source) arr.list.add(JsonSupport.wrap(o));
        return arr;
    }

    List<Object> raw() {
        return list;
    }

    public JSONArray put(Object value) {
        list.add(value);
        return this;
    }

    public int length() {
        return list.size();
    }

    public Object get(int index) throws JSONException {
        if (index < 0 || index >= list.size()) throw new JSONException("Index out of range: " + index);
        return list.get(index);
    }

    public JSONObject getJSONObject(int index) throws JSONException {
        Object v = get(index);
        if (v instanceof JSONObject) return (JSONObject) v;
        throw new JSONException("Not an object at " + index);
    }

    public JSONObject optJSONObject(int index) {
        if (index < 0 || index >= list.size()) return null;
        Object v = list.get(index);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    public String optString(int index, String fallback) {
        if (index < 0 || index >= list.size()) return fallback;
        Object v = list.get(index);
        return v == null ? fallback : String.valueOf(v);
    }

    @Override
    public String toString() {
        return JsonSupport.stringify(list);
    }
}
