package com.sdp.app.biz.notify;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpDatabase;
import com.sdp.notify.NotifyTables;
import com.sdp.testsupport.env.SdpTestEnv;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * 应用级测试用的一套通知临时表（it_notify_ 开头），照正式的迁移脚本建。测试环境是几条开发线共用的，
 * 测试不往正式的通知表里写。表由迁移账号建和删；被测的应用仍然用它自己的账号读写。
 */
final class NotifyItTables {

    private static final SdpTestEnv ENV = SdpTestEnv.get();

    private NotifyItTables() {
    }

    /** 迁移账号连业务库：建表、删表、读回来核对。 */
    static JdbcTemplate admin() {
        ENV.requireUp();
        String account = ENV.tidbAdminAccount();
        return new JdbcTemplate(new DriverManagerDataSource(ENV.tidbUrl(SdpDatabase.BIZ), account,
                ENV.tidbPassword(account)));
    }

    static NotifyTables create(String tag) {
        NotifyTables standard = NotifyTables.standard();
        NotifyTables tables = NotifyTables.forTest(tag);
        Map<String, String[]> scripts = new LinkedHashMap<>();
        scripts.put("V20__notify_template.sql", new String[] {standard.template(), tables.template()});
        scripts.put("V21__notify_outbox.sql", new String[] {standard.outbox(), tables.outbox()});
        scripts.put("V22__notify_event.sql", new String[] {standard.event(), tables.event()});
        scripts.put("V23__notify_delivery.sql", new String[] {standard.delivery(), tables.delivery()});
        scripts.put("V24__notify_delivery_attempt.sql", new String[] {standard.attempt(), tables.attempt()});
        scripts.put("V25__notify_send_queue.sql", new String[] {standard.sendQueue(), tables.sendQueue()});
        scripts.put("V26__notify_inbox.sql", new String[] {standard.inbox(), tables.inbox()});
        scripts.forEach((script, names) -> createLike(script, names[0], names[1]));
        return tables;
    }

    static void drop(NotifyTables tables) {
        JdbcTemplate admin = admin();
        for (String table : new String[] {tables.template(), tables.outbox(), tables.event(), tables.delivery(),
                tables.attempt(), tables.sendQueue(), tables.inbox()}) {
            admin.execute("DROP TABLE IF EXISTS " + SdpTestEnv.requireItName(table));
        }
    }

    private static void createLike(String script, String table, String itTable) {
        SdpTestEnv.requireItName(itTable);
        String ddl;
        try {
            ddl = Files.readString(ENV.repoRoot().resolve("deploy/migration/tidb/biz/" + script),
                    StandardCharsets.UTF_8).replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll(";$", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String head = "CREATE TABLE " + table + " (";
        assertThat(ddl).as(script + " 应当只有一条建表语句").contains(head).doesNotContain(";");
        JdbcTemplate admin = admin();
        admin.execute("DROP TABLE IF EXISTS " + itTable);
        admin.execute(ddl.replace(head, "CREATE TABLE " + itTable + " ("));
        if (!ddl.contains("PARTITION BY")) {
            return;
        }
        // 迁移脚本只带第一个月的分区，后面的由分区维护任务提前建；临时表自己补到下下个月
        YearMonth last = YearMonth.now(ZoneId.of("Asia/Shanghai")).plusMonths(2);
        for (YearMonth month = YearMonth.of(2026, 12); !month.isAfter(last); month = month.plusMonths(1)) {
            admin.execute(String.format("ALTER TABLE %s ADD PARTITION (PARTITION p%04d%02d VALUES LESS THAN ('%s'))",
                    itTable, month.getYear(), month.getMonthValue(), month.plusMonths(1).atDay(1)));
        }
    }
}
