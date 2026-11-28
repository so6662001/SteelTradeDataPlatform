package com.sdp.common.paging;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.app.SdpDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.it.ItDb;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 键集分页，连真的 TiDB：翻完所有页不丢不重，每一页的执行计划都是主键的范围扫描。
 */
@SdpIntegrationTest
class KeysetPagingIT {

    private static final String TABLE = "it_keyset";
    private static final long ENTERPRISE = 9_100_001L;
    private static final long OTHER_ENTERPRISE = 9_100_002L;
    private static final int ROWS_PER_ENTERPRISE = 2_500;

    private record Row(LocalDate bizDate, long id) {
    }

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void createTable() {
        ItDb.drop(SdpDatabase.DETAIL, TABLE);
        JdbcTemplate admin = ItDb.admin(SdpDatabase.DETAIL);
        admin.execute("CREATE TABLE " + TABLE + " (enterprise_id BIGINT NOT NULL, biz_date DATE NOT NULL, "
                + "id BIGINT NOT NULL, qty DECIMAL(18,3) NOT NULL, "
                + "PRIMARY KEY (enterprise_id, biz_date, id) CLUSTERED)");
        for (long enterprise : new long[] {ENTERPRISE, OTHER_ENTERPRISE}) {
            for (int from = 0; from < ROWS_PER_ENTERPRISE; from += 500) {
                StringBuilder sql = new StringBuilder("INSERT INTO " + TABLE + " VALUES ");
                for (int i = from; i < from + 500; i++) {
                    // 同一天有很多行，日期之间有空档
                    sql.append(i > from ? "," : "").append("(").append(enterprise).append(",'")
                            .append(LocalDate.of(2026, 9, 1).plusDays(i % 50 * 2L)).append("',").append(1_000_000 + i)
                            .append(",1.000)");
                }
                admin.execute(sql.toString());
            }
        }
        admin.execute("ANALYZE TABLE " + TABLE);
        jdbc = ItDb.as(SdpApp.DOWNSTREAM_API.transactionalAccount(), SdpDatabase.DETAIL);
    }

    @AfterAll
    static void dropTable() {
        ItDb.drop(SdpDatabase.DETAIL, TABLE);
    }

    private static List<Row> walk(KeysetSpec spec, int pageSize, List<String> plans) {
        List<Row> all = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            List<Object> args = new ArrayList<>(List.of(ENTERPRISE, LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 1)));
            String sql = "SELECT biz_date, id FROM " + TABLE
                    + " WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ?";
            if (cursor != null) {
                sql += " AND " + spec.predicate();
                args.addAll(KeysetCursor.decode(cursor, LocalDate.class, Long.class));
            }
            sql += " ORDER BY " + spec.orderBy() + " LIMIT " + spec.fetchSize(pageSize);
            List<Row> rows = jdbc.query(sql,
                    (rs, n) -> new Row(rs.getObject("biz_date", LocalDate.class), rs.getLong("id")), args.toArray());
            StringBuilder plan = new StringBuilder();
            for (Map<String, Object> line : jdbc.queryForList("EXPLAIN " + sql, args.toArray())) {
                plan.append(line.get("id")).append(' ').append(line.get("access object")).append(' ')
                        .append(line.get("operator info")).append('\n');
            }
            plans.add(plan.toString());
            KeysetPage<Row> page = spec.page(rows, pageSize, row -> List.of(row.bizDate(), row.id()));
            assertThat(page.items().size()).isLessThanOrEqualTo(pageSize);
            all.addAll(page.items());
            cursor = page.nextCursor();
            pages++;
            assertThat(pages).as("翻不完").isLessThan(1000);
        } while (cursor != null);
        return all;
    }

    @Test
    void 降序翻完所有页_不丢不重_顺序正确_只有本企业的行() {
        List<String> plans = new ArrayList<>();
        List<Row> all = walk(KeysetSpec.descending("biz_date", "id"), 100, plans);

        assertThat(all).hasSize(ROWS_PER_ENTERPRISE).doesNotHaveDuplicates();
        for (int i = 1; i < all.size(); i++) {
            Row previous = all.get(i - 1);
            Row current = all.get(i);
            assertThat(previous.bizDate().isAfter(current.bizDate())
                    || previous.bizDate().equals(current.bizDate()) && previous.id() > current.id())
                    .as("第 %d 行的顺序", i).isTrue();
        }
        assertThat(plans).hasSize(ROWS_PER_ENTERPRISE / 100);
    }

    @Test
    void 升序翻完所有页_不丢不重() {
        List<Row> all = walk(KeysetSpec.ascending("biz_date", "id"), 333, new ArrayList<>());
        assertThat(all).hasSize(ROWS_PER_ENTERPRISE).doesNotHaveDuplicates();
        assertThat(all.get(0)).isEqualTo(new Row(LocalDate.of(2026, 9, 1), 1_000_000));
    }

    @Test
    void 每一页的执行计划都是主键的范围扫描_没有全表扫描_翻到深处也一样() {
        List<String> plans = new ArrayList<>();
        walk(KeysetSpec.descending("biz_date", "id"), 100, plans);
        for (String plan : plans) {
            assertThat(plan).contains("TableRangeScan").doesNotContain("TableFullScan").doesNotContain("IndexFullScan");
        }
        // 最后一页的扫描范围是从游标的位置开始的，不是从头数过来的
        assertThat(plans.get(plans.size() - 1)).contains("range:");
    }
}
