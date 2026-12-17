package org.annibale.firmware;

import java.util.LinkedHashMap;
import java.util.Map;

/** Minimal JSON reader for the bundled firmware recipe (objects, arrays, strings, integers, booleans). */
final class Json {
    private Json() {
    }

    static Object parse(String text) {
        Parser p = new Parser(text);
        p.ws();
        Object value = p.value();
        p.ws();
        if (p.i != text.length()) throw new IllegalArgumentException("JSON trailing data");
        return value;
    }

    private static final class Parser {
        final String s;
        int i;

        Parser(String s) {
            this.s = s;
        }

        void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        char peek() {
            if (i >= s.length()) throw err();
            return s.charAt(i);
        }

        IllegalArgumentException err() {
            return new IllegalArgumentException("bad JSON at " + i);
        }

        Object value() {
            ws();
            char c = peek();
            switch (c) {
                case '{':
                    return object();
                case '[':
                    return array();
                case '"':
                    return string();
                case 't':
                    expect("true");
                    return Boolean.TRUE;
                case 'f':
                    expect("false");
                    return Boolean.FALSE;
                case 'n':
                    expect("null");
                    return null;
                default:
                    return number();
            }
        }

        void expect(String lit) {
            if (!s.startsWith(lit, i)) throw err();
            i += lit.length();
        }

        Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++;
            ws();
            if (peek() == '}') {
                i++;
                return m;
            }
            while (true) {
                ws();
                if (peek() != '"') throw err();
                String key = string();
                ws();
                if (peek() != ':') throw err();
                i++;
                m.put(key, value());
                ws();
                char c = s.charAt(i++);
                if (c == '}') break;
                if (c != ',') throw err();
            }
            return m;
        }

        java.util.List<Object> array() {
            java.util.List<Object> list = new java.util.ArrayList<>();
            i++;
            ws();
            if (peek() == ']') {
                i++;
                return list;
            }
            while (true) {
                list.add(value());
                ws();
                char c = s.charAt(i++);
                if (c == ']') break;
                if (c != ',') throw err();
            }
            return list;
        }

        String string() {
            StringBuilder b = new StringBuilder();
            i++;
            while (true) {
                if (i >= s.length()) throw err();
                char c = s.charAt(i++);
                if (c == '"') break;
                if (c != '\\') {
                    b.append(c);
                    continue;
                }
                if (i >= s.length()) throw err();
                char e = s.charAt(i++);
                switch (e) {
                    case '"': b.append('"'); break;
                    case '\\': b.append('\\'); break;
                    case '/': b.append('/'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'n': b.append('\n'); break;
                    case 'r': b.append('\r'); break;
                    case 't': b.append('\t'); break;
                    case 'u':
                        if (i + 4 > s.length()) throw err();
                        b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                        break;
                    default:
                        throw err();
                }
            }
            return b.toString();
        }

        Object number() {
            int start = i;
            if (i < s.length() && s.charAt(i) == '-') i++;
            while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            boolean decimal = false;
            if (i < s.length() && s.charAt(i) == '.') {
                decimal = true;
                i++;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            }
            if (i < s.length() && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
                decimal = true;
                i++;
                if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) i++;
                while (i < s.length() && Character.isDigit(s.charAt(i))) i++;
            }
            if (start == i) throw err();
            String token = s.substring(start, i);
            return decimal ? (Object) Double.parseDouble(token) : (Object) Long.parseLong(token);
        }
    }
}
