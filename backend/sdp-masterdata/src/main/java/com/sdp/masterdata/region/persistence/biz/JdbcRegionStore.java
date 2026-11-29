package com.sdp.masterdata.region.persistence.biz;

import com.sdp.masterdata.region.Region;
import com.sdp.masterdata.region.RegionDirectory;
import com.sdp.masterdata.region.RegionLevel;
import com.sdp.masterdata.region.RegionStatus;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 行政区划字典（业务库的 md_region），也是 {@link RegionDirectory} 的实现。
 *
 * <p>字典到县级一共三千多行。按代码、按上级、按层级的查询走主键和索引；
 * 按名称里包含的字查找和同步时读全部这两处是把整张表读一遍，表小、用得少，见 backend/README.md“地区与标准仓库”。
 */
public final class JdbcRegionStore implements RegionDirectory {

    public static final String DEFAULT_REGION = "md_region";

    private static final String COLUMNS = "region_code, name, level, parent_code, status, successor_code";
    /** 一条语句里 IN 最多带多少个值。 */
    private static final int IN_CHUNK = 500;

    private static final RowMapper<Region> MAPPER = (rs, rowNum) -> new Region(rs.getString("region_code"),
            rs.getString("name"), RegionLevel.of(rs.getInt("level")), rs.getString("parent_code"),
            RegionStatus.valueOf(rs.getString("status")), rs.getString("successor_code"));

    private final JdbcTemplate jdbc;
    private final String region;

    public JdbcRegionStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, DEFAULT_REGION);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    public JdbcRegionStore(JdbcTemplate bizJdbcTemplate, String region) {
        this.jdbc = bizJdbcTemplate;
        this.region = Tables.checked(region);
    }

    @Override
    public Optional<Region> find(String regionCode) {
        if (regionCode == null || !regionCode.matches("[0-9]{6}")) {
            return Optional.empty();
        }
        return jdbc.query(findSql(), MAPPER, regionCode).stream().findFirst();
    }

    @Override
    public Map<String, Region> findAll(Collection<String> regionCodes) {
        List<String> codes = new ArrayList<>(new LinkedHashSet<>(regionCodes));
        codes.removeIf(code -> code == null || !code.matches("[0-9]{6}"));
        Map<String, Region> found = new LinkedHashMap<>();
        for (int from = 0; from < codes.size(); from += IN_CHUNK) {
            List<String> chunk = codes.subList(from, Math.min(codes.size(), from + IN_CHUNK));
            jdbc.query(findAllSql(chunk.size()), MAPPER, chunk.toArray())
                    .forEach(row -> found.put(row.code(), row));
        }
        return found;
    }

    @Override
    public List<Region> children(String parentCode) {
        if (parentCode == null || !parentCode.matches("[0-9]{6}")) {
            return List.of();
        }
        return jdbc.query(childrenSql(), MAPPER, parentCode);
    }

    @Override
    public List<Region> upTo(RegionLevel maxLevel) {
        return jdbc.query(upToSql(), MAPPER, maxLevel.code());
    }

    @Override
    public List<Region> search(String keyword, RegionLevel maxLevel, int limit) {
        String text = keyword == null ? "" : keyword.strip();
        if (text.isEmpty()) {
            return List.of();
        }
        String escaped = Tables.escapeLike(text);
        return jdbc.query(searchSql(), MAPPER, maxLevel.code(), "%" + escaped + "%", escaped + "%", limit);
    }

    /** 各层级启用的代码数。 */
    public Map<RegionLevel, Integer> countEnabledByLevel() {
        Map<RegionLevel, Integer> counts = new EnumMap<>(RegionLevel.class);
        for (RegionLevel level : RegionLevel.values()) {
            counts.put(level, 0);
        }
        jdbc.query(countSql(), rs -> {
            counts.put(RegionLevel.of(rs.getInt("level")), rs.getInt("cnt"));
        });
        return counts;
    }

    /** 全部代码，包括停用的。只有同步时比对用：把整张表读一遍。 */
    public Map<String, Region> loadAll() {
        Map<String, Region> all = new LinkedHashMap<>();
        jdbc.query(loadAllSql(), MAPPER).forEach(row -> all.put(row.code(), row));
        return all;
    }

    /** 新增一批代码。要在调用方的事务里。 */
    public void insert(List<Region> rows, long syncId) {
        jdbc.batchUpdate("INSERT INTO " + region + " (region_code, name, level, parent_code, status, successor_code, "
                + "sync_id, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, NOW(3), NOW(3))", rows, IN_CHUNK,
                (ps, row) -> {
                    ps.setString(1, row.code());
                    ps.setString(2, row.name());
                    ps.setInt(3, row.level().code());
                    ps.setString(4, row.parentCode() == null ? "" : row.parentCode());
                    ps.setString(5, row.status().name());
                    ps.setString(6, row.successorCode());
                    ps.setLong(7, syncId);
                });
    }

    /** 按代码改一批已有的代码：名称、上级、状态、并入了哪个代码。代码和层级不改。要在调用方的事务里。 */
    public void update(List<Region> rows, long syncId) {
        jdbc.batchUpdate("UPDATE " + region + " SET name = ?, parent_code = ?, status = ?, successor_code = ?, "
                + "sync_id = ?, updated_at = NOW(3) WHERE region_code = ?", rows, IN_CHUNK, (ps, row) -> {
                    ps.setString(1, row.name());
                    ps.setString(2, row.parentCode() == null ? "" : row.parentCode());
                    ps.setString(3, row.status().name());
                    ps.setString(4, row.successorCode());
                    ps.setLong(5, syncId);
                    ps.setString(6, row.code());
                });
    }

    // ---------------------------------------------------------------- 查询用的语句，执行计划的自检也用

    String findSql() {
        return "SELECT " + COLUMNS + " FROM " + region + " WHERE region_code = ?";
    }

    String findAllSql(int count) {
        return "SELECT " + COLUMNS + " FROM " + region + " WHERE region_code IN (" + Tables.marks(count) + ")";
    }

    String childrenSql() {
        return "SELECT " + COLUMNS + " FROM " + region + " WHERE parent_code = ? ORDER BY region_code";
    }

    String upToSql() {
        // 取省级和地级时是三千多行里的三百多行，优化器按代价算宁可扫全表；指明用层级的索引
        return "SELECT /*+ USE_INDEX(" + region + ", idx_md_region_level) */ " + COLUMNS + " FROM " + region
                + " WHERE level >= 1 AND level <= ? ORDER BY region_code";
    }

    String searchSql() {
        return "SELECT " + COLUMNS + " FROM " + region + " WHERE level <= ? AND (name LIKE ? OR region_code LIKE ?) "
                + "ORDER BY region_code LIMIT ?";
    }

    String countSql() {
        return "SELECT level, COUNT(*) AS cnt FROM " + region
                + " WHERE level IN (1, 2, 3) AND status = 'ENABLED' GROUP BY level";
    }

    String loadAllSql() {
        return "SELECT " + COLUMNS + " FROM " + region + " WHERE region_code >= '000000'";
    }
}
