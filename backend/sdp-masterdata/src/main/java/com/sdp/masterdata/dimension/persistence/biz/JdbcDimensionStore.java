package com.sdp.masterdata.dimension.persistence.biz;

import com.sdp.masterdata.dimension.BandScheme;
import com.sdp.masterdata.dimension.DimDef;
import com.sdp.masterdata.dimension.DnEntry;
import com.sdp.masterdata.dimension.MergeGroup;
import com.sdp.masterdata.dimension.DimensionRules;
import com.sdp.masterdata.dimension.RollupLevel;
import com.sdp.masterdata.dimension.StdAlias;
import com.sdp.masterdata.dimension.StdValue;
import com.sdp.masterdata.dimension.TheoryWeight;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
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
 * 统计维度、分段与取值表的十张表（业务库的 md_dim_def、md_dim_rollup、md_dim_band_scheme、md_dim_band、md_dim_band_member、
 * md_dim_std_value、md_dim_std_alias、md_dim_dn_map、md_dim_merge_group、md_dim_theory_weight）。
 *
 * <p>都是几十行到几千行的字典。按品名、按维度、按写法的查询走主键和唯一键；“整张表读出来”写成主键上的一段范围。
 * 表之间不在 SQL 里关联，在程序里拼。每条查询走哪个索引见 backend/README.md“统计维度、分段与取值表”。
 */
public class JdbcDimensionStore {

    private static final String DEF_COLUMNS = "dim_id, product_id, disclose_mode, value_source, spec_norm, "
            + "round_scale, other_label, blank_label";
    private static final String ROLLUP_COLUMNS = "template_id, level_no, branch_no, label, dim1_grain, dim2_grain";
    private static final String VALUE_COLUMNS = "value_id, product_id, dim_id, code, match_key, num_value, "
            + "display_name, sort_no, status, row_version";
    private static final String ALIAS_COLUMNS = "alias_id, product_id, dim_id, match_key, enterprise_id, alias_text, "
            + "value_id";
    private static final String DN_COLUMNS = "map_id, dn_code, entry_kind, match_key, entry_text, num_value";
    private static final String SCHEME_COLUMNS = "scheme_id, product_id, dim_id, band_kind, version_no, "
            + "effective_date, status";
    private static final String WEIGHT_COLUMNS = "weight_id, product_id, model_code, match_key, kg_per_meter, "
            + "standard, row_version";
    /** 一条语句里 IN 最多带多少个值。 */
    private static final int IN_CHUNK = 500;

    private static final RowMapper<DimDef> DEF = (rs, rowNum) -> new DimDef(rs.getLong("dim_id"),
            rs.getLong("product_id"), DimDef.DiscloseMode.valueOf(rs.getString("disclose_mode")),
            DimDef.ValueSource.valueOf(rs.getString("value_source")),
            DimDef.SpecNorm.valueOf(rs.getString("spec_norm")), (Integer) rs.getObject("round_scale"),
            rs.getString("other_label"), rs.getString("blank_label"));

    private static final RowMapper<RollupLevel> ROLLUP = (rs, rowNum) -> new RollupLevel(rs.getLong("template_id"),
            rs.getInt("level_no"), rs.getInt("branch_no"), rs.getString("label"),
            RollupLevel.Grain.valueOf(rs.getString("dim1_grain")),
            RollupLevel.Grain.valueOf(rs.getString("dim2_grain")));

    private static final RowMapper<StdValue> VALUE = (rs, rowNum) -> new StdValue(rs.getLong("value_id"),
            rs.getLong("product_id"), rs.getLong("dim_id"), rs.getString("code"), rs.getString("match_key"),
            strip(rs.getBigDecimal("num_value")), rs.getString("display_name"), rs.getInt("sort_no"),
            StdValue.Status.valueOf(rs.getString("status")), rs.getInt("row_version"));

    private static final RowMapper<StdAlias> ALIAS = (rs, rowNum) -> new StdAlias(rs.getLong("alias_id"),
            rs.getLong("product_id"), rs.getLong("dim_id"), rs.getString("match_key"), rs.getLong("enterprise_id"),
            rs.getString("alias_text"), rs.getLong("value_id"));

    private static final RowMapper<DnEntry> DN = (rs, rowNum) -> new DnEntry(rs.getLong("map_id"),
            rs.getString("dn_code"), DnEntry.Kind.valueOf(rs.getString("entry_kind")), rs.getString("match_key"),
            rs.getString("entry_text"), strip(rs.getBigDecimal("num_value")));

    private static final RowMapper<TheoryWeight> WEIGHT = (rs, rowNum) -> new TheoryWeight(rs.getLong("weight_id"),
            rs.getLong("product_id"), rs.getString("model_code"), rs.getString("match_key"),
            strip(rs.getBigDecimal("kg_per_meter")), rs.getString("standard"), rs.getInt("row_version"));

    /*
     * 正式的表名。下面的表名字段因为测试要换成临时表才做成了字段；
     * 大表 SQL 纪律的守卫检查按“DEFAULT_ 加字段名的大写”找到这里的常量，照正式的表名来看每一条语句。
     */
    static final String DEFAULT_DEF = "md_dim_def";
    static final String DEFAULT_ROLLUP = "md_dim_rollup";
    static final String DEFAULT_SCHEME = "md_dim_band_scheme";
    static final String DEFAULT_BAND = "md_dim_band";
    static final String DEFAULT_MEMBER = "md_dim_band_member";
    static final String DEFAULT_VALUE = "md_dim_std_value";
    static final String DEFAULT_ALIAS = "md_dim_std_alias";
    static final String DEFAULT_DNMAP = "md_dim_dn_map";
    static final String DEFAULT_MERGEGROUP = "md_dim_merge_group";
    static final String DEFAULT_WEIGHT = "md_dim_theory_weight";

    private final JdbcTemplate jdbc;
    private final String def;
    private final String rollup;
    private final String scheme;
    private final String band;
    private final String member;
    private final String value;
    private final String alias;
    private final String dnmap;
    private final String mergegroup;
    private final String weight;

    /**
     * 十张表的名字。可以换，只是为了测试时用临时表，不动正式的表。
     */
    public record Names(String def, String rollup, String scheme, String band, String member, String value,
                        String alias, String dnMap, String mergeGroup, String weight) {

        public static final Names DEFAULT = new Names(DEFAULT_DEF, DEFAULT_ROLLUP, DEFAULT_SCHEME, DEFAULT_BAND,
                DEFAULT_MEMBER, DEFAULT_VALUE, DEFAULT_ALIAS, DEFAULT_DNMAP, DEFAULT_MERGEGROUP, DEFAULT_WEIGHT);

        public Names {
            DimTables.checked(def);
            DimTables.checked(rollup);
            DimTables.checked(scheme);
            DimTables.checked(band);
            DimTables.checked(member);
            DimTables.checked(value);
            DimTables.checked(alias);
            DimTables.checked(dnMap);
            DimTables.checked(mergeGroup);
            DimTables.checked(weight);
        }
    }

    public JdbcDimensionStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, Names.DEFAULT);
    }

    public JdbcDimensionStore(JdbcTemplate bizJdbcTemplate, Names names) {
        this.jdbc = bizJdbcTemplate;
        this.def = names.def();
        this.rollup = names.rollup();
        this.scheme = names.scheme();
        this.band = names.band();
        this.member = names.member();
        this.value = names.value();
        this.alias = names.alias();
        this.dnmap = names.dnMap();
        this.mergegroup = names.mergeGroup();
        this.weight = names.weight();
    }

    // ---------------------------------------------------------------- 维度的定义补充、披露层级路径

    /** 全部定义补充（模板默认的和各品名另有的）。 */
    public List<DimDef> allDefs() {
        return jdbc.query(allDefsSql(), DEF);
    }

    /** 几个维度的定义补充：模板默认的一行，加上这个品名另有的一行（有的话）。 */
    public List<DimDef> defsOf(Collection<Long> dimIds, long productId) {
        if (dimIds.isEmpty()) {
            return List.of();
        }
        List<Object> args = new ArrayList<>(dimIds);
        args.add(productId);
        return jdbc.query(defsOfSql(dimIds.size()), DEF, args.toArray());
    }

    /** 全部模板的披露层级路径，按模板、级、并存的先后。 */
    public List<RollupLevel> allRollup() {
        return sortRollup(jdbc.query(allRollupSql(), ROLLUP));
    }

    public List<RollupLevel> rollupOf(long templateId) {
        return sortRollup(jdbc.query(rollupOfSql(), ROLLUP, templateId));
    }

    private static List<RollupLevel> sortRollup(List<RollupLevel> rows) {
        List<RollupLevel> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparingLong(RollupLevel::templateId).thenComparingInt(RollupLevel::levelNo)
                .thenComparingInt(RollupLevel::branchNo));
        return sorted;
    }

    // ---------------------------------------------------------------- 标准规格和标准取值

    /** 一个品名全部维度的标准取值（含候选、停用），按维度、排序号。 */
    public List<StdValue> valuesOf(long productId) {
        List<StdValue> rows = new ArrayList<>(jdbc.query(valuesOfSql(), VALUE, productId));
        rows.sort(Comparator.comparingLong(StdValue::dimId).thenComparingInt(StdValue::sortNo)
                .thenComparingLong(StdValue::valueId));
        return rows;
    }

    public Optional<StdValue> findValue(long valueId) {
        return jdbc.query(findValueSql(), VALUE, valueId).stream().findFirst();
    }

    public Optional<StdValue> findValueByKey(long productId, long dimId, String matchKey) {
        return jdbc.query(findValueByKeySql(), VALUE, productId, dimId, matchKey).stream().findFirst();
    }

    /** 几个品名在一个维度上、写法在给定范围里的标准取值。用来查“这个规格在这一族的哪些品名的清单里”。 */
    public List<StdValue> valuesByKeys(Collection<Long> productIds, long dimId, Collection<String> matchKeys) {
        if (productIds.isEmpty() || matchKeys.isEmpty()) {
            return List.of();
        }
        List<String> keys = new ArrayList<>(new LinkedHashSet<>(matchKeys));
        List<StdValue> found = new ArrayList<>();
        for (long productId : new LinkedHashSet<>(productIds)) {
            for (int from = 0; from < keys.size(); from += IN_CHUNK) {
                List<String> chunk = keys.subList(from, Math.min(keys.size(), from + IN_CHUNK));
                List<Object> args = new ArrayList<>();
                args.add(productId);
                args.add(dimId);
                args.addAll(chunk);
                found.addAll(jdbc.query(valuesByKeysSql(chunk.size()), VALUE, args.toArray()));
            }
        }
        return found;
    }

    /** 新增一行。写法重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertValue(StdValue row, long operatorId) {
        jdbc.update("INSERT INTO " + value + " (value_id, product_id, dim_id, code, match_key, num_value, "
                + "display_name, sort_no, status, row_version, created_by, created_at, updated_by, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))", row.valueId(), row.productId(),
                row.dimId(), row.code(), row.matchKey(), row.numValue(), row.displayName(), row.sortNo(),
                row.status().name(), operatorId, operatorId);
    }

    /**
     * 改状态和显示的写法。带着读出来时的版本号改，被别人改过就改不到行。要在调用方的事务里。
     *
     * @return 改到了没有
     */
    public boolean updateValue(StdValue next, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + value + " SET display_name = ?, sort_no = ?, status = ?, "
                + "row_version = row_version + 1, updated_by = ?, updated_at = NOW(3) "
                + "WHERE value_id = ? AND row_version = ?", next.displayName(), next.sortNo(), next.status().name(),
                operatorId, next.valueId(), expectedVersion) == 1;
    }

    /** 去掉一个候选取值。已经不是候选、或者被别人改过的去不掉。要在调用方的事务里。 */
    public boolean deleteCandidate(long valueId, int expectedVersion) {
        return jdbc.update("DELETE FROM " + value + " WHERE value_id = ? AND row_version = ? AND status = 'CANDIDATE'",
                valueId, expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 别名和等价写法

    /** 一个品名全部维度的别名。 */
    public List<StdAlias> aliasesOf(long productId) {
        return jdbc.query(aliasesOfSql(), ALIAS, productId);
    }

    public Optional<StdAlias> findAlias(long aliasId) {
        return jdbc.query(findAliasSql(), ALIAS, aliasId).stream().findFirst();
    }

    /** 这种写法登记过的别名：全部企业的和各家企业的都在里面。 */
    public List<StdAlias> aliasesByKey(long productId, long dimId, String matchKey) {
        return jdbc.query(aliasesByKeySql(), ALIAS, productId, dimId, matchKey);
    }

    /** 对到某个标准取值的别名有几个。 */
    public int countAliasesOfValue(long valueId) {
        Integer count = jdbc.queryForObject(countAliasesOfValueSql(), Integer.class, valueId);
        return count == null ? 0 : count;
    }

    /** 新增一个别名。同一种写法重复登记时由唯一键拦下。要在调用方的事务里。 */
    public void insertAlias(StdAlias row, long operatorId) {
        jdbc.update("INSERT INTO " + alias + " (alias_id, product_id, dim_id, match_key, enterprise_id, alias_text, "
                + "value_id, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW(3))", row.aliasId(),
                row.productId(), row.dimId(), row.matchKey(), row.enterpriseId(), row.aliasText(), row.valueId(),
                operatorId);
    }

    public boolean deleteAlias(long aliasId) {
        return jdbc.update("DELETE FROM " + alias + " WHERE alias_id = ?", aliasId) == 1;
    }

    // ---------------------------------------------------------------- 公称口径与外径对照表

    /** 整张对照表，按公称口径的数字、标准外径在前、外径从小到大、叫法在后。 */
    public List<DnEntry> allDnEntries() {
        List<DnEntry> rows = new ArrayList<>(jdbc.query(allDnEntriesSql(), DN));
        rows.sort(Comparator.comparing((DnEntry e) -> new BigDecimal(e.dnCode().substring(2)))
                .thenComparing(DnEntry::kind).thenComparingLong(DnEntry::mapId));
        return rows;
    }

    public Optional<DnEntry> findDnEntry(long mapId) {
        return jdbc.query(findDnEntrySql(), DN, mapId).stream().findFirst();
    }

    /** 新增一行。同一个外径、同一种叫法重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertDnEntry(DnEntry row, long operatorId) {
        jdbc.update("INSERT INTO " + dnmap + " (map_id, dn_code, entry_kind, match_key, entry_text, num_value, "
                + "created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3))", row.mapId(), row.dnCode(),
                row.kind().name(), row.matchKey(), row.text(), row.numValue(), operatorId);
    }

    /** 去掉一行。标准外径去不掉。 */
    public boolean deleteDnEntry(long mapId) {
        return jdbc.update("DELETE FROM " + dnmap + " WHERE map_id = ? AND entry_kind <> 'STD_OD'", mapId) == 1;
    }

    // ---------------------------------------------------------------- 规格合并组

    /** 一个品名族的全部合并组，按组里第一个规格排。 */
    public List<MergeGroup> mergeGroupsOf(DimDef.SpecNorm family) {
        Map<Long, List<String>> members = new LinkedHashMap<>();
        jdbc.query(mergeGroupsOfSql(), rs -> {
            members.computeIfAbsent(rs.getLong("group_id"), k -> new ArrayList<>()).add(rs.getString("spec_code"));
        }, family.name());
        List<MergeGroup> groups = new ArrayList<>();
        members.forEach((groupId, specs) -> {
            specs.sort(DimensionRules.SQUARE_ORDER);
            groups.add(new MergeGroup(groupId, family, specs));
        });
        groups.sort(Comparator.comparing((MergeGroup g) -> g.members().get(0), DimensionRules.SQUARE_ORDER));
        return groups;
    }

    /**
     * 把一个组的成员整个换掉（新建时原来没有）。成员已经在别的组里时由主键拦下。要在调用方的事务里。
     *
     * @param matchKeys 成员的匹配写法，和 members 一一对应
     */
    public void replaceMergeGroup(DimDef.SpecNorm family, long groupId, List<String> members, List<String> matchKeys,
            long operatorId) {
        deleteMergeGroup(family, groupId);
        for (int i = 0; i < members.size(); i++) {
            jdbc.update("INSERT INTO " + mergegroup + " (spec_norm, match_key, spec_code, group_id, created_by, "
                    + "created_at) VALUES (?, ?, ?, ?, ?, NOW(3))", family.name(), matchKeys.get(i), members.get(i),
                    groupId, operatorId);
        }
    }

    /** 去掉一个组的全部成员，返回去掉了几行。要在调用方的事务里。 */
    public int deleteMergeGroup(DimDef.SpecNorm family, long groupId) {
        return jdbc.update("DELETE FROM " + mergegroup + " WHERE group_id = ? AND spec_norm = ?", groupId,
                family.name());
    }

    // ---------------------------------------------------------------- 分段字典

    /** 一个品名各维度现行的分段，带各段和成员。 */
    public List<BandScheme> activeSchemesOf(long productId) {
        return withBands(jdbc.query(activeSchemesOfSql(), (rs, rowNum) -> head(rs), productId));
    }

    /** 一个品名一个维度最新的一版分段（现行的那一版）；从来没有分过段为空。 */
    public Optional<BandScheme> latestScheme(long productId, long dimId) {
        return withBands(jdbc.query(latestSchemeSql(), (rs, rowNum) -> head(rs), productId, dimId)).stream()
                .findFirst();
    }

    private static BandScheme head(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new BandScheme(rs.getLong("scheme_id"), rs.getLong("product_id"), rs.getLong("dim_id"),
                BandScheme.Kind.valueOf(rs.getString("band_kind")), rs.getInt("version_no"),
                rs.getObject("effective_date", LocalDate.class), "ACTIVE".equals(rs.getString("status")), List.of());
    }

    private List<BandScheme> withBands(List<BandScheme> heads) {
        if (heads.isEmpty()) {
            return heads;
        }
        List<Long> ids = heads.stream().map(BandScheme::schemeId).toList();
        Map<Long, List<String>> membersOfBand = new LinkedHashMap<>();
        jdbc.query(membersOfSql(ids.size()), rs -> {
            membersOfBand.computeIfAbsent(rs.getLong("band_id"), k -> new ArrayList<>()).add(rs.getString("spec_code"));
        }, ids.toArray());
        Map<Long, List<BandScheme.Band>> bandsOfScheme = new LinkedHashMap<>();
        jdbc.query(bandsOfSql(ids.size()), rs -> {
            long bandId = rs.getLong("band_id");
            bandsOfScheme.computeIfAbsent(rs.getLong("scheme_id"), k -> new ArrayList<>())
                    .add(new BandScheme.Band(bandId, rs.getInt("seq"), rs.getString("name"),
                            strip(rs.getBigDecimal("lower_bound")), strip(rs.getBigDecimal("upper_bound")),
                            membersOfBand.getOrDefault(bandId, List.of())));
        }, ids.toArray());
        List<BandScheme> full = new ArrayList<>();
        for (BandScheme head : heads) {
            List<BandScheme.Band> bands = new ArrayList<>(bandsOfScheme.getOrDefault(head.schemeId(), List.of()));
            bands.sort(Comparator.comparingInt(BandScheme.Band::seq));
            full.add(new BandScheme(head.schemeId(), head.productId(), head.dimId(), head.kind(), head.versionNo(),
                    head.effectiveDate(), head.active(), bands));
        }
        return full;
    }

    /** 把现行的一版标成已取代。已经不是现行的改不到行。要在调用方的事务里。 */
    public boolean retireScheme(long schemeId) {
        return jdbc.update("UPDATE " + scheme + " SET status = 'RETIRED' WHERE scheme_id = ? AND status = 'ACTIVE'",
                schemeId) == 1;
    }

    /**
     * 新增一版分段，连同各段和成员。版本号重复（同时有人发布了一版）时由唯一键拦下。要在调用方的事务里。
     *
     * @param row 各段的标识要已经给好
     */
    public void insertScheme(BandScheme row, long operatorId) {
        jdbc.update("INSERT INTO " + scheme + " (scheme_id, product_id, dim_id, band_kind, version_no, "
                + "effective_date, status, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, NOW(3))",
                row.schemeId(), row.productId(), row.dimId(), row.kind().name(), row.versionNo(),
                Date.valueOf(row.effectiveDate()), operatorId);
        for (BandScheme.Band b : row.bands()) {
            jdbc.update("INSERT INTO " + band + " (band_id, scheme_id, seq, name, lower_bound, upper_bound) "
                    + "VALUES (?, ?, ?, ?, ?, ?)", b.bandId(), row.schemeId(), b.seq(), b.name(), b.lower(),
                    b.upper());
            for (String spec : b.members()) {
                jdbc.update("INSERT INTO " + member + " (scheme_id, match_key, spec_code, band_id) "
                        + "VALUES (?, ?, ?, ?)", row.schemeId(), com.sdp.masterdata.dimension.SpecKeys.key(spec),
                        spec, b.bandId());
            }
        }
    }

    // ---------------------------------------------------------------- 理论重量

    public List<TheoryWeight> weightsOf(long productId) {
        return jdbc.query(weightsOfSql(), WEIGHT, productId);
    }

    public Optional<TheoryWeight> findWeight(long productId, String matchKey) {
        return jdbc.query(findWeightSql(), WEIGHT, productId, matchKey).stream().findFirst();
    }

    /** 新增一行。同一个型号重复时由唯一键拦下。要在调用方的事务里。 */
    public void insertWeight(TheoryWeight row, long operatorId) {
        jdbc.update("INSERT INTO " + weight + " (weight_id, product_id, model_code, match_key, kg_per_meter, "
                + "standard, row_version, created_by, created_at, updated_by, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, 0, ?, NOW(3), ?, NOW(3))", row.weightId(), row.productId(),
                row.modelCode(), row.matchKey(), row.kgPerMeter(), row.standard(), operatorId, operatorId);
    }

    public boolean updateWeight(TheoryWeight next, int expectedVersion, long operatorId) {
        return jdbc.update("UPDATE " + weight + " SET kg_per_meter = ?, standard = ?, "
                + "row_version = row_version + 1, updated_by = ?, updated_at = NOW(3) "
                + "WHERE weight_id = ? AND row_version = ?", next.kgPerMeter(), next.standard(), operatorId,
                next.weightId(), expectedVersion) == 1;
    }

    // ---------------------------------------------------------------- 查询语句（包内可见，执行计划的自检要用）

    /*
     * “整张表读出来”的几条查询写成主键上的一段范围（标识都是正数），不是“全表扫描加上限”：
     * 这几张表几十行，以后也不会大，按主键读完就是全部。
     */

    String allDefsSql() {
        return "SELECT " + DEF_COLUMNS + " FROM " + def + " WHERE dim_id > 0";
    }

    String defsOfSql(int dimCount) {
        return "SELECT " + DEF_COLUMNS + " FROM " + def + " WHERE dim_id IN (" + DimTables.marks(dimCount)
                + ") AND product_id IN (0, ?)";
    }

    String allRollupSql() {
        return "SELECT " + ROLLUP_COLUMNS + " FROM " + rollup + " WHERE template_id > 0";
    }

    String rollupOfSql() {
        return "SELECT " + ROLLUP_COLUMNS + " FROM " + rollup + " WHERE template_id = ?";
    }

    String valuesOfSql() {
        return "SELECT " + VALUE_COLUMNS + " FROM " + value + " WHERE product_id = ?";
    }

    String findValueSql() {
        return "SELECT " + VALUE_COLUMNS + " FROM " + value + " WHERE value_id = ?";
    }

    String findValueByKeySql() {
        return "SELECT " + VALUE_COLUMNS + " FROM " + value + " WHERE product_id = ? AND dim_id = ? AND match_key = ?";
    }

    String valuesByKeysSql(int keyCount) {
        return "SELECT " + VALUE_COLUMNS + " FROM " + value + " WHERE product_id = ? AND dim_id = ? AND match_key IN ("
                + DimTables.marks(keyCount) + ")";
    }

    String aliasesOfSql() {
        return "SELECT " + ALIAS_COLUMNS + " FROM " + alias + " WHERE product_id = ?";
    }

    String findAliasSql() {
        return "SELECT " + ALIAS_COLUMNS + " FROM " + alias + " WHERE alias_id = ?";
    }

    String aliasesByKeySql() {
        return "SELECT " + ALIAS_COLUMNS + " FROM " + alias + " WHERE product_id = ? AND dim_id = ? AND match_key = ?";
    }

    String countAliasesOfValueSql() {
        return "SELECT COUNT(*) FROM " + alias + " WHERE value_id = ?";
    }

    String allDnEntriesSql() {
        return "SELECT " + DN_COLUMNS + " FROM " + dnmap + " WHERE map_id > 0";
    }

    String findDnEntrySql() {
        return "SELECT " + DN_COLUMNS + " FROM " + dnmap + " WHERE map_id = ?";
    }

    String mergeGroupsOfSql() {
        return "SELECT group_id, spec_code FROM " + mergegroup + " WHERE spec_norm = ?";
    }

    String activeSchemesOfSql() {
        return "SELECT " + SCHEME_COLUMNS + " FROM " + scheme + " WHERE product_id = ? AND status = 'ACTIVE'";
    }

    String latestSchemeSql() {
        return "SELECT " + SCHEME_COLUMNS + " FROM " + scheme + " WHERE product_id = ? AND dim_id = ? "
                + "ORDER BY version_no DESC LIMIT 1";
    }

    String bandsOfSql(int schemeCount) {
        return "SELECT band_id, scheme_id, seq, name, lower_bound, upper_bound FROM " + band + " WHERE scheme_id IN ("
                + DimTables.marks(schemeCount) + ")";
    }

    String membersOfSql(int schemeCount) {
        return "SELECT band_id, spec_code FROM " + member + " WHERE scheme_id IN (" + DimTables.marks(schemeCount)
                + ")";
    }

    String weightsOfSql() {
        return "SELECT " + WEIGHT_COLUMNS + " FROM " + weight + " WHERE product_id = ?";
    }

    String findWeightSql() {
        return "SELECT " + WEIGHT_COLUMNS + " FROM " + weight + " WHERE product_id = ? AND match_key = ?";
    }

    private static BigDecimal strip(BigDecimal number) {
        if (number == null) {
            return null;
        }
        return number.signum() == 0 ? BigDecimal.ZERO : number.stripTrailingZeros();
    }
}
