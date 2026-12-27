package io.github.ch3225.fifteenkey.core.score;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极小的 JSON 解析器，只服务预置乐谱：对象、数组、字符串、数字、true/false/null。
 * 每个值记录起始行号，供 {@link PresetFormatException} 报告位置。值的类型：
 * {@code Map<String, Node>}（保持文件顺序）、{@code List<Node>}、{@code String}、{@code Double}、{@code Boolean}、null。
 */
final class PresetJson {
    /** 一个 JSON 值及其所在行。 */
    record Node(Object value, int line) {
    }

    private final String src;
    private final String source;
    private int pos;
    private int line = 1;

    private PresetJson(String src, String source) {
        this.src = src;
        this.source = source;
    }

    static Node parse(String text, String source) {
        String t = text.startsWith("\uFEFF") ? text.substring(1) : text;
        PresetJson p = new PresetJson(t, source);
        Node n = p.value();
        p.skipWs();
        if (p.pos < p.src.length()) throw p.err("unexpected text after the end of the JSON value");
        return n;
    }

    private PresetFormatException err(String msg) {
        return new PresetFormatException(source, line, msg);
    }

    private void skipWs() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == '\n') {
                line++;
                pos++;
            } else if (c == ' ' || c == '\t' || c == '\r') {
                pos++;
            } else {
                break;
            }
        }
    }

    private Node value() {
        skipWs();
        if (pos >= src.length()) throw err("unexpected end of file");
        int ln = line;
        char c = src.charAt(pos);
        if (c == '{') return new Node(object(), ln);
        if (c == '[') return new Node(array(), ln);
        if (c == '"') return new Node(string(), ln);
        if (src.startsWith("true", pos)) {
            pos += 4;
            return new Node(Boolean.TRUE, ln);
        }
        if (src.startsWith("false", pos)) {
            pos += 5;
            return new Node(Boolean.FALSE, ln);
        }
        if (src.startsWith("null", pos)) {
            pos += 4;
            return new Node(null, ln);
        }
        if (c == '-' || (c >= '0' && c <= '9')) {
            int start = pos;
            while (pos < src.length() && "+-.eE0123456789".indexOf(src.charAt(pos)) >= 0) pos++;
            try {
                return new Node(Double.parseDouble(src.substring(start, pos)), ln);
            } catch (NumberFormatException e) {
                throw err("bad number \"" + src.substring(start, pos) + "\"");
            }
        }
        throw err("unexpected character '" + c + "'");
    }

    private Map<String, Node> object() {
        Map<String, Node> m = new LinkedHashMap<>();
        pos++; // {
        skipWs();
        if (pos < src.length() && src.charAt(pos) == '}') {
            pos++;
            return m;
        }
        while (true) {
            skipWs();
            if (pos >= src.length() || src.charAt(pos) != '"') throw err("expected a field name in double quotes");
            int keyLine = line;
            String key = string();
            skipWs();
            if (pos >= src.length() || src.charAt(pos) != ':') throw err("expected ':' after field name \"" + key + "\"");
            pos++;
            Node v = value();
            if (m.containsKey(key)) throw new PresetFormatException(source, keyLine, "duplicate field \"" + key + "\"");
            m.put(key, v);
            skipWs();
            if (pos >= src.length()) throw err("unexpected end of file inside an object");
            char c = src.charAt(pos++);
            if (c == '}') return m;
            if (c != ',') throw err("expected ',' or '}' but found '" + c + "'");
        }
    }

    private List<Node> array() {
        List<Node> l = new ArrayList<>();
        pos++; // [
        skipWs();
        if (pos < src.length() && src.charAt(pos) == ']') {
            pos++;
            return l;
        }
        while (true) {
            l.add(value());
            skipWs();
            if (pos >= src.length()) throw err("unexpected end of file inside an array");
            char c = src.charAt(pos++);
            if (c == ']') return l;
            if (c != ',') throw err("expected ',' or ']' but found '" + c + "'");
        }
    }

    private String string() {
        pos++; // "
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= src.length()) throw err("unterminated string");
            char c = src.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c == '\n') throw err("line break inside a string");
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (pos >= src.length()) throw err("unterminated string");
            char e = src.charAt(pos++);
            switch (e) {
                case '"', '\\', '/' -> sb.append(e);
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    if (pos + 4 > src.length()) throw err("bad \\u escape");
                    try {
                        sb.append((char) Integer.parseInt(src.substring(pos, pos + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw err("bad \\u escape");
                    }
                    pos += 4;
                }
                default -> throw err("bad escape \\" + e);
            }
        }
    }
}
