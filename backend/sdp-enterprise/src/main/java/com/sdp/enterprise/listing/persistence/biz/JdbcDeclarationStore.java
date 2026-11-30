package com.sdp.enterprise.listing.persistence.biz;

import com.sdp.enterprise.admission.DeclaredCategory;
import com.sdp.enterprise.listing.CategoryDeclaration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 经营大类申报的存取（DN-129）。不是大表，都按企业标识走主键。
 */
public class JdbcDeclarationStore {

    public static final String DEFAULT_DECLARATION = "listing_category_declaration";

    /** 一次按标识取的企业数上限。 */
    public static final int MAX_IDS = JdbcListingStore.MAX_IDS;

    static final String COLUMNS = "enterprise_id, category_code, version, is_main, effective_from, effective_to";

    static final RowMapper<CategoryDeclaration> MAPPER = (rs, rowNum) -> new CategoryDeclaration(
            rs.getLong("enterprise_id"), rs.getString("category_code"), rs.getInt("version"),
            rs.getInt("is_main") == 1, rs.getObject("effective_from", LocalDateTime.class),
            rs.getObject("effective_to", LocalDateTime.class));

    private final JdbcTemplate jdbc;
    private final String declaration;

    public JdbcDeclarationStore(JdbcTemplate bizJdbcTemplate) {
        this(bizJdbcTemplate, ListingTables.DEFAULT);
    }

    public JdbcDeclarationStore(JdbcTemplate bizJdbcTemplate, ListingTables tables) {
        this.jdbc = bizJdbcTemplate;
        this.declaration = tables.declaration();
    }

    /** 一家企业在 at 这一刻算申报了的行（同一个大类可能有新旧两行，由调用方按版本取新的）。 */
    public List<CategoryDeclaration> effectiveAt(long enterpriseId, LocalDateTime at) {
        return jdbc.query(effectiveSql(), MAPPER, enterpriseId, at, at);
    }

    /** 一批企业在 at 这一刻算申报了的行。最多 {@link #MAX_IDS} 家。 */
    public List<CategoryDeclaration> effectiveAt(Collection<Long> enterpriseIds, LocalDateTime at) {
        if (enterpriseIds.isEmpty()) {
            return List.of();
        }
        JdbcListingStore.requireWithinLimit(enterpriseIds.size(), MAX_IDS);
        List<Object> args = new ArrayList<>(enterpriseIds);
        args.add(at);
        args.add(at);
        return jdbc.query("SELECT " + COLUMNS + " FROM " + declaration + " WHERE enterprise_id IN ("
                + JdbcListingStore.marks(enterpriseIds.size()) + ") AND effective_from <= ?"
                + " AND (effective_to IS NULL OR effective_to > ?) ORDER BY enterprise_id, category_code, version",
                MAPPER, args.toArray());
    }

    /**
     * 新的一版画像在 at 这一刻生效：新一版里的大类各写一行；以前的行里，新一版也有的大类在这一刻结束（由新行接上），
     * 新一版没有的大类到 retireAt 才结束（已经定了更早结束时间的不动）。要在事务里调用。
     *
     * @param retireAt 去掉的大类到什么时候止：下一个数据池调整周期的起始时刻
     */
    public void applyVersion(long enterpriseId, int version, List<DeclaredCategory> categories, LocalDateTime at,
            LocalDateTime retireAt, LocalDateTime now) {
        List<String> codes = categories.stream().map(DeclaredCategory::categoryCode).toList();
        String marks = JdbcListingStore.marks(codes.size());

        List<Object> closeArgs = new ArrayList<>(List.of(at, now, enterpriseId));
        closeArgs.addAll(codes);
        closeArgs.add(version);
        closeArgs.add(at);
        jdbc.update("UPDATE " + declaration + " SET effective_to = ?, updated_at = ? WHERE enterprise_id = ?"
                + " AND category_code IN (" + marks + ") AND version < ?"
                + " AND (effective_to IS NULL OR effective_to > ?)", closeArgs.toArray());

        List<Object> retireArgs = new ArrayList<>(List.of(retireAt, now, enterpriseId));
        retireArgs.addAll(codes);
        retireArgs.add(version);
        jdbc.update("UPDATE " + declaration + " SET effective_to = ?, updated_at = ? WHERE enterprise_id = ?"
                + " AND category_code NOT IN (" + marks + ") AND version < ? AND effective_to IS NULL",
                retireArgs.toArray());

        List<Object> insertArgs = new ArrayList<>();
        for (DeclaredCategory category : categories) {
            insertArgs.addAll(List.of(enterpriseId, category.categoryCode(), version, category.main() ? 1 : 0, at,
                    now, now));
        }
        jdbc.update("INSERT INTO " + declaration
                + " (enterprise_id, category_code, version, is_main, effective_from, created_at, updated_at) VALUES "
                + "(?, ?, ?, ?, ?, ?, ?), ".repeat(categories.size() - 1) + "(?, ?, ?, ?, ?, ?, ?)",
                insertArgs.toArray());
    }

    String effectiveSql() {
        return "SELECT " + COLUMNS + " FROM " + declaration + " WHERE enterprise_id = ? AND effective_from <= ?"
                + " AND (effective_to IS NULL OR effective_to > ?) ORDER BY category_code, version";
    }
}
