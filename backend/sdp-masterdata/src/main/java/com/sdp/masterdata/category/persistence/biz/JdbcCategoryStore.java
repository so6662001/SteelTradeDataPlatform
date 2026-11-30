package com.sdp.masterdata.category.persistence.biz;

import com.sdp.masterdata.category.Category;
import com.sdp.masterdata.category.CategoryStatus;
import com.sdp.masterdata.category.CompatRule;
import com.sdp.masterdata.category.DimensionTemplate;
import com.sdp.masterdata.category.MeasureType;
import com.sdp.masterdata.category.Product;
import com.sdp.masterdata.category.UnitConversion;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 品类树的几张表（业务库的 md_category、md_product、md_product_config、md_product_unit_conv、md_product_compat、
 * md_dimension_template、md_dimension_template_dim）。
 *
 * <p>都是几十行到几百行的字典。按标识、按编码、按大类、按品名的查询走主键和索引；
 * “整棵树一次读出来”是把大类、品名、品名配置、模板这几张表各读一遍，写成主键上的范围，见 backend/README.md“品类树、品名与计量”。
 * 表之间不在 SQL 里关联，在程序里拼。
 */
public class JdbcCategoryStore {

    /** 归口项的名称，每个大类都一样（MD-15）。 */
    public static final String LONG_TAIL_NAME = "其他品名";

    private static final String CATEGORY_COLUMNS = "category_id, category_code, name, steel, measure_type, accepted, "
            + "target_depth, sort_no, status, row_version";
    private static final String PRODUCT_COLUMNS = "product_id, category_id, name, template_id, std_quantity_unit, "
            + "dim2_type, kg_basis, long_tail, sort_no, status, row_version";
    private static final String COMPAT_COLUMNS = "compat_id, product_id, material_code, verdict, spec_range, handling";
    /** 一条语句里 IN 最多带多少个值。 */
    private static final int IN_CHUNK = 500;

    private static final RowMapper<Category> CATEGORY = (rs, rowNum) -> new Category(rs.getLong("category_id"),
            rs.getString("category_code"), rs.getString("name"), rs.getBoolean("steel"),
            MeasureType.valueOf(rs.getString("measure_type")), rs.getBoolean("accepted"), rs.getInt("target_depth"),
            rs.getInt("sort_no"), CategoryStatus.valueOf(rs.getString("status")), rs.getInt("row_version"));

    /** 品名表的一行；标准化深度在配置表里，读出来以后再补上。 */
    private static final RowMapper<Product> PRODUCT = (rs, rowNum) -> {
        String dim2 = rs.getString("dim2_type");
        String basis = rs.getString("kg_basis");
        return new Product(rs.getLong("product_id"), rs.getLong("category_id"), rs.getString("name"),
                rs.getLong("template_id"), rs.getString("std_quantity_unit"),
                dim2 == null ? null : Product.Dim2Type.valueOf(dim2),
                basis == null ? null : Product.KgBasis.valueOf(basis), rs.getBoolean("long_tail"), 0,
                rs.getInt("sort_no"), CategoryStatus.valueOf(rs.getString("status")), rs.getInt("row_version"));
    };

    private static final RowMapper<CompatRule> COMPAT = (rs, rowNum) -> new CompatRule(rs.getLong("compat_id"),
            rs.getLong("product_id"), rs.getString("material_code"),
            CompatRule.Verdict.valueOf(rs.getString("verdict")), rs.getString("spec_range"),
            CompatRule.Handling.valueOf(rs.getString("handling")));

    private static final RowMapper<UnitConversion> CONVERSION = (rs, rowNum) -> new UnitConversion(
            rs.getString("upload_unit"), rs.getBigDecimal("factor").stripTrailingZeros());

    /*
     * 正式的表名。下面的表名字段（category、product……）因为测试要换成临时表才做成了字段；
     * 大表 SQL 纪律的守卫检查按“DEFAULT_ 加字段名的大写”找到这里的常量，照正式的表名来看每一条语句。
     */
    static final String DEFAULT_CATEGORY = "md_category";
    static final String DEFAULT_PRODUCT = "md_product";
    static final String DEFAULT_CONFIG = "md_product_config";
    static final String DEFAULT_CONVERSION = "md_product_unit_conv";
    static final String DEFAULT_COMPAT = "md_product_compat";
    static final String DEFAULT_TEMPLATE = "md_dimension_template";
    static final String DEFAULT_DIM = "md_dimension_template_dim";

    private final JdbcTemplate jdbc;
    private final String category;
    private final String product;
    private final String config;
    private final String conversion;
    private final String compat;
    private final String template;
    private final String dim;

    /**
     * 七张表的名字。可以换，只是为了测试时用临时表，不动正式的表。
     */
    public record Names(String category, String product, String config, String conversion, String compat,
                        String template, String templateDim) {

        public static final Names DEFAULT = new Names(DEFAULT_CATEGORY, DEFAULT_PRODUCT, DEFAULT_CONFIG,
                DEFAULT_CONVERSION, DEFAULT_COMPAT, DEFAULT_TEMPLATE, DEFAULT_DIM);

        public Names {
            Tables.checked(category);
            Tables.checked(product);
            Tables.checked(config);
            Tables.checked(conversion);
            Tables.checked(compat);
            Tables.checked(template);
            Tables.checked(templateDim);
        }
    }

    public JdbcCategoryStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, Names.DEFAULT);
    }

    public JdbcCategoryStore(JdbcTemplate bizJdbcTemplate, Names names) {
        this.jdbc = bizJdbcTemplate;
        this.category = names.category();
        this.product = names.product();
        this.config = names.config();
        this.conversion = names.conversion();
        this.compat = names.compat();
        this.template = names.template();
        this.dim = names.templateDim();
    }

    // ---------------------------------------------------------------- 大类

    /** 全部大类，按排序号。 */
    public List<Category> allCategories() {
        List<Category> rows = new ArrayList<>(jdbc.query(allCategoriesSql(), CATEGORY));
        rows.sort((a, b) -> a.sortNo() != b.sortNo() ? Integer.compare(a.sortNo(), b.sortNo())
                : Long.compare(a.categoryId(), b.categoryId()));
        return rows;
    }

    public Optional<Category> findCategory(long categoryId) {
        return jdbc.query(findCategorySql(), CATEGORY, categoryId).stream().findFirst();
    }

    /** 按编码取一批；不存在的编码不在结果里。 */
    public List<Category> findCategoriesByCodes(Collection<String> codes) {
        List<String> distinct = new ArrayList<>(new LinkedHashSet<>(codes));
        List<Category> found = new ArrayList<>();
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            List<String> chunk = distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK));
            found.addAll(jdbc.query(findCategoriesByCodesSql(chunk.size()), CATEGORY, chunk.toArray()));
        }
        return found;
    }

    public Optional<Category> findCategoryByName(String name) {
        return jdbc.query(findCategoryByNameSql(), CATEGORY, name).stream().findFirst();
    }

    /** 新增一个大类。编码或名称重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertCategory(Category row, long operatorId) {
        jdbc.update("INSERT INTO " + category + " (category_id, category_code, name, steel, measure_type, accepted, "
                + "target_depth, sort_no, status, row_version, created_by, created_at, updated_by, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))", row.categoryId(), row.code(),
                row.name(), row.steel(), row.measureType().name(), row.accepted(), row.targetDepth(), row.sortNo(),
                row.status().name(), operatorId, operatorId);
    }

    /**
     * 改一个大类能改的那几列（名称、受理与否、目标深度、排序号、状态）。编码、是不是钢材、计量类型不改。
     * 带着读出来时的版本号改，被别人改过就改不到行。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean updateCategory(Category next, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + category + " SET name = ?, accepted = ?, target_depth = ?, sort_no = ?, "
                + "status = ?, row_version = row_version + 1, updated_by = ?, updated_at = NOW(3) "
                + "WHERE category_id = ? AND row_version = ?", next.name(), next.accepted(), next.targetDepth(),
                next.sortNo(), next.status().name(), operatorId, next.categoryId(), expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 品名

    /** 全部品名，带标准化深度。顺序不保证，用的地方自己排。 */
    public List<Product> allProducts() {
        Map<Long, Integer> depths = new HashMap<>();
        jdbc.query(allConfigsSql(), rs -> {
            depths.put(rs.getLong("product_id"), rs.getInt("std_depth"));
        });
        return withDepth(jdbc.query(allProductsSql(), PRODUCT), depths);
    }

    public Optional<Product> findProduct(long productId) {
        List<Product> rows = jdbc.query(findProductSql(), PRODUCT, productId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(withDepth(rows, depthsOf(rows)).get(0));
    }

    /** 一个大类的品名，按排序号；归口项的排序号最大，在最后。 */
    public List<Product> productsOf(long categoryId) {
        List<Product> rows = jdbc.query(productsOfSql(), PRODUCT, categoryId);
        return withDepth(rows, depthsOf(rows));
    }

    /** 按判重用的键取：归口项以外的品名就是名称。 */
    public Optional<Product> findProductByNameKey(String nameKey) {
        List<Product> rows = jdbc.query(findProductByNameKeySql(), PRODUCT, nameKey);
        return rows.isEmpty() ? Optional.empty() : Optional.of(withDepth(rows, depthsOf(rows)).get(0));
    }

    /** 归口项判重用的键：“#”加大类标识。品名不许以“#”开头，所以不会和品名撞。 */
    public static String longTailKey(long categoryId) {
        return "#" + categoryId;
    }

    /** 新增一个品名和它的配置。品名重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertProduct(Product row, long operatorId) {
        jdbc.update("INSERT INTO " + product + " (product_id, category_id, name, name_key, template_id, "
                + "std_quantity_unit, dim2_type, kg_basis, long_tail, sort_no, status, row_version, created_by, "
                + "created_at, updated_by, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))",
                row.productId(), row.categoryId(), row.name(),
                row.longTail() ? longTailKey(row.categoryId()) : row.name(), row.templateId(), row.quantityUnit(),
                name(row.dim2Type()), name(row.kgBasis()), row.longTail(), row.sortNo(), row.status().name(),
                operatorId, operatorId);
        jdbc.update("INSERT INTO " + config + " (product_id, std_depth, updated_by, updated_at) "
                + "VALUES (?, ?, ?, NOW(3))", row.productId(), row.depth(), operatorId);
    }

    /**
     * 改一个品名（归口项不走这里）：所属大类、名称、模板、数量单位、第二维度、排序号、状态，以及配置里的标准化深度。
     * 带着读出来时的版本号改，被别人改过就改不到行，这时配置也不动。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean updateProduct(Product next, int expectedVersion, long operatorId) {
        int updated = jdbc.update("UPDATE " + product + " SET category_id = ?, name = ?, name_key = ?, "
                + "template_id = ?, std_quantity_unit = ?, dim2_type = ?, kg_basis = ?, sort_no = ?, status = ?, "
                + "row_version = row_version + 1, updated_by = ?, updated_at = NOW(3) "
                + "WHERE product_id = ? AND row_version = ? AND long_tail = 0", next.categoryId(), next.name(),
                next.name(), next.templateId(), next.quantityUnit(), name(next.dim2Type()), name(next.kgBasis()),
                next.sortNo(), next.status().name(), operatorId, next.productId(), expectedVersion);
        if (updated != 1) {
            return false;
        }
        jdbc.update("UPDATE " + config + " SET std_depth = ?, updated_by = ?, updated_at = NOW(3) "
                + "WHERE product_id = ? AND std_depth <> ?", next.depth(), operatorId, next.productId(), next.depth());
        return true;
    }

    // ---------------------------------------------------------------- 换算和兼容性规则

    /** 一个品名可以换算的上传单位，按单位的写法排序。 */
    public List<UnitConversion> conversionsOf(long productId) {
        List<UnitConversion> rows = new ArrayList<>(jdbc.query(conversionsOfSql(), CONVERSION, productId));
        // 和保存时收拾好的顺序一样，不靠数据库的排序规则
        rows.sort(Comparator.comparing(UnitConversion::uploadUnit));
        return rows;
    }

    /** 把一个品名的换算关系整个换掉。要在调用方的事务里。 */
    public void replaceConversions(long productId, List<UnitConversion> conversions, List<Long> ids, long operatorId) {
        jdbc.update("DELETE FROM " + conversion + " WHERE product_id = ?", productId);
        for (int i = 0; i < conversions.size(); i++) {
            UnitConversion c = conversions.get(i);
            jdbc.update("INSERT INTO " + conversion + " (conv_id, product_id, upload_unit, factor, created_by, "
                    + "created_at) VALUES (?, ?, ?, ?, ?, NOW(3))", ids.get(i), productId, c.uploadUnit(), c.factor(),
                    operatorId);
        }
    }

    /** 一个品名的兼容性规则，按牌号、判定排序。 */
    public List<CompatRule> compatRulesOf(long productId) {
        List<CompatRule> rows = new ArrayList<>(jdbc.query(compatRulesOfSql(), COMPAT, productId));
        // 和保存时收拾好的顺序一样：先牌号，同一个牌号合法的在前
        rows.sort(Comparator.comparing(CompatRule::materialCode).thenComparing(CompatRule::verdict));
        return rows;
    }

    /** 一个品名配一个牌号的规则：最多一条合法的、一条不合法的。 */
    public List<CompatRule> compatRulesOf(long productId, String materialCode) {
        return jdbc.query(compatRulesOfMaterialSql(), COMPAT, productId, materialCode);
    }

    /** 把一个品名的兼容性规则整个换掉。要在调用方的事务里。 */
    public void replaceCompatRules(long productId, List<CompatRule> rules, long operatorId) {
        jdbc.update("DELETE FROM " + compat + " WHERE product_id = ?", productId);
        jdbc.batchUpdate("INSERT INTO " + compat + " (compat_id, product_id, material_code, verdict, spec_range, "
                + "handling, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3))", rules, IN_CHUNK,
                (ps, rule) -> {
                    ps.setLong(1, rule.compatId());
                    ps.setLong(2, productId);
                    ps.setString(3, rule.materialCode());
                    ps.setString(4, rule.verdict().name());
                    ps.setString(5, rule.specRange());
                    ps.setString(6, rule.handling().name());
                    ps.setLong(7, operatorId);
                });
    }

    /**
     * 只把品名的版本号加 1：换算关系、兼容性规则变了而品名这一行别的列没变时用，
     * 这样同时进行的两个变更里后到的那个会发现“被别人改过”。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean touchProduct(long productId, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + product + " SET row_version = row_version + 1, updated_by = ?, "
                + "updated_at = NOW(3) WHERE product_id = ? AND row_version = ?", operatorId, productId,
                expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 模板

    /** 全部模板，带各自的维度，按排序号。 */
    public List<DimensionTemplate> templates() {
        Map<Long, List<DimensionTemplate.Dim>> dims = new HashMap<>();
        jdbc.query(allTemplateDimsSql(), rs -> {
            dims.computeIfAbsent(rs.getLong("template_id"), id -> new ArrayList<>()).add(new DimensionTemplate.Dim(
                    rs.getLong("dim_id"), rs.getInt("seq"), rs.getString("dim_code"), rs.getString("name"),
                    DimensionTemplate.ValueKind.valueOf(rs.getString("value_kind")), rs.getString("unit"),
                    rs.getString("api_field"), rs.getBoolean("required"), rs.getString("note")));
        });
        List<DimensionTemplate> templates = new ArrayList<>(jdbc.query(allTemplatesSql(), (rs, rowNum) -> {
            List<DimensionTemplate.Dim> own = new ArrayList<>(dims.getOrDefault(rs.getLong("template_id"), List.of()));
            own.sort((a, b) -> Integer.compare(a.seq(), b.seq()));
            return new DimensionTemplate(rs.getLong("template_id"), rs.getString("template_code"),
                    rs.getString("name"), rs.getBoolean("allows_quantity"), rs.getInt("sort_no"), own);
        }));
        templates.sort((a, b) -> Integer.compare(a.sortNo(), b.sortNo()));
        return templates;
    }

    // ---------------------------------------------------------------- 公共

    private Map<Long, Integer> depthsOf(List<Product> rows) {
        Map<Long, Integer> depths = new HashMap<>();
        for (int from = 0; from < rows.size(); from += IN_CHUNK) {
            List<Product> chunk = rows.subList(from, Math.min(rows.size(), from + IN_CHUNK));
            jdbc.query(configsSql(chunk.size()), rs -> {
                depths.put(rs.getLong("product_id"), rs.getInt("std_depth"));
            }, chunk.stream().map(Product::productId).toArray());
        }
        return depths;
    }

    private static List<Product> withDepth(List<Product> rows, Map<Long, Integer> depths) {
        List<Product> result = new ArrayList<>(rows.size());
        for (Product p : rows) {
            Integer depth = depths.get(p.productId());
            if (depth == null) {
                throw new IllegalStateException("品名 " + p.productId() + " 没有标准化配置");
            }
            result.add(new Product(p.productId(), p.categoryId(), p.name(), p.templateId(), p.quantityUnit(),
                    p.dim2Type(), p.kgBasis(), p.longTail(), depth, p.sortNo(), p.status(), p.rowVersion()));
        }
        return result;
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    // ---------------------------------------------------------------- 查询用的语句，执行计划的自检也用

    /** 标识都是正数：写成主键上的范围，是“把这张表读一遍”，但不是没有条件的全表扫描。下面几条“全部”同理。 */
    String allCategoriesSql() {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category + " WHERE category_id > 0";
    }

    String findCategorySql() {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category + " WHERE category_id = ?";
    }

    String findCategoriesByCodesSql(int count) {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category + " WHERE category_code IN ("
                + Tables.marks(count) + ")";
    }

    String findCategoryByNameSql() {
        return "SELECT " + CATEGORY_COLUMNS + " FROM " + category + " WHERE name = ?";
    }

    String allProductsSql() {
        return "SELECT " + PRODUCT_COLUMNS + " FROM " + product + " WHERE product_id > 0";
    }

    String allConfigsSql() {
        return "SELECT product_id, std_depth FROM " + config + " WHERE product_id > 0";
    }

    String configsSql(int count) {
        return "SELECT product_id, std_depth FROM " + config + " WHERE product_id IN (" + Tables.marks(count) + ")";
    }

    String findProductSql() {
        return "SELECT " + PRODUCT_COLUMNS + " FROM " + product + " WHERE product_id = ?";
    }

    String productsOfSql() {
        // 表小的时候优化器按代价算宁可扫全表；指明用“大类 + 排序号”的索引
        return "SELECT /*+ USE_INDEX(" + product + ", idx_md_product_category) */ " + PRODUCT_COLUMNS + " FROM "
                + product + " WHERE category_id = ? ORDER BY sort_no, product_id";
    }

    String findProductByNameKeySql() {
        return "SELECT " + PRODUCT_COLUMNS + " FROM " + product + " WHERE name_key = ?";
    }

    String conversionsOfSql() {
        return "SELECT upload_unit, factor FROM " + conversion + " WHERE product_id = ?";
    }

    String compatRulesOfSql() {
        return "SELECT " + COMPAT_COLUMNS + " FROM " + compat + " WHERE product_id = ?";
    }

    String compatRulesOfMaterialSql() {
        return "SELECT " + COMPAT_COLUMNS + " FROM " + compat + " WHERE product_id = ? AND material_code = ?";
    }

    String allTemplatesSql() {
        return "SELECT template_id, template_code, name, allows_quantity, sort_no FROM " + template
                + " WHERE template_id > 0";
    }

    String allTemplateDimsSql() {
        return "SELECT dim_id, template_id, seq, dim_code, name, value_kind, unit, api_field, required, note FROM "
                + dim + " WHERE dim_id > 0";
    }
}
