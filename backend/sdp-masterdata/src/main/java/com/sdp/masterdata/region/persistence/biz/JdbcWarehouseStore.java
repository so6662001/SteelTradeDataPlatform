package com.sdp.masterdata.region.persistence.biz;

import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.Warehouse;
import com.sdp.masterdata.region.WarehouseAlias;
import com.sdp.masterdata.region.WarehouseDuplicates;
import com.sdp.masterdata.region.WarehouseStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 标准仓库和它的匹配词表（业务库的 md_warehouse、md_warehouse_alias）。
 *
 * <p>全国几千个仓库、一两万个词。按标识、编码、地区、归一以后的词的查询都走主键和索引；
 * 按名称里包含的字找仓库、概况的计数这两处是把词表的一个索引或者整张表读一遍，见 backend/README.md“地区与标准仓库”。
 */
public class JdbcWarehouseStore {

    public static final String DEFAULT_WAREHOUSE = "md_warehouse";
    public static final String DEFAULT_ALIAS = "md_warehouse_alias";

    private static final String COLUMNS = "warehouse_id, warehouse_code, name, province_code, city_code, "
            + "district_code, address, status, dup_of_id, merged_into_id, updated_at";
    private static final String ALIAS_COLUMNS = "alias_id, warehouse_id, city_code, alias, alias_norm, kind, source";
    private static final int IN_CHUNK = 500;

    private static final RowMapper<Warehouse> MAPPER = (rs, rowNum) -> new Warehouse(rs.getLong("warehouse_id"),
            rs.getString("warehouse_code"), rs.getString("name"), rs.getString("province_code"),
            rs.getString("city_code"), rs.getString("district_code"), rs.getString("address"),
            WarehouseStatus.valueOf(rs.getString("status")), nullableLong(rs, "dup_of_id"),
            nullableLong(rs, "merged_into_id"), rs.getObject("updated_at", LocalDateTime.class));

    private static final RowMapper<WarehouseAlias> ALIAS_MAPPER = (rs, rowNum) -> new WarehouseAlias(
            rs.getLong("alias_id"), rs.getLong("warehouse_id"), rs.getString("city_code"), rs.getString("alias"),
            rs.getString("alias_norm"), WarehouseAlias.Kind.valueOf(rs.getString("kind")),
            WarehouseAlias.Source.valueOf(rs.getString("source")));

    /** 按地区筛选仓库时用哪一列。列名是写死的，不来自请求。 */
    public enum Scope {
        PROVINCE("province_code", "idx_md_warehouse_province"),
        CITY("city_code", "idx_md_warehouse_city"),
        DISTRICT("district_code", "idx_md_warehouse_district");

        private final String column;
        /** 这一级地区的列表用的索引：地区代码、仓库编码，后面带着状态和疑似重复的标记。 */
        private final String index;

        Scope(String column, String index) {
            this.column = column;
            this.index = index;
        }

        public static Scope of(RegionLevel level) {
            return values()[level.ordinal()];
        }
    }

    /**
     * 列表的筛选条件。
     *
     * @param scope         按哪一级地区筛选；不按地区时为 null
     * @param regionCode    地区的代码
     * @param status        只看这个状态的；为 null 时看启用和停用的，不含已合并的
     * @param suspectedOnly 只看疑似重复的
     * @param ids           只在这些仓库里筛选（关键字先找出来的候选）；为 null 表示没有用关键字
     */
    public record Filter(Scope scope, String regionCode, WarehouseStatus status, boolean suspectedOnly,
                         List<Long> ids) {
    }

    /**
     * 概况的计数。
     *
     * @param byStatus  各状态的仓库数
     * @param suspected 启用的仓库里疑似重复的个数
     */
    public record Counts(Map<WarehouseStatus, Integer> byStatus, int suspected) {
    }

    /** 不分地区的列表用的索引：仓库编码，后面带着状态和疑似重复的标记。 */
    private static final String LIST_INDEX = "idx_md_warehouse_list";

    private final JdbcTemplate jdbc;
    private final String warehouse;
    private final String alias;

    public JdbcWarehouseStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_WAREHOUSE, DEFAULT_ALIAS);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcWarehouseStore(JdbcTemplate bizJdbcTemplate, String warehouse, String alias) {
        this.jdbc = bizJdbcTemplate;
        this.warehouse = Tables.checked(warehouse);
        this.alias = Tables.checked(alias);
    }

    // ---------------------------------------------------------------- 仓库：读

    public Optional<Warehouse> find(long warehouseId) {
        return jdbc.query(findSql(), MAPPER, warehouseId).stream().findFirst();
    }

    /** 一次取多个，返回“标识到仓库”；不存在的不在结果里。 */
    public Map<Long, Warehouse> findAll(Collection<Long> warehouseIds) {
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(warehouseIds));
        Map<Long, Warehouse> found = new LinkedHashMap<>();
        for (int from = 0; from < ids.size(); from += IN_CHUNK) {
            List<Long> chunk = ids.subList(from, Math.min(ids.size(), from + IN_CHUNK));
            jdbc.query(findAllSql(chunk.size()), MAPPER, chunk.toArray())
                    .forEach(row -> found.put(row.warehouseId(), row));
        }
        return found;
    }

    /**
     * 列表的一页，按仓库编码升序。
     *
     * @param afterCode 从这个编码之后开始取；第一页给空串
     * @param limit     最多取多少行
     */
    public List<Warehouse> page(Filter filter, String afterCode, int limit) {
        if (filter.ids() != null && filter.ids().isEmpty()) {
            return List.of();
        }
        List<Object> args = new ArrayList<>();
        return jdbc.query(pageSql(filter, afterCode, limit, args), MAPPER, args.toArray());
    }

    /**
     * 按关键字找仓库的候选：归一以后的名称或别名里包含这段文字的，加上编码以这段文字开头的。
     *
     * @param normKeyword 归一以后的关键字
     * @param codePrefix  当作编码开头的文字（大写）
     * @param limit       最多取多少个候选
     */
    public List<Long> idsByKeyword(String normKeyword, String codePrefix, int limit) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        if (!normKeyword.isEmpty()) {
            ids.addAll(jdbc.queryForList(keywordSql(), Long.class, "%" + Tables.escapeLike(normKeyword) + "%",
                    limit));
        }
        if (!codePrefix.isEmpty() && ids.size() < limit) {
            ids.addAll(jdbc.queryForList(codePrefixSql(), Long.class, Tables.escapeLike(codePrefix) + "%",
                    limit - ids.size()));
        }
        return new ArrayList<>(ids);
    }

    /** 一个地级市里启用的仓库的地址，判断疑似重复用。 */
    public List<WarehouseDuplicates.Candidate> enabledAddresses(String cityCode) {
        return jdbc.query(enabledAddressesSql(),
                (rs, rowNum) -> new WarehouseDuplicates.Candidate(rs.getLong("warehouse_id"),
                        rs.getString("address_norm")), cityCode);
    }

    /** 各状态的仓库数，以及启用的仓库里疑似重复的个数。把整张表读一遍。 */
    public Counts counts() {
        Map<WarehouseStatus, Integer> byStatus = new EnumMap<>(WarehouseStatus.class);
        for (WarehouseStatus status : WarehouseStatus.values()) {
            byStatus.put(status, 0);
        }
        int[] suspected = {0};
        jdbc.query(countsSql(), rs -> {
            WarehouseStatus status = WarehouseStatus.valueOf(rs.getString("status"));
            byStatus.put(status, rs.getInt("cnt"));
            if (status == WarehouseStatus.ENABLED) {
                suspected[0] = rs.getInt("dup");
            }
        });
        return new Counts(byStatus, suspected[0]);
    }

    /** 别名的个数，不含标准名称。把词表的一个索引读一遍。 */
    public int aliasCount() {
        Integer count = jdbc.queryForObject(aliasCountSql(), Integer.class);
        return count == null ? 0 : count;
    }

    /** 几个地区里各有多少个标准仓库（启用和停用的，不含已合并的）。没有仓库的地区不在结果里。 */
    public Map<String, Integer> countByRegion(Scope scope, Collection<String> regionCodes) {
        List<String> codes = new ArrayList<>(new LinkedHashSet<>(regionCodes));
        Map<String, Integer> counts = new HashMap<>();
        for (int from = 0; from < codes.size(); from += IN_CHUNK) {
            List<String> chunk = codes.subList(from, Math.min(codes.size(), from + IN_CHUNK));
            jdbc.query(countByRegionSql(scope, chunk.size()), rs -> {
                counts.put(rs.getString("code"), rs.getInt("cnt"));
            }, chunk.toArray());
        }
        return counts;
    }

    // ---------------------------------------------------------------- 仓库：写（都要在调用方的事务里）

    /** 一个地级市里下一个可用的序号。两个人同时新增会拿到同一个，后写的撞唯一键，调用方重试。 */
    public int nextCitySeq(String cityCode) {
        Integer max = jdbc.queryForObject("SELECT MAX(city_seq) FROM " + warehouse + " WHERE city_code = ?",
                Integer.class, cityCode);
        return max == null ? 1 : max + 1;
    }

    /** 新增。编码或者市内序号撞了唯一键时抛 DuplicateKeyException。 */
    public void insert(Warehouse row, int citySeq, String addressNorm, long operatorId) {
        jdbc.update("INSERT INTO " + warehouse + " (warehouse_id, warehouse_code, name, province_code, city_code, "
                + "district_code, city_seq, address, address_norm, status, dup_of_id, merged_into_id, created_by, "
                + "created_at, updated_by, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, NOW(3), ?, NOW(3))",
                row.warehouseId(), row.warehouseCode(), row.name(), row.provinceCode(), row.cityCode(),
                row.districtCode(), citySeq, row.address(), addressNorm, row.status().name(), row.dupOfId(),
                operatorId, operatorId);
    }

    /**
     * 改名称、地址、状态。只有仓库现在还是 expected 这个状态时才改。
     *
     * @return 改到了几行：0 表示状态已经被别人改了
     */
    public int update(long warehouseId, WarehouseStatus expected, String name, String address, String addressNorm,
            WarehouseStatus status, long operatorId) {
        return jdbc.update("UPDATE " + warehouse + " SET name = ?, address = ?, address_norm = ?, status = ?, "
                + "updated_by = ?, updated_at = NOW(3) WHERE warehouse_id = ? AND status = ?",
                name, address, addressNorm, status.name(), operatorId, warehouseId, expected.name());
    }

    /** 标上或者去掉“疑似和哪个仓库重复”。 */
    public void setDupOf(long warehouseId, Long dupOfId) {
        jdbc.update("UPDATE " + warehouse + " SET dup_of_id = ? WHERE warehouse_id = ?", dupOfId, warehouseId);
    }

    /** 同市里疑似和某个仓库重复的那些，把标记去掉（那个仓库停用、合并了，或者地址改了）。 */
    public void clearDupOf(String cityCode, long dupOfId) {
        jdbc.update("UPDATE " + warehouse + " SET dup_of_id = NULL WHERE city_code = ? AND dup_of_id = ?", cityCode,
                dupOfId);
    }

    /**
     * 标成已合并。只有仓库现在是启用或停用时才改。
     *
     * @return 改到了几行：0 表示它已经被合并过了
     */
    public int markMerged(long warehouseId, long targetId, long operatorId) {
        return jdbc.update("UPDATE " + warehouse + " SET status = 'MERGED', merged_into_id = ?, dup_of_id = NULL, "
                + "updated_by = ?, updated_at = NOW(3) WHERE warehouse_id = ? AND status IN ('ENABLED', 'DISABLED')",
                targetId, operatorId, warehouseId);
    }

    /**
     * 合并的目标：确认它现在还是启用的，并且记下这次变更。
     *
     * @return 改到了几行：0 表示目标已经不是启用的了
     */
    public int touchEnabled(long warehouseId, long operatorId) {
        return jdbc.update("UPDATE " + warehouse + " SET updated_by = ?, updated_at = NOW(3) "
                + "WHERE warehouse_id = ? AND status = 'ENABLED'", operatorId, warehouseId);
    }

    /** 以前合并到 from 的仓库，改成指向 to：合并关系始终只有一层。 */
    public void repointMerged(String cityCode, long from, long to) {
        jdbc.update("UPDATE " + warehouse + " SET merged_into_id = ? WHERE city_code = ? AND merged_into_id = ?", to,
                cityCode, from);
    }

    // ---------------------------------------------------------------- 词表

    /** 几个仓库的全部词（标准名称和别名），按仓库、再按加进来的先后。 */
    public List<WarehouseAlias> aliasesOf(Collection<Long> warehouseIds) {
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(warehouseIds));
        List<WarehouseAlias> found = new ArrayList<>();
        for (int from = 0; from < ids.size(); from += IN_CHUNK) {
            List<Long> chunk = ids.subList(from, Math.min(ids.size(), from + IN_CHUNK));
            found.addAll(jdbc.query(aliasesOfSql(chunk.size()), ALIAS_MAPPER, chunk.toArray()));
        }
        return found;
    }

    /** 一个地级市里，这些归一以后的词现在各指向谁。查重用。 */
    public List<WarehouseAlias> findInCity(String cityCode, Collection<String> norms) {
        List<String> words = new ArrayList<>(new LinkedHashSet<>(norms));
        List<WarehouseAlias> found = new ArrayList<>();
        for (int from = 0; from < words.size(); from += IN_CHUNK) {
            List<String> chunk = words.subList(from, Math.min(words.size(), from + IN_CHUNK));
            List<Object> args = new ArrayList<>();
            args.add(cityCode);
            args.addAll(chunk);
            found.addAll(jdbc.query(findInCitySql(chunk.size()), ALIAS_MAPPER, args.toArray()));
        }
        return found;
    }

    /**
     * 归一以后正好是这个词的条目。
     *
     * @param cityCode 只在这个地级市里找；为 null 时全国找
     */
    public List<WarehouseAlias> match(String norm, String cityCode) {
        if (cityCode == null) {
            return jdbc.query(matchSql(false), ALIAS_MAPPER, norm);
        }
        return jdbc.query(matchSql(true), ALIAS_MAPPER, cityCode, norm);
    }

    /** 加一批词。同市里归一以后的词已经有了时抛 DuplicateKeyException。 */
    public void insertAliases(List<WarehouseAlias> rows, long operatorId) {
        jdbc.batchUpdate("INSERT INTO " + alias + " (alias_id, warehouse_id, city_code, alias, alias_norm, kind, "
                + "source, created_by, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW(3))", rows, IN_CHUNK,
                (ps, row) -> {
                    ps.setLong(1, row.aliasId());
                    ps.setLong(2, row.warehouseId());
                    ps.setString(3, row.cityCode());
                    ps.setString(4, row.alias());
                    ps.setString(5, row.aliasNorm());
                    ps.setString(6, row.kind().name());
                    ps.setString(7, row.source().name());
                    ps.setLong(8, operatorId);
                });
    }

    /** 改一个词的原样、是标准名称还是别名、来历。归一以后的词不变。 */
    public void updateAlias(WarehouseAlias row) {
        jdbc.update("UPDATE " + alias + " SET alias = ?, kind = ?, source = ? WHERE alias_id = ?", row.alias(),
                row.kind().name(), row.source().name(), row.aliasId());
    }

    public void deleteAliases(Collection<Long> aliasIds) {
        List<Long> ids = new ArrayList<>(aliasIds);
        for (int from = 0; from < ids.size(); from += IN_CHUNK) {
            List<Long> chunk = ids.subList(from, Math.min(ids.size(), from + IN_CHUNK));
            jdbc.update("DELETE FROM " + alias + " WHERE alias_id IN (" + Tables.marks(chunk.size()) + ")",
                    chunk.toArray());
        }
    }

    /**
     * 合并：一个仓库的全部词（标准名称和别名）改指另一个仓库，都算成合并迁入的别名。
     * 只允许同市合并，所以不会撞“同市里一个词只有一行”的唯一键。
     *
     * @return 迁了多少个词
     */
    public int moveAliases(long from, long to) {
        return jdbc.update("UPDATE " + alias + " SET warehouse_id = ?, kind = 'ALIAS', source = 'MERGE' "
                + "WHERE warehouse_id = ?", to, from);
    }

    // ---------------------------------------------------------------- 查询用的语句，执行计划的自检也用

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + warehouse + " WHERE warehouse_id = ?";
    }

    String findAllSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + warehouse + " WHERE warehouse_id IN (" + Tables.marks(count) + ")";
    }

    String pageSql(Filter filter, String afterCode, int limit, List<Object> args) {
        // 表只有几千行，优化器按代价算常常宁可扫全表；这里指明用哪个索引，计划不随统计信息变。
        // 按关键字的候选是按主键取的，不用指明
        String index = filter.ids() != null ? null : filter.scope() == null ? LIST_INDEX : filter.scope().index;
        StringBuilder sql = new StringBuilder("SELECT " + hint(index) + COLUMNS + " FROM " + warehouse + " WHERE ");
        if (filter.scope() != null) {
            sql.append(filter.scope().column).append(" = ? AND ");
            args.add(filter.regionCode());
        }
        sql.append("warehouse_code > ?");
        args.add(afterCode);
        if (filter.status() != null) {
            sql.append(" AND status = ?");
            args.add(filter.status().name());
        } else {
            sql.append(" AND status IN ('ENABLED', 'DISABLED')");
        }
        if (filter.suspectedOnly()) {
            sql.append(" AND dup_of_id IS NOT NULL");
        }
        if (filter.ids() != null) {
            sql.append(" AND warehouse_id IN (").append(Tables.marks(filter.ids().size())).append(")");
            args.addAll(filter.ids());
        }
        sql.append(" ORDER BY warehouse_code LIMIT ").append(limit);
        return sql.toString();
    }

    String keywordSql() {
        return "SELECT DISTINCT warehouse_id FROM " + alias + " WHERE alias_norm LIKE ? LIMIT ?";
    }

    String codePrefixSql() {
        return "SELECT warehouse_id FROM " + warehouse + " WHERE warehouse_code LIKE ? LIMIT ?";
    }

    String enabledAddressesSql() {
        return "SELECT " + hint(Scope.CITY.index) + "warehouse_id, address_norm FROM " + warehouse
                + " WHERE city_code = ? AND status = 'ENABLED'";
    }

    String countsSql() {
        return "SELECT status, COUNT(*) AS cnt, COUNT(dup_of_id) AS dup FROM " + warehouse + " GROUP BY status";
    }

    String aliasCountSql() {
        return "SELECT COUNT(*) FROM " + alias + " WHERE kind = 'ALIAS'";
    }

    String countByRegionSql(Scope scope, int count) {
        return "SELECT " + hint(scope.index) + scope.column + " AS code, COUNT(*) AS cnt FROM " + warehouse
                + " WHERE " + scope.column
                + " IN (" + Tables.marks(count) + ") AND status IN ('ENABLED', 'DISABLED') GROUP BY " + scope.column;
    }

    String aliasesOfSql(int count) {
        return "SELECT " + ALIAS_COLUMNS + " FROM " + alias + " WHERE warehouse_id IN (" + Tables.marks(count)
                + ") ORDER BY warehouse_id, alias_id";
    }

    String findInCitySql(int count) {
        return "SELECT " + ALIAS_COLUMNS + " FROM " + alias + " WHERE city_code = ? AND alias_norm IN ("
                + Tables.marks(count) + ")";
    }

    String matchSql(boolean inCity) {
        return "SELECT " + ALIAS_COLUMNS + " FROM " + alias + " WHERE "
                + (inCity ? "city_code = ? AND alias_norm = ?" : "alias_norm = ?");
    }

    /** 指明用哪个索引的提示；index 为 null 时不提示。 */
    private String hint(String index) {
        return index == null ? "" : "/*+ USE_INDEX(" + warehouse + ", " + index + ") */ ";
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
