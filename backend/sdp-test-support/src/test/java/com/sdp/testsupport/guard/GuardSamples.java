package com.sdp.testsupport.guard;

import java.util.List;

/** 守卫测试的例子里共用的表：一张按月分区的大表、一张不分区的大表、一张业务库的小表、一张审计表。 */
final class GuardSamples {

    static final String SALES_LINE = """
            CREATE TABLE sales_line (
                enterprise_id BIGINT         NOT NULL COMMENT '企业标识',
                biz_date      DATE           NOT NULL COMMENT '业务日期',
                line_id       BIGINT         NOT NULL COMMENT '行标识（雪花）',
                sku_id        BIGINT         NOT NULL,
                doc_no        VARCHAR(64)    NOT NULL,
                qty           DECIMAL(18, 3) NOT NULL,
                price_enc     VARBINARY(64)  NULL COMMENT '单价（密文）',
                created_at    DATETIME(3)    NOT NULL,
                PRIMARY KEY (enterprise_id, biz_date, line_id) CLUSTERED,
                UNIQUE KEY uk_doc (enterprise_id, doc_no, biz_date),
                KEY idx_sku (enterprise_id, sku_id)
            ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin COMMENT = '销售行'
            PARTITION BY RANGE COLUMNS (biz_date) (
                PARTITION p202601 VALUES LESS THAN ('2026-02-01'),
                PARTITION p202602 VALUES LESS THAN ('2026-03-01')
            );
            """;

    static final String SALES_LINE_CONF = "sdp_detail.sales_line 3 14 archive 1:1000000:16\n";

    static final String IMPORT_BATCH = """
            CREATE TABLE import_batch (
                enterprise_id BIGINT      NOT NULL,
                batch_id      BIGINT      NOT NULL,
                status        VARCHAR(16) NOT NULL,
                PRIMARY KEY (enterprise_id, batch_id) CLUSTERED
            ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
            """;

    static final String ENTERPRISE = """
            CREATE TABLE enterprise (
                enterprise_id BIGINT       NOT NULL,
                name          VARCHAR(128) NOT NULL,
                PRIMARY KEY (enterprise_id) CLUSTERED
            ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
            """;

    static final String AUDIT_LOG = """
            CREATE TABLE audit_log (
                enterprise_id BIGINT      NOT NULL,
                log_id        BIGINT      NOT NULL,
                action        VARCHAR(64) NOT NULL,
                PRIMARY KEY (enterprise_id, log_id) CLUSTERED
            ) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
            """;

    private GuardSamples() {
    }

    /** 四张表都在的目录，给 SQL 文本检查的例子用。 */
    static MigrationCatalog catalog() {
        return MigrationCatalog.builder()
                .script("detail", "V1__sales_line.sql", SALES_LINE)
                .script("detail", "V2__import_batch.sql", IMPORT_BATCH)
                .script("biz", "V1__enterprise.sql", ENTERPRISE)
                .script("audit", "V1__audit_log.sql", AUDIT_LOG)
                .partitionsConf(SALES_LINE_CONF)
                .build();
    }

    /** 检查明细库的一个迁移脚本。 */
    static List<Violation> lintDetail(String script) {
        return lint("detail", "V1__sample.sql", script, script.contains("PARTITION BY") ? SALES_LINE_CONF : "");
    }

    static List<Violation> lint(String database, String fileName, String script, String partitionsConf) {
        return MigrationLint.check(MigrationCatalog.builder().script(database, fileName, script)
                .partitionsConf(partitionsConf).build());
    }

    /** 把例子里的一段换掉；要换的那段不在就报错，免得例子悄悄失效。 */
    static String swap(String text, String from, String to) {
        if (!text.contains(from)) {
            throw new IllegalArgumentException("例子里没有这一段：" + from);
        }
        return text.replace(from, to);
    }
}
