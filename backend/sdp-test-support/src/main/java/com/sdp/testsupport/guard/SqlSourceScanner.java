package com.sdp.testsupport.guard;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 把工程里写的 SQL 找出来，交给 {@link SqlGuard} 检查。两个来源：
 * <ul>
 *   <li>Mapper XML：src/main/resources/mapper/库名/ 下的文件；</li>
 *   <li>Java 源码：persistence.库名 包和 com.sdp.common.datasource 包里的字符串（JdbcTemplate 的 SQL、
 *       {@code @Select} 这些注解里的 SQL）。</li>
 * </ul>
 * SQL 对的是哪个库，从目录名、包名里取。只读源文件的文本，不加载类。
 */
public final class SqlSourceScanner {

    /**
     * 一条找到的 SQL。
     *
     * @param where    出处：文件和行号，或者 Mapper 的语句标识
     * @param database biz、audit、detail、pool、fact；看不出来是 null
     * @param sql      SQL 文本
     */
    public record SqlSource(String where, String database, String sql) {
    }

    /**
     * 一个访问数据库的 Java 源文件。
     *
     * @param where    文件路径（相对 backend 目录）
     * @param database 从包名看出来的库；看不出来是 null
     * @param source   文件内容
     */
    public record JavaSource(String where, String database, String source) {
    }

    private static final Pattern DATABASE_IN_PATH = Pattern.compile("/(?:persistence|mapper)/(biz|audit|detail|pool|fact)/");

    private SqlSourceScanner() {
    }

    /** backend 目录下所有模块主代码里访问数据库的 Java 源文件：persistence 包和 com.sdp.common.datasource 包。 */
    public static List<JavaSource> persistenceJavaFiles(Path backendDir) {
        List<JavaSource> result = new ArrayList<>();
        try (Stream<Path> modules = Files.list(backendDir)) {
            for (Path module : modules.filter(Files::isDirectory).sorted().toList()) {
                for (Path file : files(module.resolve("src/main/java"), ".java")) {
                    String path = unix(backendDir.relativize(file));
                    if (path.contains("/persistence/") || path.contains("/common/datasource/")) {
                        result.add(new JavaSource(path, databaseOf(path), Files.readString(file, StandardCharsets.UTF_8)));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("扫描 " + backendDir + " 失败", e);
        }
        return result;
    }

    /** 扫描 backend 目录下所有模块的主代码（不含测试代码）。 */
    public static List<SqlSource> scanBackend(Path backendDir) {
        List<SqlSource> sources = new ArrayList<>();
        for (JavaSource file : persistenceJavaFiles(backendDir)) {
            sources.addAll(scanJava(file.where(), file.database(), file.source()));
        }
        try (Stream<Path> modules = Files.list(backendDir)) {
            for (Path module : modules.filter(Files::isDirectory).sorted().toList()) {
                Path resources = module.resolve("src/main/resources");
                for (Path file : files(resources, ".xml")) {
                    String path = unix(backendDir.relativize(file));
                    if (path.contains("/mapper/")) {
                        sources.addAll(scanMapperXml(path, databaseOf(path), Files.readString(file, StandardCharsets.UTF_8)));
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("扫描 " + backendDir + " 失败", e);
        }
        return sources;
    }

    /** 从一个 Java 源文件的内容里找 SQL。 */
    public static List<SqlSource> scanJava(String where, String database, String source) {
        List<SqlSource> sources = new ArrayList<>();
        for (JavaSqlExtractor.Found found : JavaSqlExtractor.extract(source)) {
            sources.add(new SqlSource(where + ":" + found.line(), database, found.sql()));
        }
        return sources;
    }

    /** 从一个 Mapper XML 的内容里找 SQL。动态标签按“全部展开”算。 */
    public static List<SqlSource> scanMapperXml(String where, String database, String xml) {
        Document document;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // Mapper 文件头上的 DTD 在外网，不去取
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setValidating(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            document = builder.parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            throw new IllegalStateException("解析不了 Mapper 文件 " + where + "：" + e.getMessage(), e);
        }
        Map<String, Element> fragments = new HashMap<>();
        NodeList sqlNodes = document.getElementsByTagName("sql");
        for (int i = 0; i < sqlNodes.getLength(); i++) {
            Element element = (Element) sqlNodes.item(i);
            fragments.put(element.getAttribute("id"), element);
        }
        List<SqlSource> sources = new ArrayList<>();
        for (String tag : List.of("select", "insert", "update", "delete")) {
            NodeList nodes = document.getElementsByTagName(tag);
            for (int i = 0; i < nodes.getLength(); i++) {
                Element element = (Element) nodes.item(i);
                StringBuilder sql = new StringBuilder();
                flatten(element, fragments, sql, 0);
                sources.add(new SqlSource(where + "#" + element.getAttribute("id"), database, sql.toString()));
            }
        }
        return sources;
    }

    private static void flatten(Node node, Map<String, Element> fragments, StringBuilder out, int depth) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                out.append(child.getNodeValue());
            } else if (child instanceof Element element) {
                switch (element.getTagName()) {
                    case "include" -> {
                        Element fragment = fragments.get(element.getAttribute("refid"));
                        if (fragment != null && depth < 10) {
                            flatten(fragment, fragments, out, depth + 1);
                        } else {
                            out.append(" __expr__ ");
                        }
                    }
                    case "where" -> {
                        out.append(" WHERE 1 = 1 AND ");
                        flatten(element, fragments, out, depth);
                    }
                    case "set" -> {
                        out.append(" SET ");
                        flatten(element, fragments, out, depth);
                    }
                    case "trim" -> {
                        out.append(' ').append(element.getAttribute("prefix")).append(' ');
                        flatten(element, fragments, out, depth);
                        out.append(' ').append(element.getAttribute("suffix")).append(' ');
                    }
                    case "foreach" -> {
                        out.append(' ').append(element.getAttribute("open")).append(' ');
                        flatten(element, fragments, out, depth);
                        out.append(' ').append(element.getAttribute("close")).append(' ');
                    }
                    case "selectKey", "bind" -> { }
                    default -> {
                        out.append(' ');
                        flatten(element, fragments, out, depth);
                        out.append(' ');
                    }
                }
            }
        }
    }

    static String databaseOf(String path) {
        Matcher matcher = DATABASE_IN_PATH.matcher("/" + path);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String unix(Path path) {
        return path.toString().replace('\\', '/');
    }

    private static List<Path> files(Path dir, String suffix) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(p -> p.getFileName().toString().endsWith(suffix)).sorted().toList();
        }
    }
}
