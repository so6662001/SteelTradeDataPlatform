package com.sdp.disclosure.jointcheck;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 表的大小从仓库里的初始主数据取（T-M4-20 的耗时试算用）：直接读迁移脚本里的 INSERT，不连数据库。
 * <ul>
 *   <li>省、地级：{@code V46__md_region_seed.sql}；</li>
 *   <li>大类、品名、品名用哪个统计维度模板：{@code V78__md_category_seed.sql}；</li>
 *   <li>各品名的标准规格、标准取值、规格段和段里的规格：{@code V118__md_dim_seed.sql}。</li>
 * </ul>
 * 只取个数，不取名称以外的内容。这些初始数据是照原型的示例整理的，不是评审过的主数据（脚本开头自己写明了）。
 */
final class SeedSizes {

    /** 成员树的形状：只有名字和下级。叶子是最细的成员。 */
    record Shape(String name, List<Shape> children) {

        static Shape leaf(String name) {
            return new Shape(name, List.of());
        }

        int leaves() {
            if (children.isEmpty()) {
                return 1;
            }
            int count = 0;
            for (Shape child : children) {
                count += child.leaves();
            }
            return count;
        }

        /** 根以下有几级。 */
        int depth() {
            int deepest = 0;
            for (Shape child : children) {
                deepest = Math.max(deepest, 1 + child.depth());
            }
            return deepest;
        }

        /** 每一级有多少个节点（不含根），如 13/117。 */
        String levels() {
            List<Integer> counts = new ArrayList<>();
            count(this, 0, counts);
            StringBuilder text = new StringBuilder();
            for (int count : counts) {
                text.append(text.length() == 0 ? "" : "/").append(count);
            }
            return text.toString();
        }

        private static void count(Shape node, int level, List<Integer> counts) {
            for (Shape child : node.children) {
                if (counts.size() <= level) {
                    counts.add(0);
                }
                counts.set(level, counts.get(level) + 1);
                count(child, level + 1, counts);
            }
        }
    }

    record Product(long id, long categoryId, String name, long templateId, boolean longTail) {
    }

    record Category(long id, String name, boolean steel, String measureType) {
    }

    private static final long CONSTRUCTION = 7101;
    private static final long PLATE = 7102;
    private static final long PIPE = 7103;
    private static final long SECTION = 7104;

    private final Map<String, Integer> citiesOfProvince = new LinkedHashMap<>();
    private int provinceLevelRows;
    private final Map<Long, Category> categories = new LinkedHashMap<>();
    private final Map<Long, Product> products = new LinkedHashMap<>();
    /** 品名 → 维度 → 已启用的标准规格或标准取值的个数。 */
    private final Map<Long, Map<Long, Integer>> values = new LinkedHashMap<>();
    /** 品名 → 维度 → 分段方案。 */
    private final Map<Long, Map<Long, Long>> schemes = new LinkedHashMap<>();
    /** 分段方案 → 各段的标识，按出现的先后。 */
    private final Map<Long, List<Long>> bands = new LinkedHashMap<>();
    /** 段 → 段里的规格个数。 */
    private final Map<Long, Integer> bandMembers = new LinkedHashMap<>();

    private SeedSizes() {
    }

    /** 从模块目录（{@code backend/sdp-disclosure}）往上找 {@code deploy/migration/tidb/biz}。 */
    static SeedSizes load() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isDirectory(dir.resolve("deploy/migration/tidb/biz"))) {
            dir = dir.getParent();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到 deploy/migration/tidb/biz：要在仓库里面跑");
        }
        Path biz = dir.resolve("deploy/migration/tidb/biz");
        SeedSizes sizes = new SeedSizes();
        sizes.read(biz.resolve("V46__md_region_seed.sql"));
        sizes.read(biz.resolve("V78__md_category_seed.sql"));
        sizes.read(biz.resolve("V118__md_dim_seed.sql"));
        return sizes;
    }

    private void read(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String table = null;
        for (String line : lines) {
            String text = line.strip();
            if (text.startsWith("INSERT INTO ")) {
                table = text.substring("INSERT INTO ".length(), text.indexOf(' ', "INSERT INTO ".length()));
            } else if (table != null && text.startsWith("(")) {
                accept(table, fields(text));
                if (text.endsWith(";")) {
                    table = null;
                }
            }
        }
    }

    /** 一行 VALUES 里的各个字段：按逗号分，引号里和括号里的逗号不算。字符串去掉引号，NULL 记成 null。 */
    static List<String> fields(String tuple) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        int depth = 0;
        for (int i = tuple.indexOf('(') + 1; i < tuple.length(); i++) {
            char c = tuple.charAt(i);
            if (quoted) {
                if (c == '\'') {
                    quoted = false;
                } else {
                    current.append(c);
                }
            } else if (c == '\'') {
                quoted = true;
            } else if (c == '(') {
                depth++;
                current.append(c);
            } else if (c == ')' && depth == 0) {
                break;
            } else if (c == ')') {
                depth--;
                current.append(c);
            } else if (c == ',' && depth == 0) {
                fields.add(clean(current));
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(clean(current));
        return fields;
    }

    private static String clean(StringBuilder field) {
        String text = field.toString().strip();
        return text.equals("NULL") ? null : text;
    }

    private void accept(String table, List<String> f) {
        switch (table) {
            case "md_region" -> {
                if (!"ENABLED".equals(f.get(4))) {
                    return;
                }
                if (f.get(2).equals("1")) {
                    provinceLevelRows++;
                    citiesOfProvince.putIfAbsent(f.get(0), 0);
                } else if (f.get(2).equals("2")) {
                    citiesOfProvince.merge(f.get(3), 1, Integer::sum);
                }
            }
            case "md_category" -> categories.put(Long.parseLong(f.get(0)),
                    new Category(Long.parseLong(f.get(0)), f.get(2), f.get(3).equals("1"), f.get(4)));
            case "md_product" -> products.put(Long.parseLong(f.get(0)), new Product(Long.parseLong(f.get(0)),
                    Long.parseLong(f.get(1)), f.get(2), Long.parseLong(f.get(4)), f.get(8).equals("1")));
            case "md_dim_std_value" -> {
                if ("ENABLED".equals(f.get(8))) {
                    values.computeIfAbsent(Long.parseLong(f.get(1)), key -> new LinkedHashMap<>())
                            .merge(Long.parseLong(f.get(2)), 1, Integer::sum);
                }
            }
            case "md_dim_band_scheme" -> {
                if ("ACTIVE".equals(f.get(6))) {
                    schemes.computeIfAbsent(Long.parseLong(f.get(1)), key -> new LinkedHashMap<>())
                            .put(Long.parseLong(f.get(2)), Long.parseLong(f.get(0)));
                }
            }
            case "md_dim_band" -> bands.computeIfAbsent(Long.parseLong(f.get(1)), key -> new ArrayList<>())
                    .add(Long.parseLong(f.get(0)));
            case "md_dim_band_member" -> bandMembers.merge(Long.parseLong(f.get(3)), 1, Integer::sum);
            default -> {
                // 别的表用不到
            }
        }
    }

    /** 省级一共多少行（含没有地级的台湾、香港、澳门）。 */
    int provinceLevelRows() {
        return provinceLevelRows;
    }

    /** 下面有地级的省级各有多少个地级节点，按区划代码的先后。 */
    List<Integer> citiesPerProvince() {
        List<Integer> counts = new ArrayList<>();
        for (int count : citiesOfProvince.values()) {
            if (count > 0) {
                counts.add(count);
            }
        }
        return counts;
    }

    List<Category> categories() {
        return new ArrayList<>(categories.values());
    }

    List<Product> productsOf(long categoryId) {
        List<Product> own = new ArrayList<>();
        for (Product product : products.values()) {
            if (product.categoryId() == categoryId) {
                own.add(product);
            }
        }
        return own;
    }

    Product product(String name) {
        for (Product product : products.values()) {
            if (product.name().equals(name) && !product.longTail()) {
                return product;
            }
        }
        throw new IllegalArgumentException("初始数据里没有这个品名：" + name);
    }

    private int valueCount(long productId, long dimId) {
        return values.getOrDefault(productId, Map.of()).getOrDefault(dimId, 0);
    }

    private List<Long> bandsOf(long productId, long dimId) {
        Long scheme = schemes.getOrDefault(productId, Map.of()).get(dimId);
        return scheme == null ? List.of() : bands.getOrDefault(scheme, List.of());
    }

    /**
     * 一个品名在品名以下的成员树，按它的统计维度模板的披露层级排（{@code md_dim_rollup}）：
     * <ul>
     *   <li>管材、板材：第一维度的取值 → 第一维度 × 第二维度的取值（都不分段）；</li>
     *   <li>建材、其他品类：规格段 → 段里的规格；没有规格清单的品名只到规格段；</li>
     *   <li>型材：规格段 → 规格 → 规格 × 公斤段或负差段；没有规格清单的只到规格段 × 段。
     *       型材并存的那一级（规格段 × 段）不在这棵树里。</li>
     * </ul>
     * “其他壁厚”“未填壁厚”“未分段”这些归口的成员没有放进来。品名以下没有任何成员的（各大类的“其他品名”）返回 null。
     *
     * @param factor 第一、第二维度的取值个数各乘几倍（1 就是初始数据的个数；大于 1 是假定）
     */
    Shape below(Product product, int factor) {
        long template = product.templateId();
        long dim1 = template * 10 + 1;
        long dim2 = template * 10 + 2;
        int first = valueCount(product.id(), dim1) * factor;
        if (template == PIPE || template == PLATE) {
            int second = valueCount(product.id(), dim2) * factor;
            if (first == 0 || second == 0) {
                return null;
            }
            List<Shape> specs = new ArrayList<>();
            for (int s = 1; s <= first; s++) {
                specs.add(new Shape(String.format("S%03d", s), numbered("W", second)));
            }
            return new Shape(product.name(), specs);
        }
        List<Long> ownBands = bandsOf(product.id(), dim1);
        if (ownBands.isEmpty()) {
            return null;
        }
        int secondBands = template == SECTION ? bandsOf(product.id(), dim2).size() : 0;
        List<Shape> bandShapes = new ArrayList<>();
        int listed = 0;
        for (long band : ownBands) {
            listed += bandMembers.getOrDefault(band, 0);
        }
        int at = 0;
        for (long band : ownBands) {
            at++;
            // 段里的规格个数：有成员表的照成员表；没有成员表而有规格清单的平均分
            int specs = listed > 0 ? bandMembers.getOrDefault(band, 0) * factor
                    : first > 0 ? (first / ownBands.size()) + (at <= first % ownBands.size() ? 1 : 0) : 0;
            List<Shape> below = new ArrayList<>();
            if (specs == 0) {
                below = secondBands > 0 ? numbered("D", secondBands) : List.of();
            } else {
                for (int s = 1; s <= specs; s++) {
                    below.add(new Shape(String.format("S%03d", s),
                            secondBands > 0 ? numbered("D", secondBands) : List.of()));
                }
            }
            bandShapes.add(new Shape(String.format("B%02d", at), below));
        }
        return new Shape(product.name(), bandShapes);
    }

    /** 一个大类的“品名”这一级：根是大类，下面是它的各个品名（含“其他品名”归口）。 */
    Shape productsUnder(Category category) {
        return new Shape(category.name(), numbered("P", productsOf(category.id()).size()));
    }

    /** 同一种计量类型的各大类放在一起：根是可见范围合计，下面是大类，再下面是品名。withProducts 为假时只到大类。 */
    Shape categoriesOf(String measureType, boolean withProducts) {
        List<Shape> own = new ArrayList<>();
        for (Category category : categories.values()) {
            if (category.measureType().equals(measureType)) {
                own.add(new Shape(String.format("C%02d", own.size() + 1),
                        withProducts ? numbered("P", productsOf(category.id()).size()) : List.of()));
            }
        }
        return new Shape("可见范围合计（" + measureType + "）", own);
    }

    static List<Shape> numbered(String prefix, int count) {
        List<Shape> shapes = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            shapes.add(Shape.leaf(String.format("%s%03d", prefix, i)));
        }
        return shapes;
    }

    /** 一级的成员树：根下面直接是 count 个成员。 */
    static Shape flat(String name, int count) {
        return new Shape(name, numbered("M", count));
    }
}
