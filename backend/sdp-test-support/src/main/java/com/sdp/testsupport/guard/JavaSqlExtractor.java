package com.sdp.testsupport.guard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 Java 源码里把 SQL 找出来：字符串字面量（含文本块）以及用加号拼起来的一串。
 * 拼接里出现的同文件字符串常量会代进去；别的表达式换成 __expr__。
 *
 * <p>约定：表名因为测试要换成临时表而做成了字段 table 时，同一个类里放一个 DEFAULT_TABLE 常量，这里按常量的值算。
 */
final class JavaSqlExtractor {

    record Found(int line, String sql) {
    }

    private static final Pattern CONSTANT = Pattern.compile("static\\s+final\\s+String\\s+(\\w+)\\s*=");
    private static final Pattern SQL = Pattern.compile(
            "^(SELECT\\b.+\\bFROM\\b|INSERT\\s+(IGNORE\\s+)?INTO\\b|REPLACE\\s+INTO\\b|UPDATE\\s+\\S+\\s+SET\\b"
                    + "|DELETE\\s+FROM\\b|WITH\\s+\\w+\\s+AS\\b|TRUNCATE\\b).*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final String source;
    private final Map<String, String> constants = new HashMap<>();

    private JavaSqlExtractor(String source) {
        this.source = source;
    }

    static List<Found> extract(String source) {
        JavaSqlExtractor extractor = new JavaSqlExtractor(source);
        extractor.collectConstants();
        return extractor.collectSql();
    }

    private void collectConstants() {
        // 常量可能引用前面的常量，按出现顺序解析
        Matcher matcher = CONSTANT.matcher(source);
        while (matcher.find()) {
            int start = skipBlank(matcher.end());
            if (start < source.length() && source.charAt(start) == '"') {
                StringBuilder value = new StringBuilder();
                readGroup(start, value);
                constants.put(matcher.group(1), value.toString());
            }
        }
    }

    private List<Found> collectSql() {
        List<Found> found = new ArrayList<>();
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                i = lineEnd(i);
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i = commentEnd(i);
            } else if (c == '\'') {
                i = charLiteralEnd(i);
            } else if (c == '"') {
                StringBuilder value = new StringBuilder();
                int end = readGroup(i, value);
                String text = value.toString().replaceAll("%[sd]", " __expr__ ").trim();
                if (SQL.matcher(text).matches()) {
                    found.add(new Found(lineOf(i), text));
                }
                i = end;
            } else {
                i++;
            }
        }
        return found;
    }

    /** 从 start 处的字符串字面量开始，读完整个加号拼接，返回结束位置。 */
    private int readGroup(int start, StringBuilder out) {
        int i = start;
        int n = source.length();
        while (true) {
            i = skipBlank(i);
            if (i < n && source.charAt(i) == '"') {
                i = readString(i, out);
            } else {
                int end = expressionEnd(i);
                String expression = source.substring(i, end).trim();
                String resolved = null;
                if (expression.matches("\\w+")) {
                    resolved = constants.get(expression);
                    if (resolved == null) {
                        resolved = constants.get("DEFAULT_" + expression.toUpperCase(Locale.ROOT));
                    }
                }
                out.append(resolved != null ? resolved : " __expr__ ");
                i = end;
            }
            int next = skipBlank(i);
            if (next + 1 < n && source.charAt(next) == '+' && source.charAt(next + 1) != '+'
                    && source.charAt(next + 1) != '=') {
                i = next + 1;
            } else {
                return i;
            }
        }
    }

    private int readString(int start, StringBuilder out) {
        int n = source.length();
        if (source.startsWith("\"\"\"", start)) {
            int end = source.indexOf("\"\"\"", start + 3);
            end = end < 0 ? n : end;
            out.append(unescape(source.substring(start + 3, end)));
            return Math.min(n, end + 3);
        }
        int i = start + 1;
        while (i < n && source.charAt(i) != '"') {
            i += source.charAt(i) == '\\' ? 2 : 1;
        }
        out.append(unescape(source.substring(start + 1, Math.min(i, n))));
        return Math.min(n, i + 1);
    }

    private static String unescape(String raw) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c != '\\' || i + 1 >= raw.length()) {
                out.append(c);
                continue;
            }
            char next = raw.charAt(++i);
            switch (next) {
                case 'n', 'r', 't', 's' -> out.append(' ');
                case '\n' -> { }
                default -> out.append(next);
            }
        }
        return out.toString();
    }

    /** 表达式到哪里结束：最外层的加号、逗号、分号，或者多出来的右括号。 */
    private int expressionEnd(int start) {
        int depth = 0;
        int i = start;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '"') {
                i = readString(i, new StringBuilder());
                continue;
            }
            if (c == '\'') {
                i = charLiteralEnd(i);
                continue;
            }
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                if (depth == 0) {
                    return i;
                }
                depth--;
            } else if (depth == 0 && (c == '+' || c == ',' || c == ';')) {
                return i;
            }
            i++;
        }
        return n;
    }

    private int skipBlank(int start) {
        int i = start;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                i = lineEnd(i);
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i = commentEnd(i);
            } else {
                break;
            }
        }
        return i;
    }

    private int lineEnd(int start) {
        int end = source.indexOf('\n', start);
        return end < 0 ? source.length() : end + 1;
    }

    private int commentEnd(int start) {
        int end = source.indexOf("*/", start + 2);
        return end < 0 ? source.length() : end + 2;
    }

    private int charLiteralEnd(int start) {
        int i = start + 1;
        int n = source.length();
        while (i < n && source.charAt(i) != '\'') {
            i += source.charAt(i) == '\\' ? 2 : 1;
        }
        return Math.min(n, i + 1);
    }

    private int lineOf(int position) {
        int line = 1;
        for (int i = 0; i < position; i++) {
            if (source.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }
}
