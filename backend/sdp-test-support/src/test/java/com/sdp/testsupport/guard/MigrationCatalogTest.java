package com.sdp.testsupport.guard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 读迁移脚本得到表结构：守卫检查的结论都建立在它读得对上。 */
class MigrationCatalogTest {

    @Test
    void 读出列_主键_索引_分区和字符集() {
        TableDef table = GuardSamples.catalog().table("detail", "sales_line").orElseThrow();

        assertThat(table.columns().keySet()).containsExactly("enterprise_id", "biz_date", "line_id", "sku_id",
                "doc_no", "qty", "price_enc", "created_at");
        assertThat(table.columns().get("qty").type()).isEqualTo("DECIMAL");
        assertThat(table.columns().get("price_enc").length()).isEqualTo(64);
        assertThat(table.columns().get("created_at").isTime()).isTrue();
        assertThat(table.primaryKey()).containsExactly("enterprise_id", "biz_date", "line_id");
        assertThat(table.primaryKeyClustered()).isTrue();
        assertThat(table.uniqueKeys()).containsEntry("uk_doc", List.of("enterprise_id", "doc_no", "biz_date"));
        assertThat(table.indexes()).containsEntry("idx_sku", List.of("enterprise_id", "sku_id"));
        assertThat(table.secondaryIndexCount()).isEqualTo(2);
        assertThat(table.partitioned()).isTrue();
        assertThat(table.partitionMethod()).isEqualTo("RANGE COLUMNS");
        assertThat(table.partitionColumn()).isEqualTo("biz_date");
        assertThat(table.partitions()).containsExactly(new TableDef.Partition("p202601", "2026-02-01"),
                new TableDef.Partition("p202602", "2026-03-01"));
        assertThat(table.charset()).isEqualTo("utf8mb4");
        assertThat(table.file()).isEqualTo("detail/V1__sales_line.sql");
    }

    @Test
    void 注释和字符串里的括号逗号分号不影响解析() {
        MigrationCatalog catalog = MigrationCatalog.builder().script("biz", "V1__t.sql", """
                -- 这是说明; 带分号 (和括号)
                /* 块注释, 也带 ; */
                CREATE TABLE `t` (
                    `id`   BIGINT NOT NULL COMMENT '标识; 含 (括号), 逗号',
                    `name` VARCHAR(32) NOT NULL DEFAULT 'a,b;c' COMMENT '它''的名字', -- 行尾注释, 带逗号
                    PRIMARY KEY (`id`)
                ) DEFAULT CHARSET = utf8mb4 COMMENT = '表; 说明';
                """).build();

        TableDef table = catalog.table("biz", "t").orElseThrow();
        assertThat(table.columns().keySet()).containsExactly("id", "name");
        assertThat(table.primaryKey()).containsExactly("id");
        assertThat(table.primaryKeyClustered()).isNull();
    }

    @Test
    void 按版本号的顺序把后面的改动叠加上去() {
        MigrationCatalog catalog = MigrationCatalog.builder()
                // 故意倒着给，V10 要排在 V2 后面
                .script("detail", "V10__drop.sql", "DROP INDEX idx_b ON import_batch; ALTER TABLE import_batch DROP COLUMN note;")
                .script("detail", "V2__alter.sql", """
                        ALTER TABLE import_batch ADD COLUMN note VARCHAR(64) NULL, ADD INDEX idx_a (enterprise_id, status);
                        CREATE UNIQUE INDEX idx_b ON import_batch (enterprise_id, note(16) DESC);
                        ALTER TABLE import_batch MODIFY COLUMN status VARCHAR(32) NOT NULL;
                        """)
                .script("detail", "V1__create.sql", GuardSamples.IMPORT_BATCH)
                .build();

        TableDef table = catalog.table("detail", "import_batch").orElseThrow();
        assertThat(table.columns().keySet()).containsExactly("enterprise_id", "batch_id", "status");
        assertThat(table.columns().get("status").length()).isEqualTo(32);
        assertThat(table.indexes()).containsOnlyKeys("idx_a");
        assertThat(table.uniqueKeys()).isEmpty();
    }

    @Test
    void 删表和改名以后按新的状态算() {
        MigrationCatalog catalog = MigrationCatalog.builder()
                .script("detail", "V1__create.sql", GuardSamples.IMPORT_BATCH + GuardSamples.SALES_LINE)
                .script("detail", "V2__change.sql", "DROP TABLE IF EXISTS sales_line; RENAME TABLE import_batch TO upload_batch;")
                .build();

        assertThat(catalog.tables().keySet()).containsExactly("detail.upload_batch");
        assertThat(catalog.table("upload_batch").orElseThrow().primaryKey()).containsExactly("enterprise_id", "batch_id");
    }

    @Test
    void 哪些是大表_明细审计结果库的表都是_业务库默认不是_分区表一定是_只能加不能减() {
        MigrationCatalog catalog = MigrationCatalog.builder()
                .script("detail", "V1__a.sql", GuardSamples.IMPORT_BATCH)
                .script("audit", "V1__a.sql", GuardSamples.AUDIT_LOG)
                .script("pool", "V1__a.sql", GuardSamples.IMPORT_BATCH)
                .script("biz", "V1__a.sql", GuardSamples.ENTERPRISE)
                .script("biz", "V2__b.sql", "-- sdp:big-table 约 4000 万行\n"
                        + GuardSamples.IMPORT_BATCH.replace("import_batch", "material_mapping"))
                .script("biz", "V3__c.sql", "-- sdp:small-table 没有这种声明\n" + GuardSamples.SALES_LINE)
                .script("detail", "V2__b.sql", "-- sdp:small-table 没有这种声明\n"
                        + GuardSamples.ENTERPRISE.replace("enterprise (", "source_system ("))
                .build();

        assertThat(catalog.table("detail", "import_batch").orElseThrow().big()).isTrue();
        assertThat(catalog.table("audit", "audit_log").orElseThrow().big()).isTrue();
        assertThat(catalog.table("pool", "import_batch").orElseThrow().big()).isTrue();
        assertThat(catalog.table("biz", "enterprise").orElseThrow().big()).isFalse();
        assertThat(catalog.table("biz", "material_mapping").orElseThrow().big()).isTrue();
        assertThat(catalog.table("biz", "sales_line").orElseThrow().big()).isTrue();
        assertThat(catalog.table("detail", "source_system").orElseThrow().big()).isTrue();
    }

    @Test
    void 不知道库名时同名的表按大表算() {
        MigrationCatalog catalog = MigrationCatalog.builder()
                .script("biz", "V1__a.sql", GuardSamples.IMPORT_BATCH)
                .script("detail", "V1__a.sql", GuardSamples.IMPORT_BATCH)
                .build();

        assertThat(catalog.table("import_batch").orElseThrow().database()).isEqualTo("detail");
        assertThat(catalog.table("IMPORT_BATCH")).isPresent();
        assertThat(catalog.table("no_such_table")).isEmpty();
    }

    @Test
    void 分区登记文件只取每行第一列_注释和空行不算() {
        MigrationCatalog catalog = MigrationCatalog.builder().partitionsConf("""
                # 说明
                sdp_detail.sales_line 3 14 archive 1:1000000:16

                sdp_audit.audit_log   3 -  keep    -
                """).build();

        assertThat(catalog.registeredPartitionTables()).containsExactly("sdp_detail.sales_line", "sdp_audit.audit_log");
    }

    @Test
    void 不认识的库名直接报错() {
        assertThatThrownBy(() -> MigrationCatalog.builder().script("fact", "V1__a.sql", ""))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
