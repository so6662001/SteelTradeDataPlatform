package com.sdp.masterdata.mill.persistence.biz;

import com.sdp.common.paging.KeysetCursor;
import com.sdp.common.paging.KeysetPage;
import com.sdp.common.paging.KeysetSpec;
import com.sdp.masterdata.material.MaterialStatus;
import com.sdp.masterdata.mill.Brand;
import com.sdp.masterdata.mill.Mill;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 生产厂家与品牌的四张表（业务库的 md_mill、md_brand、md_brand_category、md_brand_alias）。
 *
 * <p>都是几千行到几万行的字典。按标识、按归一以后的名称、按“大类 + 归一以后的词”、按归属企业、按品牌取大类和词，
 * 都走主键、唯一键或索引；列表按品牌标识翻页（按大类筛选时在“大类 + 品牌”的唯一键上翻）。表之间不在 SQL 里关联，在程序里拼。
 */
public class JdbcMillStore {

    private static final String MILL_COLUMNS = "mill_id, name, group_name, row_version";
    private static final String BRAND_COLUMNS = "brand_id, mill_id, name, standard_value, owner_enterprise_id, "
            + "owner_basis, link_note, status, row_version";
    private static final String WORD_COLUMNS = "alias_id, brand_id, category_code, alias, alias_norm, kind";
    private static final String KIND_NAME = "NAME";
    private static final String KIND_ALIAS = "ALIAS";
    /** 一条语句里 IN 最多带多少个值。 */
    private static final int IN_CHUNK = 500;
    private static final KeysetSpec BRAND_ORDER = KeysetSpec.ascending("brand_id");

    private static final RowMapper<Mill> MILL = (rs, rowNum) -> new Mill(rs.getLong("mill_id"), rs.getString("name"),
            rs.getString("group_name"), rs.getInt("row_version"));

    private static final RowMapper<Brand> BRAND = (rs, rowNum) -> new Brand(rs.getLong("brand_id"),
            rs.getObject("mill_id", Long.class), rs.getString("name"), rs.getBoolean("standard_value"),
            rs.getObject("owner_enterprise_id", Long.class), rs.getString("owner_basis"), rs.getString("link_note"),
            MaterialStatus.valueOf(rs.getString("status")), rs.getInt("row_version"));

    private static final RowMapper<BrandWord> WORD = (rs, rowNum) -> new BrandWord(rs.getLong("alias_id"),
            rs.getLong("brand_id"), rs.getString("category_code"), rs.getString("alias"), rs.getString("alias_norm"),
            KIND_NAME.equals(rs.getString("kind")));

    /*
     * 正式的表名。下面的表名字段（mill、brand、scope、alias）因为测试要换成临时表才做成了字段；
     * 大表 SQL 纪律的守卫检查按“DEFAULT_ 加字段名的大写”找到这里的常量，照正式的表名来看每一条语句。
     */
    static final String DEFAULT_MILL = "md_mill";
    static final String DEFAULT_BRAND = "md_brand";
    static final String DEFAULT_SCOPE = "md_brand_category";
    static final String DEFAULT_ALIAS = "md_brand_alias";

    private final JdbcTemplate jdbc;
    private final String mill;
    private final String brand;
    /** 品牌适用的大类。 */
    private final String scope;
    private final String alias;

    /** 四张表的名字。可以换，只是为了测试时用临时表，不动正式的表。 */
    public record Names(String mill, String brand, String brandCategory, String brandAlias) {

        public static final Names DEFAULT = new Names(DEFAULT_MILL, DEFAULT_BRAND, DEFAULT_SCOPE, DEFAULT_ALIAS);

        public Names {
            Tables.checked(mill);
            Tables.checked(brand);
            Tables.checked(brandCategory);
            Tables.checked(brandAlias);
        }
    }

    /**
     * 品牌词表的一行：一个品牌在一个大类里的名称或者一个别名。
     *
     * @param aliasId      行的标识
     * @param brandId      指向的品牌
     * @param categoryCode 在哪个大类里匹配
     * @param text         词的原样
     * @param norm         归一以后的词
     * @param name         是品牌名称自己（true）还是别名（false）
     */
    public record BrandWord(long aliasId, long brandId, String categoryCode, String text, String norm, boolean name) {
    }

    public JdbcMillStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, Names.DEFAULT);
    }

    public JdbcMillStore(JdbcTemplate bizJdbcTemplate, Names names) {
        this.jdbc = bizJdbcTemplate;
        this.mill = names.mill();
        this.brand = names.brand();
        this.scope = names.brandCategory();
        this.alias = names.brandAlias();
    }

    // ---------------------------------------------------------------- 生产厂家

    public Optional<Mill> findMill(long millId) {
        return jdbc.query(findMillSql(), MILL, millId).stream().findFirst();
    }

    /** 按标识取一批；不存在的不在结果里。 */
    public List<Mill> findMills(Collection<Long> millIds) {
        List<Mill> found = new ArrayList<>();
        for (List<Long> chunk : chunks(millIds)) {
            found.addAll(jdbc.query(findMillsSql(chunk.size()), MILL, chunk.toArray()));
        }
        return found;
    }

    /** 按归一以后的标准名取。 */
    public Optional<Mill> findMillByNorm(String nameNorm) {
        return jdbc.query(findMillByNormSql(), MILL, nameNorm).stream().findFirst();
    }

    /** 新增一个生产厂家。归一以后的标准名重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertMill(Mill row, String nameNorm, long operatorId) {
        jdbc.update("INSERT INTO " + mill + " (mill_id, name, name_norm, group_name, row_version, created_by, "
                + "created_at, updated_by, updated_at) VALUES (?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))", row.millId(),
                row.name(), nameNorm, row.groupName(), operatorId, operatorId);
    }

    /**
     * 改生产厂家的标准名和所属集团。带着读出来时的版本号改，被别人改过就改不到行。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean updateMill(Mill next, String nameNorm, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + mill + " SET name = ?, name_norm = ?, group_name = ?, "
                + "row_version = row_version + 1, updated_by = ?, updated_at = NOW(3) "
                + "WHERE mill_id = ? AND row_version = ?", next.name(), nameNorm, next.groupName(), operatorId,
                next.millId(), expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 品牌

    public Optional<Brand> findBrand(long brandId) {
        return jdbc.query(findBrandSql(), BRAND, brandId).stream().findFirst();
    }

    /** 按标识取一批，按品牌标识从小到大；不存在的不在结果里。 */
    public List<Brand> findBrands(Collection<Long> brandIds) {
        List<Brand> found = new ArrayList<>();
        for (List<Long> chunk : chunks(brandIds)) {
            found.addAll(jdbc.query(findBrandsSql(chunk.size()), BRAND, chunk.toArray()));
        }
        found.sort(Comparator.comparingLong(Brand::brandId));
        return found;
    }

    /** 登记在这些企业名下的品牌（启用、停用的都在）。 */
    public List<Brand> brandsOwnedBy(Collection<Long> enterpriseIds) {
        List<Brand> found = new ArrayList<>();
        for (List<Long> chunk : chunks(enterpriseIds)) {
            found.addAll(jdbc.query(brandsOwnedBySql(chunk.size()), BRAND, chunk.toArray()));
        }
        return found;
    }

    /** 全部品牌，按品牌标识从小到大翻页。 */
    public KeysetPage<Brand> pageBrands(String cursor, int pageSize) {
        List<Brand> rows = jdbc.query(pageBrandsSql(BRAND_ORDER.fetchSize(pageSize)), BRAND, after(cursor));
        return BRAND_ORDER.page(rows, pageSize, row -> List.of(row.brandId()));
    }

    /** 适用于一个大类的品牌的标识，按品牌标识从小到大翻页。 */
    public KeysetPage<Long> pageBrandIdsOfCategory(String categoryCode, String cursor, int pageSize) {
        List<Long> rows = jdbc.queryForList(pageBrandIdsOfCategorySql(BRAND_ORDER.fetchSize(pageSize)), Long.class,
                categoryCode, after(cursor));
        return BRAND_ORDER.page(rows, pageSize, List::of);
    }

    private static long after(String cursor) {
        return cursor == null ? 0L : (Long) KeysetCursor.decode(cursor, Long.class).get(0);
    }

    /** 新增一个品牌。要在调用方的事务里。 */
    public void insertBrand(Brand row, long operatorId) {
        jdbc.update("INSERT INTO " + brand + " (brand_id, mill_id, name, standard_value, owner_enterprise_id, "
                + "owner_basis, link_note, status, row_version, created_by, created_at, updated_by, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))", row.brandId(), row.millId(), row.name(),
                row.standardValue(), row.ownerEnterpriseId(), row.ownerBasis(), row.linkNote(), row.status().name(),
                operatorId, operatorId);
    }

    /**
     * 改一个品牌能改的那几列（归属企业、归属依据、没有关联的说明、状态）。品牌名称、所属的生产厂家不改。
     * 带着读出来时的版本号改，被别人改过就改不到行。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean updateBrand(Brand next, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + brand + " SET owner_enterprise_id = ?, owner_basis = ?, link_note = ?, "
                + "status = ?, row_version = row_version + 1, updated_by = ?, updated_at = NOW(3) "
                + "WHERE brand_id = ? AND row_version = ?", next.ownerEnterpriseId(), next.ownerBasis(),
                next.linkNote(), next.status().name(), operatorId, next.brandId(), expectedVersion) == 1;
    }

    /**
     * 只把品牌的版本号加 1：适用的大类、别名变了而品牌这一行别的列没变时用。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean touchBrand(long brandId, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + brand + " SET row_version = row_version + 1, updated_by = ?, "
                + "updated_at = NOW(3) WHERE brand_id = ? AND row_version = ?", operatorId, brandId,
                expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 适用的大类

    /** 一批品牌各自适用的大类，按登记的先后。没有大类的品牌不在结果里。 */
    public Map<Long, List<String>> categoriesOf(Collection<Long> brandIds) {
        List<ScopeRow> rows = new ArrayList<>();
        for (List<Long> chunk : chunks(brandIds)) {
            rows.addAll(jdbc.query(categoriesOfSql(chunk.size()), (rs, rowNum) -> new ScopeRow(rs.getLong("id"),
                    rs.getLong("brand_id"), rs.getString("category_code")), chunk.toArray()));
        }
        rows.sort(Comparator.comparingLong(ScopeRow::id));
        Map<Long, List<String>> result = new LinkedHashMap<>();
        for (ScopeRow row : rows) {
            result.computeIfAbsent(row.brandId(), id -> new ArrayList<>()).add(row.categoryCode());
        }
        return result;
    }

    private record ScopeRow(long id, long brandId, String categoryCode) {
    }

    /**
     * 把一个品牌适用的大类整个换掉。要在调用方的事务里。
     *
     * @param ids 每一行用的标识，和大类一一对应
     */
    public void replaceCategories(long brandId, List<String> categoryCodes, List<Long> ids, long operatorId) {
        jdbc.update("DELETE FROM " + scope + " WHERE brand_id = ?", brandId);
        for (int i = 0; i < categoryCodes.size(); i++) {
            jdbc.update("INSERT INTO " + scope + " (id, brand_id, category_code, created_by, created_at) "
                    + "VALUES (?, ?, ?, ?, NOW(3))", ids.get(i), brandId, categoryCodes.get(i), operatorId);
        }
    }

    // ---------------------------------------------------------------- 词

    /** 一个大类里按归一以后的词取；没有登记过的不在结果里。 */
    public List<BrandWord> findWords(String categoryCode, Collection<String> norms) {
        List<BrandWord> found = new ArrayList<>();
        for (List<String> chunk : chunks(norms)) {
            List<Object> args = new ArrayList<>(chunk.size() + 1);
            args.add(categoryCode);
            args.addAll(chunk);
            found.addAll(jdbc.query(findWordsSql(chunk.size()), WORD, args.toArray()));
        }
        return found;
    }

    /** 一批品牌各自的词（每个适用的大类里各一份），按行的标识从小到大。 */
    public List<BrandWord> wordsOf(Collection<Long> brandIds) {
        List<BrandWord> found = new ArrayList<>();
        for (List<Long> chunk : chunks(brandIds)) {
            found.addAll(jdbc.query(wordsOfSql(chunk.size()), WORD, chunk.toArray()));
        }
        found.sort(Comparator.comparingLong(BrandWord::aliasId));
        return found;
    }

    /**
     * 把一个品牌的词整个换掉。同一个大类里归一以后和别的品牌的词相同时由唯一键拦下。要在调用方的事务里。
     */
    public void replaceWords(long brandId, List<BrandWord> words, long operatorId) {
        jdbc.update("DELETE FROM " + alias + " WHERE brand_id = ?", brandId);
        jdbc.batchUpdate("INSERT INTO " + alias + " (alias_id, brand_id, category_code, alias, alias_norm, kind, "
                + "created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3))", words, IN_CHUNK, (ps, word) -> {
                    ps.setLong(1, word.aliasId());
                    ps.setLong(2, brandId);
                    ps.setString(3, word.categoryCode());
                    ps.setString(4, word.text());
                    ps.setString(5, word.norm());
                    ps.setString(6, word.name() ? KIND_NAME : KIND_ALIAS);
                    ps.setLong(7, operatorId);
                });
    }

    private static <T> List<List<T>> chunks(Collection<T> values) {
        List<T> distinct = new ArrayList<>(new LinkedHashSet<>(values));
        List<List<T>> chunks = new ArrayList<>();
        for (int from = 0; from < distinct.size(); from += IN_CHUNK) {
            chunks.add(distinct.subList(from, Math.min(distinct.size(), from + IN_CHUNK)));
        }
        return chunks;
    }

    // ---------------------------------------------------------------- 查询用的语句，执行计划的自检也用

    String findMillSql() {
        return "SELECT " + MILL_COLUMNS + " FROM " + mill + " WHERE mill_id = ?";
    }

    String findMillsSql(int count) {
        return "SELECT " + MILL_COLUMNS + " FROM " + mill + " WHERE mill_id IN (" + Tables.marks(count) + ")";
    }

    String findMillByNormSql() {
        return "SELECT " + MILL_COLUMNS + " FROM " + mill + " WHERE name_norm = ?";
    }

    String findBrandSql() {
        return "SELECT " + BRAND_COLUMNS + " FROM " + brand + " WHERE brand_id = ?";
    }

    String findBrandsSql(int count) {
        return "SELECT " + BRAND_COLUMNS + " FROM " + brand + " WHERE brand_id IN (" + Tables.marks(count) + ")";
    }

    String brandsOwnedBySql(int count) {
        // 表小的时候优化器按代价算宁可扫全表；指明用“归属企业”的索引
        return "SELECT /*+ USE_INDEX(" + brand + ", idx_md_brand_owner) */ " + BRAND_COLUMNS + " FROM " + brand
                + " WHERE owner_enterprise_id IN (" + Tables.marks(count) + ")";
    }

    String pageBrandsSql(int limit) {
        return "SELECT " + BRAND_COLUMNS + " FROM " + brand + " WHERE " + BRAND_ORDER.predicate() + " ORDER BY "
                + BRAND_ORDER.orderBy() + " LIMIT " + limit;
    }

    String pageBrandIdsOfCategorySql(int limit) {
        return "SELECT /*+ USE_INDEX(" + scope + ", uk_md_brand_category) */ brand_id FROM " + scope
                + " WHERE category_code = ? AND " + BRAND_ORDER.predicate() + " ORDER BY " + BRAND_ORDER.orderBy()
                + " LIMIT " + limit;
    }

    String categoriesOfSql(int count) {
        return "SELECT /*+ USE_INDEX(" + scope + ", idx_md_brand_category_brand) */ id, brand_id, category_code FROM "
                + scope + " WHERE brand_id IN (" + Tables.marks(count) + ")";
    }

    String findWordsSql(int count) {
        return "SELECT " + WORD_COLUMNS + " FROM " + alias + " WHERE category_code = ? AND alias_norm IN ("
                + Tables.marks(count) + ")";
    }

    String wordsOfSql(int count) {
        return "SELECT /*+ USE_INDEX(" + alias + ", idx_md_brand_alias_brand) */ " + WORD_COLUMNS + " FROM " + alias
                + " WHERE brand_id IN (" + Tables.marks(count) + ")";
    }
}
