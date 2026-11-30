package com.sdp.enterprise;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 读 deploy/seed/tidb/10-enterprise.sql：拆成一条条语句，把每条 INSERT 的行读成“列名到值”的表。
 * 只认这个脚本用到的写法（一条 INSERT 多行 VALUES，值是数字、NULL 或单引号字符串）。
 */
public final class SeedScript {

    public static final String PATH = "deploy/seed/tidb/10-enterprise.sql";

    private static final Pattern INSERT = Pattern.compile(
            "INSERT\\s+(?:IGNORE\\s+)?INTO\\s+(\\w+)\\s*\\(([^)]*)\\)\\s*VALUES\\s*(.*?)(?:ON DUPLICATE KEY UPDATE.*)?",
            Pattern.DOTALL);
    private static final Pattern ROW = Pattern.compile("\\(((?:'[^']*'|[^()'])*)\\)");
    private static final Pattern VALUE = Pattern.compile("'[^']*'|[^,\\s][^,]*");

    private final List<String> statements;

    private SeedScript(List<String> statements) {
        this.statements = statements;
    }

    public static SeedScript load() {
        String text = RepoFiles.read(PATH).replaceAll("(?m)^\\s*--.*$", "");
        List<String> statements = new ArrayList<>();
        for (String statement : text.split(";")) {
            if (!statement.isBlank()) {
                statements.add(statement.trim());
            }
        }
        return new SeedScript(statements);
    }

    /** 读别的种子脚本（写法和 10-enterprise.sql 一样的）。path 相对仓库根目录。 */
    public static SeedScript loadFrom(String path) {
        String text = RepoFiles.read(path).replaceAll("(?m)^\\s*--.*$", "");
        List<String> statements = new ArrayList<>();
        for (String statement : text.split(";")) {
            if (!statement.isBlank()) {
                statements.add(statement.trim());
            }
        }
        return new SeedScript(statements);
    }

    /** 去掉注释以后的语句，不带结尾的分号。 */
    public List<String> statements() {
        return statements;
    }

    /** 脚本往哪些表里写，按出现的顺序。 */
    public List<String> tables() {
        List<String> tables = new ArrayList<>();
        for (String statement : statements) {
            Matcher matcher = INSERT.matcher(statement);
            if (matcher.matches()) {
                tables.add(matcher.group(1));
            }
        }
        return tables;
    }

    /** 往这张表里写的行。字符串的值不带引号，NULL 是 null。 */
    public List<Map<String, String>> rows(String table) {
        List<Map<String, String>> rows = new ArrayList<>();
        for (String statement : statements) {
            Matcher matcher = INSERT.matcher(statement);
            if (!matcher.matches() || !matcher.group(1).equals(table)) {
                continue;
            }
            List<String> columns = new ArrayList<>();
            for (String column : matcher.group(2).split(",")) {
                columns.add(column.trim());
            }
            Matcher row = ROW.matcher(matcher.group(3));
            while (row.find()) {
                List<String> values = new ArrayList<>();
                Matcher value = VALUE.matcher(row.group(1));
                while (value.find()) {
                    String text = value.group().trim();
                    values.add(text.equals("NULL") ? null
                            : text.startsWith("'") ? text.substring(1, text.length() - 1) : text);
                }
                if (values.size() != columns.size()) {
                    throw new IllegalStateException(table + " 有一行的值和列对不上：" + row.group());
                }
                Map<String, String> byColumn = new LinkedHashMap<>();
                for (int i = 0; i < columns.size(); i++) {
                    byColumn.put(columns.get(i), values.get(i));
                }
                rows.add(byColumn);
            }
        }
        return rows;
    }
}
