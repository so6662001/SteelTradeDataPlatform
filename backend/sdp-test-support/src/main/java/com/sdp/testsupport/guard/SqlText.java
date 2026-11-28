package com.sdp.testsupport.guard;

import java.util.ArrayList;
import java.util.List;

/** 处理 SQL 文本的小工具：去注释、去字符串内容、拆语句。只做文本处理，不连数据库。 */
final class SqlText {

    private SqlText() {
    }

    /**
     * 一条语句和它前面紧挨着的注释。text 里的字符串字面量换成了 '~序号'，原来的内容在 literals 里。
     */
    record Statement(String leadingComments, String text, List<String> literals) {

        /** 把 '~序号' 换回原来的内容（不带引号）；不是这种形式的原样返回。 */
        String literal(String token) {
            String t = token.trim();
            if (t.startsWith("'~") && t.endsWith("'")) {
                return literals.get(Integer.parseInt(t.substring(2, t.length() - 1)));
            }
            return t;
        }
    }

    /**
     * 把脚本拆成语句。每条语句已经去掉注释、把字符串字面量换成占位、把连续的空白并成一个空格、去掉反引号。
     * 语句前面的注释单独留着（建表语句用注释声明是不是大表）。
     */
    static List<Statement> statements(String script) {
        List<Statement> result = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        StringBuilder comments = new StringBuilder();
        List<String> literals = new ArrayList<>();
        int i = 0;
        int n = script.length();
        while (i < n) {
            char c = script.charAt(i);
            if (c == '-' && i + 1 < n && script.charAt(i + 1) == '-' || c == '#') {
                int end = script.indexOf('\n', i);
                end = end < 0 ? n : end;
                if (text.toString().isBlank()) {
                    comments.append(script, i, end).append('\n');
                }
                text.append(' ');
                i = end;
            } else if (c == '/' && i + 1 < n && script.charAt(i + 1) == '*') {
                int end = script.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                if (text.toString().isBlank()) {
                    comments.append(script, i, end).append('\n');
                }
                text.append(' ');
                i = end;
            } else if (c == '\'' || c == '"') {
                int end = endOfQuoted(script, i);
                text.append("'~").append(literals.size()).append('\'');
                literals.add(script.substring(i + 1, Math.max(i + 1, end - 1)));
                i = end;
            } else if (c == '`') {
                i++;
            } else if (c == ';') {
                literals = add(result, comments, text, literals);
                i++;
            } else {
                text.append(c);
                i++;
            }
        }
        add(result, comments, text, literals);
        return result;
    }

    /** 单条 SQL 的规范形式：去注释、字符串字面量换成占位、并空白、去反引号。 */
    static String normalize(String sql) {
        StringBuilder all = new StringBuilder();
        for (Statement statement : statements(sql)) {
            if (all.length() > 0) {
                all.append(" ; ");
            }
            all.append(statement.text());
        }
        return all.toString();
    }

    private static List<String> add(List<Statement> result, StringBuilder comments, StringBuilder text,
            List<String> literals) {
        String normalized = text.toString().replaceAll("\\s+", " ").trim();
        if (!normalized.isEmpty()) {
            result.add(new Statement(comments.toString(), normalized, List.copyOf(literals)));
        }
        comments.setLength(0);
        text.setLength(0);
        return new ArrayList<>();
    }

    private static int endOfQuoted(String script, int start) {
        char quote = script.charAt(start);
        int i = start + 1;
        while (i < script.length()) {
            char c = script.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == quote) {
                if (i + 1 < script.length() && script.charAt(i + 1) == quote) {
                    i += 2;
                } else {
                    return i + 1;
                }
            } else {
                i++;
            }
        }
        return script.length();
    }

    /** 从 open 位置的左括号开始，找到和它配对的右括号的位置；找不到返回 -1。 */
    static int matchingParen(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** 按最外层的逗号拆开（括号里的逗号不算）。 */
    static List<String> splitTopLevel(String text) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(text.substring(start, i).trim());
                start = i + 1;
            }
        }
        String last = text.substring(start).trim();
        if (!last.isEmpty()) {
            parts.add(last);
        }
        return parts;
    }
}
