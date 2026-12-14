package net.onyx.loader.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON parser/serializer for the ONYX loader (no external dependencies).
 *
 * <p>Supported: objects (into {@link java.util.LinkedHashMap}), arrays (into
 * {@link java.util.ArrayList}), strings, numbers ({@code Long} or {@code Double}),
 * booleans and {@code null}. Serialization supports the same model.</p>
 */
public final class JsonUtils {

    private JsonUtils() {
    }

    public static Object parse(String text) {
        if (text == null) {
            throw new JsonParseException("null JSON input");
        }
        Parser p = new Parser(text);
        p.skipWs();
        Object value = p.readValue();
        p.skipWs();
        if (!p.atEnd()) {
            throw p.error("unexpected trailing characters");
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) {
        Object o = parse(text);
        if (!(o instanceof Map)) {
            throw new JsonParseException("expected a JSON object");
        }
        return (Map<String, Object>) o;
    }

    public static String write(Object value, boolean pretty) {
        StringBuilder sb = new StringBuilder();
        writeValue(sb, value, pretty, 0);
        return sb.toString();
    }

    // ------------------------------------------------------------------ helpers

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asList(Object o) {
        return o instanceof List ? (List<Object>) o : null;
    }

    /** Coerces strings/numbers/booleans to a string; null for structures. */
    public static String asString(Object o) {
        if (o == null || o instanceof Map || o instanceof List) {
            return null;
        }
        return String.valueOf(o);
    }

    public static String string(Map<String, Object> map, String key) {
        return map == null ? null : asString(map.get(key));
    }

    public static List<String> stringList(Map<String, Object> map, String key) {
        Object raw = map == null ? null : map.get(key);
        List<String> out = new ArrayList<>();
        if (raw instanceof List) {
            for (Object e : (List<?>) raw) {
                String s = asString(e);
                if (s != null) out.add(s);
            }
        } else if (raw instanceof String) {
            out.add((String) raw);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Map<String, Object> map, String key) {
        Object raw = map == null ? null : map.get(key);
        return raw instanceof Map ? (Map<String, Object>) raw : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> list(Map<String, Object> map, String key) {
        Object raw = map == null ? null : map.get(key);
        return raw instanceof List ? (List<Object>) raw : null;
    }

    public static boolean bool(Map<String, Object> map, String key, boolean def) {
        Object raw = map == null ? null : map.get(key);
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        return def;
    }

    public static Object get(Map<String, Object> map, String key, Object def) {
        if (map == null) return def;
        Object v = map.get(key);
        return v == null ? def : v;
    }

    // ------------------------------------------------------------------ writer

    private static void writeValue(StringBuilder sb, Object value, boolean pretty, int depth) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String) {
            writeString(sb, (String) value);
        } else if (value instanceof Boolean || value instanceof Number) {
            sb.append(value);
        } else if (value instanceof Map) {
            writeMap(sb, (Map<?, ?>) value, pretty, depth);
        } else if (value instanceof Iterable) {
            writeList(sb, (Iterable<?>) value, pretty, depth);
        } else {
            writeString(sb, String.valueOf(value));
        }
    }

    private static void writeMap(StringBuilder sb, Map<?, ?> map, boolean pretty, int depth) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            newline(sb, pretty, depth + 1);
            writeString(sb, String.valueOf(e.getKey()));
            sb.append(pretty ? ": " : ":");
            writeValue(sb, e.getValue(), pretty, depth + 1);
        }
        if (!map.isEmpty()) newline(sb, pretty, depth);
        sb.append('}');
    }

    private static void writeList(StringBuilder sb, Iterable<?> list, boolean pretty, int depth) {
        sb.append('[');
        boolean first = true;
        for (Object e : list) {
            if (!first) sb.append(',');
            first = false;
            newline(sb, pretty, depth + 1);
            writeValue(sb, e, pretty, depth + 1);
        }
        if (!first) newline(sb, pretty, depth);
        sb.append(']');
    }

    private static void newline(StringBuilder sb, boolean pretty, int depth) {
        if (pretty) {
            sb.append('\n');
            for (int i = 0; i < depth; i++) sb.append("  ");
        }
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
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

    // ------------------------------------------------------------------ parser

    public static class JsonParseException extends RuntimeException {
        public JsonParseException(String message) {
            super(message);
        }
    }

    private static final class Parser {
        private final String s;
        private int i;

        Parser(String s) {
            this.s = s;
        }

        boolean atEnd() {
            return i >= s.length();
        }

        JsonParseException error(String message) {
            return new JsonParseException(message + " at index " + i);
        }

        void skipWs() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    i++;
                } else {
                    break;
                }
            }
        }

        Object readValue() {
            if (atEnd()) throw error("unexpected end of JSON");
            char c = s.charAt(i);
            switch (c) {
                case '{': return readObject();
                case '[': return readArray();
                case '"': return readString();
                case 't': expectWord("true"); return Boolean.TRUE;
                case 'f': expectWord("false"); return Boolean.FALSE;
                case 'n': expectWord("null"); return null;
                default: return readNumber();
            }
        }

        private void expectWord(String word) {
            if (!s.startsWith(word, i)) throw error("invalid literal");
            i += word.length();
        }

        private Map<String, Object> readObject() {
            Map<String, Object> map = new java.util.LinkedHashMap<>();
            i++; // {
            skipWs();
            if (!atEnd() && s.charAt(i) == '}') {
                i++;
                return map;
            }
            while (true) {
                skipWs();
                if (atEnd() || s.charAt(i) != '"') throw error("expected object key");
                String key = readString();
                skipWs();
                if (atEnd() || s.charAt(i) != ':') throw error("expected ':' after key");
                i++;
                skipWs();
                map.put(key, readValue());
                skipWs();
                if (atEnd()) throw error("unterminated object");
                char c = s.charAt(i);
                if (c == ',') {
                    i++;
                } else if (c == '}') {
                    i++;
                    return map;
                } else {
                    throw error("expected ',' or '}' in object");
                }
            }
        }

        private List<Object> readArray() {
            List<Object> list = new ArrayList<>();
            i++; // [
            skipWs();
            if (!atEnd() && s.charAt(i) == ']') {
                i++;
                return list;
            }
            while (true) {
                skipWs();
                list.add(readValue());
                skipWs();
                if (atEnd()) throw error("unterminated array");
                char c = s.charAt(i);
                if (c == ',') {
                    i++;
                } else if (c == ']') {
                    i++;
                    return list;
                } else {
                    throw error("expected ',' or ']' in array");
                }
            }
        }

        private String readString() {
            StringBuilder sb = new StringBuilder();
            i++; // opening quote
            while (true) {
                if (atEnd()) throw error("unterminated string");
                char c = s.charAt(i++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (atEnd()) throw error("unterminated escape");
                    char e = s.charAt(i++);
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
                            if (i + 4 > s.length()) throw error("invalid unicode escape");
                            sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                            i += 4;
                            break;
                        default: throw error("invalid escape '\\" + e + "'");
                    }
                } else {
                    sb.append(c);
                }
            }
        }

        private Object readNumber() {
            int start = i;
            while (!atEnd()) {
                char c = s.charAt(i);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    i++;
                } else {
                    break;
                }
            }
            if (start == i) throw error("invalid JSON value");
            String num = s.substring(start, i);
            if (num.indexOf('.') >= 0 || num.indexOf('e') >= 0 || num.indexOf('E') >= 0) {
                return Double.parseDouble(num);
            }
            try {
                return Long.parseLong(num);
            } catch (NumberFormatException e) {
                return Double.parseDouble(num);
            }
        }
    }
}
