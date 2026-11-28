package com.sdp.testsupport.guard;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.testsupport.guard.SqlSourceScanner.SqlSource;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 从源文件里找 SQL：找漏了，守卫检查就形同虚设。 */
class SqlSourceScannerTest {

    private static List<String> sqls(List<SqlSource> sources) {
        return sources.stream().map(s -> s.sql().replaceAll("\\s+", " ").trim()).toList();
    }

    @Test
    void Java里的字符串拼接_常量_文本块_注解都能找出来() {
        List<SqlSource> sources = SqlSourceScanner.scanJava("A.java", "detail", """
                package x;
                class A {
                    private static final String COLUMNS = "enterprise_id, batch_id";
                    private static final String FIND = "SELECT " + COLUMNS + " FROM import_batch "
                            + "WHERE enterprise_id = ?"; // 注释里的 "SELECT x FROM y" 不算
                    /* 块注释里的 "DELETE FROM z" 也不算 */
                    private static final char QUOTE = '"';

                    @Select("SELECT status FROM import_batch WHERE enterprise_id = #{id} AND batch_id = #{batchId}")
                    String status(long id, long batchId);

                    void run(JdbcTemplate jdbc, int limit) {
                        jdbc.update(\"""
                                UPDATE import_batch
                                   SET status = ?
                                 WHERE enterprise_id = ? AND batch_id = ?
                                \""", "DONE", 1L, 2L);
                        jdbc.query("SELECT batch_id FROM import_batch WHERE enterprise_id = ? LIMIT " + (limit + 1), mapper);
                        log.info("租到机器号 {}", 3);
                        String message = "请选择一个文件";
                        jdbc.query("select status from import_batch where enterprise_id = ?", mapper);
                    }
                }
                """);

        assertThat(sqls(sources)).containsExactly(
                "SELECT enterprise_id, batch_id FROM import_batch WHERE enterprise_id = ?",
                "SELECT status FROM import_batch WHERE enterprise_id = #{id} AND batch_id = #{batchId}",
                "UPDATE import_batch SET status = ? WHERE enterprise_id = ? AND batch_id = ?",
                "SELECT batch_id FROM import_batch WHERE enterprise_id = ? LIMIT __expr__",
                // 小写的也要找出来：宁可多找，不能漏
                "select status from import_batch where enterprise_id = ?");
        assertThat(sources).extracting(SqlSource::database).containsOnly("detail");
        assertThat(sources.get(0).where()).isEqualTo("A.java:4");
        assertThat(sources.get(1).where()).isEqualTo("A.java:9");
    }

    @Test
    void 表名做成字段时按同一个类里的DEFAULT常量算() {
        List<SqlSource> sources = SqlSourceScanner.scanJava("B.java", "detail", """
                class B {
                    private static final String DEFAULT_TABLE = "import_batch";
                    private final String table;
                    private final String other;
                    void run() {
                        jdbc.update("DELETE FROM " + table + " WHERE enterprise_id = ? AND batch_id = ?", 1, 2);
                        jdbc.update("DELETE FROM " + other + " WHERE enterprise_id = ?", 1);
                        jdbc.update(String.format("UPDATE %s SET status = ? WHERE enterprise_id = ?", name), 1, 2);
                    }
                }
                """);

        assertThat(sqls(sources)).containsExactly(
                "DELETE FROM import_batch WHERE enterprise_id = ? AND batch_id = ?",
                "DELETE FROM __expr__ WHERE enterprise_id = ?",
                "UPDATE __expr__ SET status = ? WHERE enterprise_id = ?");
    }

    @Test
    void Mapper文件里的动态标签全部展开_引用的片段代进去() {
        List<SqlSource> sources = SqlSourceScanner.scanMapperXml("mapper/detail/BatchMapper.xml", "detail", """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
                <mapper namespace="x.BatchMapper">
                    <sql id="columns">enterprise_id, batch_id, status</sql>
                    <select id="find" resultType="map">
                        SELECT <include refid="columns"/> FROM import_batch
                        <where>
                            enterprise_id = #{enterpriseId}
                            <if test="status != null">AND status = #{status}</if>
                            <if test="ids != null">
                                AND batch_id IN
                                <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
                            </if>
                        </where>
                        ORDER BY batch_id LIMIT #{limit}
                    </select>
                    <update id="finish">
                        UPDATE import_batch
                        <set>status = #{status}</set>
                        WHERE enterprise_id = #{enterpriseId} AND batch_id &lt; #{before}
                    </update>
                    <delete id="purge"><![CDATA[ DELETE FROM import_batch WHERE batch_id < #{before} ]]></delete>
                    <insert id="add">INSERT INTO import_batch (enterprise_id, batch_id, status) VALUES (#{a}, #{b}, #{c})</insert>
                </mapper>
                """);

        assertThat(sources).extracting(SqlSource::where).containsExactly("mapper/detail/BatchMapper.xml#find",
                "mapper/detail/BatchMapper.xml#add", "mapper/detail/BatchMapper.xml#finish",
                "mapper/detail/BatchMapper.xml#purge");
        assertThat(sqls(sources).get(0)).isEqualTo("SELECT enterprise_id, batch_id, status FROM import_batch "
                + "WHERE 1 = 1 AND enterprise_id = #{enterpriseId} AND status = #{status} AND batch_id IN ( #{id} ) "
                + "ORDER BY batch_id LIMIT #{limit}");
        assertThat(sqls(sources).get(2)).isEqualTo(
                "UPDATE import_batch SET status = #{status} WHERE enterprise_id = #{enterpriseId} AND batch_id < #{before}");

        SqlGuard guard = new SqlGuard(GuardSamples.catalog());
        assertThat(guard.checkAll(sources)).extracting(Violation::rule, Violation::where).containsExactly(
                org.assertj.core.groups.Tuple.tuple(GuardRule.SQL_BIG_DELETE, "mapper/detail/BatchMapper.xml#purge"),
                org.assertj.core.groups.Tuple.tuple(GuardRule.SQL_BIG_ENTERPRISE, "mapper/detail/BatchMapper.xml#purge"));
    }

    @Test
    void SQL对的是哪个库从目录名和包名里取() {
        assertThat(SqlSourceScanner.databaseOf("sdp-trade/src/main/java/com/sdp/trade/persistence/biz/OrderMapper.java"))
                .isEqualTo("biz");
        assertThat(SqlSourceScanner.databaseOf("sdp-trade/src/main/resources/mapper/audit/AuditMapper.xml")).isEqualTo("audit");
        assertThat(SqlSourceScanner.databaseOf("sdp-engine/src/main/java/com/sdp/engine/persistence/fact/FactDatabase.java"))
                .isEqualTo("fact");
        assertThat(SqlSourceScanner.databaseOf("sdp-common/src/main/java/com/sdp/common/datasource/BatchWriter.java")).isNull();
    }
}
