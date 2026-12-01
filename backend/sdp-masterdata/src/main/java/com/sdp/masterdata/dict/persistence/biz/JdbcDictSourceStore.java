package com.sdp.masterdata.dict.persistence.biz;

import com.sdp.masterdata.change.DictType;
import com.sdp.masterdata.dict.DictEnums;
import com.sdp.masterdata.dict.DictRows.BandMemberRow;
import com.sdp.masterdata.dict.DictRows.BandRow;
import com.sdp.masterdata.dict.DictRows.BandSchemeRow;
import com.sdp.masterdata.dict.DictRows.BrandAliasRow;
import com.sdp.masterdata.dict.DictRows.BrandCategoryRow;
import com.sdp.masterdata.dict.DictRows.BrandRow;
import com.sdp.masterdata.dict.DictRows.CategoryRow;
import com.sdp.masterdata.dict.DictRows.DimDefRow;
import com.sdp.masterdata.dict.DictRows.DnRow;
import com.sdp.masterdata.dict.DictRows.GradeAliasRow;
import com.sdp.masterdata.dict.DictRows.GradeRow;
import com.sdp.masterdata.dict.DictRows.MergeRow;
import com.sdp.masterdata.dict.DictRows.MillRow;
import com.sdp.masterdata.dict.DictRows.ProductRow;
import com.sdp.masterdata.dict.DictRows.RegionRow;
import com.sdp.masterdata.dict.DictRows.StdAliasRow;
import com.sdp.masterdata.dict.DictRows.StdValueRow;
import com.sdp.masterdata.dict.DictRows.TemplateDimRow;
import com.sdp.masterdata.dict.DictRows.TemplateRow;
import com.sdp.masterdata.dict.DictRows.UnitConvRow;
import com.sdp.masterdata.dict.DictRows.WeightRow;
import com.sdp.masterdata.dict.DictSource;
import com.sdp.masterdata.dict.DictVersionRule;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 字典接口读的表（业务库）：字典版本号、行政区划的同步批次，和品类树、统计维度、材质、生产厂家与品牌、行政区划
 * 这几组主数据表，一共 23 张，都只读。
 *
 * <p>这些表是几行到几千行的字典，不是大表。装配一种字典要把相关的表各读一遍，所以这里每张表一条“整张读出来”的语句，
 * 写成主键上的一段范围；表之间不在 SQL 里关联，在程序里拼。各模块自己的 Store 是按一个品名、一个牌号来查的，
 * 拿它们装配整本字典要一个品名一个品名地查，所以这里另写了一份只读的语句，没有改它们。
 * 每条语句走哪个索引见 backend/README.md“字典接口与缓存”。
 *
 * <p>只取要下发的列：品牌归在哪家企业名下、归属依据这几列不取；只对一家企业起作用的别名不取。
 */
public class JdbcDictSourceStore implements DictSource {

    /** 一条语句里 IN 最多带多少个值。 */
    private static final int IN_CHUNK = 500;

    /*
     * 正式的表名。下面的表名字段因为测试要换成临时表才做成了字段；
     * 大表 SQL 纪律的守卫检查按“DEFAULT_ 加字段名的大写”找到这里的常量，照正式的表名来看每一条语句。
     */
    static final String DEFAULT_VERSION = "md_dict_version";
    static final String DEFAULT_SYNC = "md_region_sync";
    static final String DEFAULT_CATEGORY = "md_category";
    static final String DEFAULT_PRODUCT = "md_product";
    static final String DEFAULT_TEMPLATE = "md_dimension_template";
    static final String DEFAULT_TEMPLATEDIM = "md_dimension_template_dim";
    static final String DEFAULT_CONVERSION = "md_product_unit_conv";
    static final String DEFAULT_DEF = "md_dim_def";
    static final String DEFAULT_SCHEME = "md_dim_band_scheme";
    static final String DEFAULT_BAND = "md_dim_band";
    static final String DEFAULT_MEMBER = "md_dim_band_member";
    static final String DEFAULT_VALUE = "md_dim_std_value";
    static final String DEFAULT_ALIAS = "md_dim_std_alias";
    static final String DEFAULT_DNMAP = "md_dim_dn_map";
    static final String DEFAULT_MERGEGROUP = "md_dim_merge_group";
    static final String DEFAULT_WEIGHT = "md_dim_theory_weight";
    static final String DEFAULT_GRADE = "md_material_grade";
    static final String DEFAULT_GRADEALIAS = "md_material_alias";
    static final String DEFAULT_MILL = "md_mill";
    static final String DEFAULT_BRAND = "md_brand";
    static final String DEFAULT_BRANDCATEGORY = "md_brand_category";
    static final String DEFAULT_BRANDALIAS = "md_brand_alias";
    static final String DEFAULT_REGION = "md_region";

    private static final RowMapper<CategoryRow> CATEGORY = (rs, n) -> new CategoryRow(rs.getLong("category_id"),
            rs.getString("category_code"), rs.getString("name"), rs.getString("measure_type"),
            rs.getBoolean("accepted"), rs.getInt("sort_no"), "ENABLED".equals(rs.getString("status")));
    private static final RowMapper<ProductRow> PRODUCT = (rs, n) -> new ProductRow(rs.getLong("product_id"),
            rs.getLong("category_id"), rs.getString("name"), rs.getLong("template_id"),
            rs.getString("std_quantity_unit"), rs.getString("dim2_type"), rs.getString("kg_basis"),
            rs.getInt("sort_no"), "ENABLED".equals(rs.getString("status")));
    private static final RowMapper<TemplateRow> TEMPLATE = (rs, n) -> new TemplateRow(rs.getLong("template_id"),
            rs.getString("template_code"), rs.getString("name"));
    private static final RowMapper<TemplateDimRow> TEMPLATE_DIM = (rs, n) -> new TemplateDimRow(
            rs.getLong("dim_id"), rs.getLong("template_id"), rs.getInt("seq"), rs.getString("dim_code"),
            rs.getString("name"), rs.getString("value_kind"), rs.getString("unit"), rs.getString("api_field"),
            rs.getBoolean("required"));
    private static final RowMapper<UnitConvRow> CONVERSION = (rs, n) -> new UnitConvRow(rs.getLong("product_id"),
            rs.getString("upload_unit"), rs.getBigDecimal("factor"));
    private static final RowMapper<DimDefRow> DEF = (rs, n) -> new DimDefRow(rs.getLong("dim_id"),
            rs.getLong("product_id"), rs.getString("disclose_mode"), rs.getString("value_source"),
            rs.getString("spec_norm"), rs.getString("other_label"), rs.getString("blank_label"));
    private static final RowMapper<BandSchemeRow> SCHEME = (rs, n) -> new BandSchemeRow(rs.getLong("scheme_id"),
            rs.getLong("product_id"), rs.getLong("dim_id"), rs.getString("band_kind"), rs.getInt("version_no"),
            rs.getObject("effective_date", LocalDate.class));
    private static final RowMapper<BandRow> BAND = (rs, n) -> new BandRow(rs.getLong("band_id"),
            rs.getLong("scheme_id"), rs.getInt("seq"), rs.getString("name"), rs.getBigDecimal("lower_bound"),
            rs.getBigDecimal("upper_bound"));
    private static final RowMapper<BandMemberRow> MEMBER = (rs, n) -> new BandMemberRow(rs.getLong("scheme_id"),
            rs.getLong("band_id"), rs.getString("spec_code"));
    private static final RowMapper<StdValueRow> VALUE = (rs, n) -> new StdValueRow(rs.getLong("value_id"),
            rs.getLong("product_id"), rs.getLong("dim_id"), rs.getString("code"), rs.getBigDecimal("num_value"),
            rs.getString("display_name"), rs.getInt("sort_no"));
    private static final RowMapper<StdAliasRow> ALIAS = (rs, n) -> new StdAliasRow(rs.getLong("alias_id"),
            rs.getLong("value_id"), rs.getString("alias_text"));
    private static final RowMapper<DnRow> DN = (rs, n) -> new DnRow(rs.getLong("map_id"), rs.getString("dn_code"),
            rs.getString("entry_kind"), rs.getString("entry_text"), rs.getBigDecimal("num_value"));
    private static final RowMapper<MergeRow> MERGE = (rs, n) -> new MergeRow(rs.getString("spec_norm"),
            rs.getLong("group_id"), rs.getString("spec_code"));
    private static final RowMapper<WeightRow> WEIGHT = (rs, n) -> new WeightRow(rs.getLong("product_id"),
            rs.getString("model_code"), rs.getBigDecimal("kg_per_meter"), rs.getString("standard"));
    private static final RowMapper<GradeRow> GRADE = (rs, n) -> new GradeRow(rs.getLong("grade_id"),
            rs.getString("grade_code"), rs.getString("steel_family"), rs.getString("standard"));
    private static final RowMapper<GradeAliasRow> GRADE_ALIAS = (rs, n) -> new GradeAliasRow(rs.getLong("alias_id"),
            rs.getLong("grade_id"), rs.getString("alias"));
    private static final RowMapper<MillRow> MILL = (rs, n) -> new MillRow(rs.getLong("mill_id"),
            rs.getString("name"), rs.getString("group_name"));
    private static final RowMapper<BrandRow> BRAND = (rs, n) -> {
        long millId = rs.getLong("mill_id");
        return new BrandRow(rs.getLong("brand_id"), rs.wasNull() ? null : millId, rs.getString("name"),
                rs.getBoolean("standard_value"));
    };
    private static final RowMapper<BrandCategoryRow> BRAND_CATEGORY = (rs, n) -> new BrandCategoryRow(
            rs.getLong("brand_id"), rs.getString("category_code"));
    private static final RowMapper<BrandAliasRow> BRAND_ALIAS = (rs, n) -> new BrandAliasRow(rs.getLong("alias_id"),
            rs.getLong("brand_id"), rs.getString("category_code"), rs.getString("alias"));
    private static final RowMapper<RegionRow> REGION = (rs, n) -> new RegionRow(rs.getString("region_code"),
            rs.getString("name"), rs.getInt("level"), rs.getString("parent_code"));

    private final JdbcTemplate jdbc;
    private final String version;
    private final String sync;
    private final String category;
    private final String product;
    private final String template;
    private final String templatedim;
    private final String conversion;
    private final String def;
    private final String scheme;
    private final String band;
    private final String member;
    private final String value;
    private final String alias;
    private final String dnmap;
    private final String mergegroup;
    private final String weight;
    private final String grade;
    private final String gradealias;
    private final String mill;
    private final String brand;
    private final String brandcategory;
    private final String brandalias;
    private final String region;

    public JdbcDictSourceStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, Names.DEFAULTS);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcDictSourceStore(JdbcTemplate bizJdbcTemplate, Names names) {
        this.jdbc = bizJdbcTemplate;
        this.version = DictTables.checked(names.version());
        this.sync = DictTables.checked(names.sync());
        this.category = DictTables.checked(names.category());
        this.product = DictTables.checked(names.product());
        this.template = DictTables.checked(names.template());
        this.templatedim = DictTables.checked(names.templateDim());
        this.conversion = DictTables.checked(names.conversion());
        this.def = DictTables.checked(names.def());
        this.scheme = DictTables.checked(names.scheme());
        this.band = DictTables.checked(names.band());
        this.member = DictTables.checked(names.member());
        this.value = DictTables.checked(names.value());
        this.alias = DictTables.checked(names.alias());
        this.dnmap = DictTables.checked(names.dnMap());
        this.mergegroup = DictTables.checked(names.mergeGroup());
        this.weight = DictTables.checked(names.weight());
        this.grade = DictTables.checked(names.grade());
        this.gradealias = DictTables.checked(names.gradeAlias());
        this.mill = DictTables.checked(names.mill());
        this.brand = DictTables.checked(names.brand());
        this.brandcategory = DictTables.checked(names.brandCategory());
        this.brandalias = DictTables.checked(names.brandAlias());
        this.region = DictTables.checked(names.region());
    }

    // ------------------------------------------------------------ 版本号

    @Override
    public String version(DictType type) {
        return switch (type) {
            case REGION -> DictVersionRule.region(versionRow(type).label(), latestSyncSeq());
            case ENUM -> DictVersionRule.enums(versionRow(type).label(), DictEnums.fingerprint());
            case DIMENSION_TEMPLATES -> templatesVersion();
            default -> versionRow(type).label();
        };
    }

    private VersionRow versionRow(DictType type) {
        return jdbc.query(versionSql(1), VersionRow.MAPPER, type.code()).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("字典 " + type.code() + " 没有版本号"));
    }

    /** 一条语句取两行：自己的标签和品类字典的版本序号，是同一时刻的。 */
    private String templatesVersion() {
        List<VersionRow> rows = jdbc.query(versionSql(2), VersionRow.MAPPER, DictType.DIMENSION_TEMPLATES.code(),
                DictType.CATEGORY.code());
        VersionRow own = pick(rows, DictType.DIMENSION_TEMPLATES);
        VersionRow categoryRow = pick(rows, DictType.CATEGORY);
        return DictVersionRule.templates(own.label(), categoryRow.seq());
    }

    private static VersionRow pick(List<VersionRow> rows, DictType type) {
        return rows.stream().filter(row -> row.type().equals(type.code())).findFirst()
                .orElseThrow(() -> new IllegalStateException("字典 " + type.code() + " 没有版本号"));
    }

    /** 最近一批行政区划同步的序号；一批都没有时是 0。 */
    private long latestSyncSeq() {
        return jdbc.query(latestSyncSql(), (rs, n) -> rs.getLong("sync_seq")).stream().findFirst().orElse(0L);
    }

    String versionSql(int count) {
        return "SELECT dict_type, version_seq, version_label FROM " + version + " WHERE dict_type IN ("
                + DictTables.marks(count) + ")";
    }

    String latestSyncSql() {
        return "SELECT sync_seq FROM " + sync + " WHERE sync_seq > 0 ORDER BY sync_seq DESC LIMIT 1";
    }

    // ------------------------------------------------------------ 品类树

    @Override
    public List<CategoryRow> categories() {
        return jdbc.query(categoriesSql(), CATEGORY);
    }

    @Override
    public List<ProductRow> products() {
        return jdbc.query(productsSql(), PRODUCT);
    }

    @Override
    public List<TemplateRow> templates() {
        return jdbc.query(templatesSql(), TEMPLATE);
    }

    @Override
    public List<TemplateDimRow> templateDims() {
        return jdbc.query(templateDimsSql(), TEMPLATE_DIM);
    }

    @Override
    public List<UnitConvRow> unitConversions() {
        return jdbc.query(unitConversionsSql(), CONVERSION);
    }

    String categoriesSql() {
        return "SELECT category_id, category_code, name, measure_type, accepted, sort_no, status FROM " + category
                + " WHERE category_id > 0";
    }

    String productsSql() {
        return "SELECT product_id, category_id, name, template_id, std_quantity_unit, dim2_type, kg_basis, sort_no, "
                + "status FROM " + product + " WHERE product_id > 0";
    }

    String templatesSql() {
        return "SELECT template_id, template_code, name FROM " + template + " WHERE template_id > 0";
    }

    String templateDimsSql() {
        return "SELECT dim_id, template_id, seq, dim_code, name, value_kind, unit, api_field, required FROM "
                + templatedim + " WHERE dim_id > 0";
    }

    String unitConversionsSql() {
        return "SELECT product_id, upload_unit, factor FROM " + conversion + " WHERE conv_id > 0";
    }

    // ------------------------------------------------------------ 统计维度、分段与取值表

    @Override
    public List<DimDefRow> dimDefs() {
        return jdbc.query(dimDefsSql(), DEF);
    }

    @Override
    public List<BandSchemeRow> activeBandSchemes() {
        return jdbc.query(activeBandSchemesSql(), SCHEME);
    }

    @Override
    public List<BandRow> bandsOf(Collection<Long> schemeIds) {
        List<BandRow> rows = new ArrayList<>();
        for (List<Long> chunk : chunks(schemeIds)) {
            rows.addAll(jdbc.query(bandsSql(chunk.size()), BAND, chunk.toArray()));
        }
        return rows;
    }

    @Override
    public List<BandMemberRow> bandMembersOf(Collection<Long> schemeIds) {
        List<BandMemberRow> rows = new ArrayList<>();
        for (List<Long> chunk : chunks(schemeIds)) {
            rows.addAll(jdbc.query(bandMembersSql(chunk.size()), MEMBER, chunk.toArray()));
        }
        return rows;
    }

    @Override
    public List<StdValueRow> enabledStdValues() {
        return jdbc.query(enabledStdValuesSql(), VALUE);
    }

    @Override
    public List<StdAliasRow> sharedStdAliases() {
        return jdbc.query(sharedStdAliasesSql(), ALIAS);
    }

    @Override
    public List<DnRow> dnEntries() {
        return jdbc.query(dnEntriesSql(), DN);
    }

    @Override
    public List<MergeRow> mergeGroups() {
        return jdbc.query(mergeGroupsSql(), MERGE);
    }

    @Override
    public List<WeightRow> theoryWeights() {
        return jdbc.query(theoryWeightsSql(), WEIGHT);
    }

    String dimDefsSql() {
        return "SELECT dim_id, product_id, disclose_mode, value_source, spec_norm, other_label, blank_label FROM "
                + def + " WHERE dim_id > 0";
    }

    String activeBandSchemesSql() {
        return "SELECT scheme_id, product_id, dim_id, band_kind, version_no, effective_date FROM " + scheme
                + " WHERE scheme_id > 0 AND status = 'ACTIVE'";
    }

    /**
     * 指定走 (scheme_id, seq) 的唯一索引：表小的时候优化器会按代价选全表扫描，等历史版本攒多了、统计信息又没跟上，
     * 就成了每次读分段字典都扫一遍历史。
     */
    String bandsSql(int count) {
        return "SELECT /*+ USE_INDEX(" + band + ", uk_md_dim_band_seq) */ band_id, scheme_id, seq, name, "
                + "lower_bound, upper_bound FROM " + band + " WHERE scheme_id IN (" + DictTables.marks(count) + ")";
    }

    String bandMembersSql(int count) {
        return "SELECT scheme_id, band_id, spec_code FROM " + member + " WHERE scheme_id IN ("
                + DictTables.marks(count) + ")";
    }

    String enabledStdValuesSql() {
        return "SELECT value_id, product_id, dim_id, code, num_value, display_name, sort_no FROM " + value
                + " WHERE value_id > 0 AND status = 'ENABLED'";
    }

    /** enterprise_id 是 0 的才是对全部企业起作用的。 */
    String sharedStdAliasesSql() {
        return "SELECT alias_id, value_id, alias_text FROM " + alias + " WHERE alias_id > 0 AND enterprise_id = 0";
    }

    String dnEntriesSql() {
        return "SELECT map_id, dn_code, entry_kind, entry_text, num_value FROM " + dnmap + " WHERE map_id > 0";
    }

    String mergeGroupsSql() {
        return "SELECT spec_norm, group_id, spec_code FROM " + mergegroup + " WHERE spec_norm > ''";
    }

    String theoryWeightsSql() {
        return "SELECT product_id, model_code, kg_per_meter, standard FROM " + weight + " WHERE weight_id > 0";
    }

    // ------------------------------------------------------------ 材质、生产厂家与品牌

    @Override
    public List<GradeRow> enabledGrades() {
        return jdbc.query(enabledGradesSql(), GRADE);
    }

    @Override
    public List<GradeAliasRow> gradeAliases() {
        return jdbc.query(gradeAliasesSql(), GRADE_ALIAS);
    }

    @Override
    public List<MillRow> mills() {
        return jdbc.query(millsSql(), MILL);
    }

    @Override
    public List<BrandRow> enabledBrands() {
        return jdbc.query(enabledBrandsSql(), BRAND);
    }

    @Override
    public List<BrandCategoryRow> brandCategories() {
        return jdbc.query(brandCategoriesSql(), BRAND_CATEGORY);
    }

    @Override
    public List<BrandAliasRow> brandAliases() {
        return jdbc.query(brandAliasesSql(), BRAND_ALIAS);
    }

    String enabledGradesSql() {
        return "SELECT grade_id, grade_code, steel_family, standard FROM " + grade
                + " WHERE grade_id > 0 AND status = 'ENABLED'";
    }

    /** kind 是 NAME 的那一行就是标准牌号自己，不算别名。 */
    String gradeAliasesSql() {
        return "SELECT alias_id, grade_id, alias FROM " + gradealias + " WHERE alias_id > 0 AND kind = 'ALIAS'";
    }

    String millsSql() {
        return "SELECT mill_id, name, group_name FROM " + mill + " WHERE mill_id > 0";
    }

    String enabledBrandsSql() {
        return "SELECT brand_id, mill_id, name, standard_value FROM " + brand
                + " WHERE brand_id > 0 AND status = 'ENABLED'";
    }

    String brandCategoriesSql() {
        return "SELECT brand_id, category_code FROM " + brandcategory + " WHERE id > 0";
    }

    String brandAliasesSql() {
        return "SELECT alias_id, brand_id, category_code, alias FROM " + brandalias
                + " WHERE alias_id > 0 AND kind = 'ALIAS'";
    }

    // ------------------------------------------------------------ 行政区划

    @Override
    public List<RegionRow> enabledRegions() {
        return jdbc.query(enabledRegionsSql(), REGION);
    }

    String enabledRegionsSql() {
        return "SELECT region_code, name, level, parent_code FROM " + region
                + " WHERE region_code > '' AND status = 'ENABLED'";
    }

    // ------------------------------------------------------------ 共用

    /** 这个类的每一条语句，名字到语句。执行计划的自检按它逐条看，新加的语句也要放进来。 */
    Map<String, String> statements() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("version", versionSql(1));
        all.put("versionPair", versionSql(2));
        all.put("latestSync", latestSyncSql());
        all.put("categories", categoriesSql());
        all.put("products", productsSql());
        all.put("templates", templatesSql());
        all.put("templateDims", templateDimsSql());
        all.put("unitConversions", unitConversionsSql());
        all.put("dimDefs", dimDefsSql());
        all.put("activeBandSchemes", activeBandSchemesSql());
        all.put("bands", bandsSql(2));
        all.put("bandMembers", bandMembersSql(2));
        all.put("enabledStdValues", enabledStdValuesSql());
        all.put("sharedStdAliases", sharedStdAliasesSql());
        all.put("dnEntries", dnEntriesSql());
        all.put("mergeGroups", mergeGroupsSql());
        all.put("theoryWeights", theoryWeightsSql());
        all.put("enabledGrades", enabledGradesSql());
        all.put("gradeAliases", gradeAliasesSql());
        all.put("mills", millsSql());
        all.put("enabledBrands", enabledBrandsSql());
        all.put("brandCategories", brandCategoriesSql());
        all.put("brandAliases", brandAliasesSql());
        all.put("enabledRegions", enabledRegionsSql());
        return all;
    }

    private static List<List<Long>> chunks(Collection<Long> ids) {
        List<Long> all = List.copyOf(ids);
        List<List<Long>> chunks = new ArrayList<>();
        for (int from = 0; from < all.size(); from += IN_CHUNK) {
            chunks.add(all.subList(from, Math.min(all.size(), from + IN_CHUNK)));
        }
        return chunks;
    }

    private record VersionRow(String type, long seq, String label) {

        static final RowMapper<VersionRow> MAPPER = (rs, n) -> new VersionRow(rs.getString("dict_type"),
                rs.getLong("version_seq"), rs.getString("version_label"));
    }

    /** 23 张表的名字。 */
    public record Names(String version, String sync, String category, String product, String template,
                        String templateDim, String conversion, String def, String scheme, String band,
                        String member, String value, String alias, String dnMap, String mergeGroup, String weight,
                        String grade, String gradeAlias, String mill, String brand, String brandCategory,
                        String brandAlias, String region) {

        public static final Names DEFAULTS = new Names(DEFAULT_VERSION, DEFAULT_SYNC, DEFAULT_CATEGORY,
                DEFAULT_PRODUCT, DEFAULT_TEMPLATE, DEFAULT_TEMPLATEDIM, DEFAULT_CONVERSION, DEFAULT_DEF,
                DEFAULT_SCHEME, DEFAULT_BAND, DEFAULT_MEMBER, DEFAULT_VALUE, DEFAULT_ALIAS, DEFAULT_DNMAP,
                DEFAULT_MERGEGROUP, DEFAULT_WEIGHT, DEFAULT_GRADE, DEFAULT_GRADEALIAS, DEFAULT_MILL, DEFAULT_BRAND,
                DEFAULT_BRANDCATEGORY, DEFAULT_BRANDALIAS, DEFAULT_REGION);
    }
}
