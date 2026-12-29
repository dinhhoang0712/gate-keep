package com.ticketing.audit.contract;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict JSON reader for the audit envelope (doc 06 canonical serialization v1.1): duplicate keys, lone surrogates, trailing content,
 * NaN/Infinity, leading zeros, floats/exponents, negative zero and integers beyond +-(2^53-1) are rejected. Object model: Map (insertion
 * order), List, String, Long, Boolean, {@link JsonNull}. Input is size-limited before parsing.
 */
public final class StrictJsonParser {
    public static final long MAX_SAFE_INTEGER = 9007199254740991L;
    public static final int MAX_DEPTH = 8;
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+(\\.[0-9]+)?([eE][+-]?[0-9]+)?");
    private static final Pattern HEX4 = Pattern.compile("[0-9a-fA-F]{4}");
    private static final Pattern INTEGER = Pattern.compile("-?(0|[1-9][0-9]*)");

    private final String text;
    private final int length;
    private int pos;

    private StrictJsonParser(String text) {
        this.text = text;
        this.length = text.length();
    }

    /** Parses UTF-8 bytes (strict decoding, no BOM) after checking the byte limit. */
    public static Object parse(byte[] utf8, int maxBytes) {
        if (utf8 == null || utf8.length == 0) {
            throw new ContractException("SYNTAX");
        }
        if (utf8.length > maxBytes) {
            throw new ContractException("INPUT_TOO_LARGE");
        }
        String s;
        try {
            s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(utf8)).toString();
        } catch (CharacterCodingException e) {
            throw new ContractException("INVALID_UTF8");
        }
        return parse(s);
    }

    public static Object parse(String text) {
        if (text == null) {
            throw new ContractException("SYNTAX");
        }
        StrictJsonParser p = new StrictJsonParser(text);
        Object v = p.value(0);
        p.skipWs();
        if (p.pos != p.length) {
            throw new ContractException("TRAILING_CONTENT");
        }
        return v;
    }

    private void skipWs() {
        while (pos < length && " \t\n\r".indexOf(text.charAt(pos)) >= 0) {
            pos++;
        }
    }

    private Object value(int depth) {
        if (depth > MAX_DEPTH) {
            throw new ContractException("DEPTH");
        }
        skipWs();
        if (pos >= length) {
            throw new ContractException("SYNTAX");
        }
        char c = text.charAt(pos);
        if (c == '{') {
            return object(depth);
        }
        if (c == '[') {
            return array(depth);
        }
        if (c == '"') {
            return string();
        }
        if (text.startsWith("true", pos)) {
            pos += 4;
            return Boolean.TRUE;
        }
        if (text.startsWith("false", pos)) {
            pos += 5;
            return Boolean.FALSE;
        }
        if (text.startsWith("null", pos)) {
            pos += 4;
            return JsonNull.INSTANCE;
        }
        return number();
    }

    private Map<String, Object> object(int depth) {
        pos++;
        Map<String, Object> o = new LinkedHashMap<>();
        skipWs();
        if (pos < length && text.charAt(pos) == '}') {
            pos++;
            return o;
        }
        while (true) {
            skipWs();
            if (pos >= length || text.charAt(pos) != '"') {
                throw new ContractException("SYNTAX");
            }
            String key = string();
            if (o.containsKey(key)) {
                throw new ContractException("DUPLICATE_KEY");
            }
            skipWs();
            if (pos >= length || text.charAt(pos) != ':') {
                throw new ContractException("SYNTAX");
            }
            pos++;
            o.put(key, value(depth + 1));
            skipWs();
            if (pos < length && text.charAt(pos) == ',') {
                pos++;
                continue;
            }
            if (pos < length && text.charAt(pos) == '}') {
                pos++;
                return o;
            }
            throw new ContractException("SYNTAX");
        }
    }

    private List<Object> array(int depth) {
        pos++;
        List<Object> a = new ArrayList<>();
        skipWs();
        if (pos < length && text.charAt(pos) == ']') {
            pos++;
            return a;
        }
        while (true) {
            a.add(value(depth + 1));
            skipWs();
            if (pos < length && text.charAt(pos) == ',') {
                pos++;
                continue;
            }
            if (pos < length && text.charAt(pos) == ']') {
                pos++;
                return a;
            }
            throw new ContractException("SYNTAX");
        }
    }

    private Long number() {
        Matcher m = NUMBER.matcher(text);
        m.region(pos, length);
        if (!m.lookingAt()) {
            throw new ContractException("SYNTAX");
        }
        String tok = m.group();
        if (m.group(1) != null || m.group(2) != null) {
            pos = m.end();
            throw new ContractException("NUMBER_NOT_INTEGER");
        }
        if (!INTEGER.matcher(tok).matches()) {
            throw new ContractException("SYNTAX");
        }
        if (tok.equals("-0")) {
            throw new ContractException("NUMBER_NEGATIVE_ZERO");
        }
        pos = m.end();
        BigInteger b = new BigInteger(tok);
        if (b.abs().compareTo(BigInteger.valueOf(MAX_SAFE_INTEGER)) > 0) {
            throw new ContractException("NUMBER_OUT_OF_RANGE");
        }
        return b.longValue();
    }

    private String string() {
        pos++;
        StringBuilder out = new StringBuilder();
        while (true) {
            if (pos >= length) {
                throw new ContractException("SYNTAX");
            }
            char c = text.charAt(pos);
            if (c == '"') {
                pos++;
                break;
            }
            if (c < 0x20) {
                throw new ContractException("SYNTAX");
            }
            if (c == '\\') {
                pos++;
                if (pos >= length) {
                    throw new ContractException("SYNTAX");
                }
                char e = text.charAt(pos);
                switch (e) {
                    case '"', '\\', '/' -> {
                        out.append(e);
                        pos++;
                    }
                    case 'b' -> {
                        out.append('\b');
                        pos++;
                    }
                    case 'f' -> {
                        out.append('\f');
                        pos++;
                    }
                    case 'n' -> {
                        out.append('\n');
                        pos++;
                    }
                    case 'r' -> {
                        out.append('\r');
                        pos++;
                    }
                    case 't' -> {
                        out.append('\t');
                        pos++;
                    }
                    case 'u' -> {
                        if (pos + 5 > length || !HEX4.matcher(text.substring(pos + 1, pos + 5)).matches()) {
                            throw new ContractException("SYNTAX");
                        }
                        out.append((char) Integer.parseInt(text.substring(pos + 1, pos + 5), 16));
                        pos += 5;
                    }
                    default -> throw new ContractException("SYNTAX");
                }
            } else {
                out.append(c);
                pos++;
            }
        }
        String s = out.toString();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                    i++;
                    continue;
                }
                throw new ContractException("LONE_SURROGATE");
            }
            if (Character.isLowSurrogate(ch)) {
                throw new ContractException("LONE_SURROGATE");
            }
        }
        return s;
    }
}
