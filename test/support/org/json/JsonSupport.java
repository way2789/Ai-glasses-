package org.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tiny JSON parser/writer backing the host-JVM org.json test shim.
 * Not shipped in the APK — tests compile against this instead of android.jar's stub org.json.
 */
final class JsonSupport {

    private final String s;
    private int pos;

    private JsonSupport(String text) {
        this.s = text == null ? "" : text;
    }

    static Object parse(String text) throws JSONException {
        JsonSupport p = new JsonSupport(text);
        p.skipWs();
        Object value = p.readValue();
        p.skipWs();
        if (p.pos != p.s.length()) throw new JSONException("Trailing data at " + p.pos);
        return value;
    }

    static Object wrap(Object value) {
        if (value instanceof Map) return JSONObject.fromMap((Map<String, Object>) value);
        if (value instanceof List) return JSONArray.fromList((List<Object>) value);
        return value;
    }

    private void skipWs() {
        while (pos < s.length() && Character.isWhitespace(s.charAt(pos))) pos++;
    }

    private Object readValue() throws JSONException {
        if (pos >= s.length()) throw new JSONException("Unexpected end of JSON");
        char c = s.charAt(pos);
        if (c == '{') return readObject();
        if (c == '[') return readArray();
        if (c == '"') return readString();
        if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
        if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
        if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
        return readNumber();
    }

    private Map<String, Object> readObject() throws JSONException {
        Map<String, Object> map = new LinkedHashMap<>();
        pos++; // {
        skipWs();
        if (pos < s.length() && s.charAt(pos) == '}') { pos++; return map; }
        while (true) {
            skipWs();
            if (pos >= s.length() || s.charAt(pos) != '"') throw new JSONException("Expected key at " + pos);
            String key = readString();
            skipWs();
            if (pos >= s.length() || s.charAt(pos) != ':') throw new JSONException("Expected ':' at " + pos);
            pos++;
            skipWs();
            Object value = readValue();
            map.put(key, value);
            skipWs();
            if (pos >= s.length()) throw new JSONException("Unterminated object");
            char c = s.charAt(pos++);
            if (c == '}') break;
            if (c != ',') throw new JSONException("Expected ',' or '}' at " + (pos - 1));
        }
        return map;
    }

    private List<Object> readArray() throws JSONException {
        List<Object> list = new ArrayList<>();
        pos++; // [
        skipWs();
        if (pos < s.length() && s.charAt(pos) == ']') { pos++; return list; }
        while (true) {
            skipWs();
            list.add(readValue());
            skipWs();
            if (pos >= s.length()) throw new JSONException("Unterminated array");
            char c = s.charAt(pos++);
            if (c == ']') break;
            if (c != ',') throw new JSONException("Expected ',' or ']' at " + (pos - 1));
        }
        return list;
    }

    private String readString() throws JSONException {
        pos++; // opening quote
        StringBuilder sb = new StringBuilder();
        while (pos < s.length()) {
            char c = s.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                if (pos >= s.length()) break;
                char e = s.charAt(pos++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (pos + 4 > s.length()) throw new JSONException("Bad \\u escape");
                        sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                        pos += 4;
                        break;
                    default:
                        throw new JSONException("Bad escape \\" + e);
                }
            } else {
                sb.append(c);
            }
        }
        throw new JSONException("Unterminated string");
    }

    private Object readNumber() throws JSONException {
        int start = pos;
        while (pos < s.length()) {
            char c = s.charAt(pos);
            if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') pos++;
            else break;
        }
        if (start == pos) throw new JSONException("Unexpected character at " + pos);
        String num = s.substring(start, pos);
        try {
            if (num.indexOf('.') >= 0 || num.indexOf('e') >= 0 || num.indexOf('E') >= 0) {
                return Double.parseDouble(num);
            }
            long l = Long.parseLong(num);
            if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) return (int) l;
            return l;
        } catch (NumberFormatException e) {
            throw new JSONException("Bad number: " + num);
        }
    }

    static String stringify(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object value) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof JSONObject) {
            write(sb, ((JSONObject) value).raw());
        } else if (value instanceof JSONArray) {
            write(sb, ((JSONArray) value).raw());
        } else if (value instanceof Map) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) value).entrySet()) {
                if (!first) sb.append(',');
                first = false;
                writeString(sb, String.valueOf(e.getKey()));
                sb.append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
        } else if (value instanceof List) {
            sb.append('[');
            boolean first = true;
            for (Object o : (List<?>) value) {
                if (!first) sb.append(',');
                first = false;
                write(sb, o);
            }
            sb.append(']');
        } else if (value instanceof Boolean || value instanceof Number) {
            sb.append(value);
        } else {
            writeString(sb, String.valueOf(value));
        }
    }

    private static void writeString(StringBuilder sb, String text) {
        sb.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }
}
