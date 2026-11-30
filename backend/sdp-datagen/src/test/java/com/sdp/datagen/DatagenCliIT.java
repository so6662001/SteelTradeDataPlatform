package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sdp.datagen.core.Checkpoint;
import com.sdp.datagen.core.TableSpec;
import com.sdp.datagen.domain.buyer.BuyerGenerator;
import com.sdp.datagen.domain.enterprise.EnterpriseGenerator;
import com.sdp.datagen.domain.warehouse.WarehouseGenerator;
import com.sdp.datagen.persistence.biz.BizGenDatabase;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

/**
 * 命令行整条路在真的 TiDB 上走一遍：load、status、再 load、换种子、断点文件丢了、clean、环境重建以后再 load。
 * 用的是 it_datagen_ 临时表（命令行的表名只有测试能换），S 档 935 行。
 */
@SdpIntegrationTest
class DatagenCliIT {

    private static final List<TableSpec> ALL = List.of(EnterpriseGenerator.ENTERPRISE, EnterpriseGenerator.STATUS,
            EnterpriseGenerator.EVENT, BuyerGenerator.BUYER, BuyerGenerator.MEMBER, WarehouseGenerator.WAREHOUSE,
            WarehouseGenerator.ALIAS);

    private static DatagenItDb db;

    private final ListAppender<ILoggingEvent> output = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger("datagen");

    @TempDir
    private Path directory;
    private Path checkpointFile;
    private DatagenCli cli;

    @BeforeAll
    static void createTables() {
        db = DatagenItDb.create("it_datagen_cli_");
    }

    @AfterAll
    static void dropTables() {
        if (db != null) {
            db.close();
        }
    }

    @BeforeEach
    void prepare() {
        db.truncate();
        output.start();
        logger.addAppender(output);
        checkpointFile = directory.resolve("runtime").resolve("checkpoint.properties");
        cli = new DatagenCli(Map.of(
                DatagenCli.ENV_TIDB_ADDRESS, DatagenItDb.ENV.tidbAddress(),
                DatagenCli.ENV_BIZ_PASSWORD, DatagenItDb.ENV.tidbPassword(BizGenDatabase.ACCOUNT),
                DatagenCli.ENV_CHECKPOINT, checkpointFile.toString()), db.tables());
    }

    @AfterEach
    void release() {
        logger.detachAppender(output);
    }

    private int run(String... args) {
        output.list.clear();
        return cli.run(args);
    }

    private String printed() {
        return String.join("\n", output.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
    }

    private static long rows() {
        return ALL.stream().mapToLong(db::count).sum();
    }

    @Test
    void 灌入_查看_重复执行_换种子被拒_清理_整条路() {
        // 灌入
        assertThat(run("load", "S", "--as-of", "2026-11-30", "--batch-rows", "300")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("灌入 S 档：种子 20260101，基准日期 2026-11-30，每批 300 行，1 个线程，不限速",
                "这一次造了 4 个单元（跳过已经造完的 0 个），交给数据库 935 行", "行数和计划的一致").doesNotContain("对不上");
        assertThat(rows()).isEqualTo(935);
        Checkpoint checkpoint = Checkpoint.read(checkpointFile).orElseThrow();
        assertThat(checkpoint.profile()).isEqualTo("S");
        assertThat(checkpoint.seed()).isEqualTo(20_260_101L);
        assertThat(checkpoint.asOf()).hasToString("2026-11-30");
        assertThat(checkpoint.doneUnits("enterprise")).isEqualTo(2);
        List<String> enterprises = db.rows(EnterpriseGenerator.ENTERPRISE);

        // 查看
        assertThat(run("status")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("S 档，种子 20260101，基准日期 2026-11-30", "已经造完 2 个单元")
                .containsPattern("sdp_biz\\.enterprise\\s+造数的行\\s+205")
                .containsPattern("sdp_biz\\.md_warehouse_alias\\s+造数的行\\s+60");

        // 原样再执行一次：不写基准日期，接着断点里记的那个；全部单元都已经造完，什么都不多
        assertThat(run("load", "S")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("基准日期 2026-11-30", "这一次造了 0 个单元（跳过已经造完的 4 个），交给数据库 0 行");
        assertThat(rows()).isEqualTo(935);

        // 换种子、换基准日期、换档位：库里已经有一批数据了，不许混
        assertThat(run("load", "S", "--seed", "7")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("和这一次指定的不一样", "先执行 clean");
        assertThat(run("load", "S", "--as-of", "2026-12-01")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(run("load", "M", "--not-shared-env")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("库里的造数数据是 S 档的", "先执行 clean");
        assertThat(rows()).isEqualTo(935);
        assertThat(db.rows(EnterpriseGenerator.ENTERPRISE)).isEqualTo(enterprises);

        // 清理
        assertThat(run("clean", "--batch-rows", "100")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("一共删了 935 行", "清干净了");
        assertThat(rows()).isZero();
        assertThat(checkpointFile).doesNotExist();
        assertThat(run("status")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("没有断点文件").containsPattern("sdp_biz\\.enterprise\\s+造数的行\\s+0");

        // 什么都没有的时候清理也成功
        assertThat(run("clean")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("一共删了 0 行");
    }

    @Test
    void 断点文件丢了但库里有数据_不知道是哪一批_要求先清理() throws Exception {
        assertThat(run("load", "S", "--as-of", "2026-11-30")).isEqualTo(DatagenCli.EXIT_OK);
        Files.delete(checkpointFile);

        assertThat(run("load", "S", "--as-of", "2026-11-30")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("库里已经有 935 行造数的数据，但找不到断点文件", "先执行 clean");
        assertThat(rows()).isEqualTo(935);

        assertThat(run("clean")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(run("load", "S", "--as-of", "2026-11-30")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(rows()).isEqualTo(935);
        assertThat(run("clean")).isEqualTo(DatagenCli.EXIT_OK);
    }

    /** deploy/env.sh reset 会把库清空，但断点文件在磁盘上还留着：这时候要从头造，不能以为都造完了。 */
    @Test
    void 环境重建以后_断点文件还在但库是空的_从头造() {
        assertThat(run("load", "S", "--as-of", "2026-11-30")).isEqualTo(DatagenCli.EXIT_OK);
        db.truncate();
        assertThat(checkpointFile).exists();

        // 重建以后用的是另一个基准日期也可以：上一次的断点已经没有意义
        assertThat(run("load", "S", "--as-of", "2026-12-05")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("库里已经没有造数的行（环境重建过），从头开始造",
                "这一次造了 4 个单元（跳过已经造完的 0 个），交给数据库 935 行");
        assertThat(rows()).isEqualTo(935);
        assertThat(Checkpoint.read(checkpointFile).orElseThrow().asOf()).hasToString("2026-12-05");
        assertThat(run("clean")).isEqualTo(DatagenCli.EXIT_OK);
    }

    @Test
    void 做完以后行数对不上_退出码是失败() {
        // 造数工具要用的一个企业标识先被别的数据占了
        LocalDateTime at = LocalDateTime.of(2026, 1, 1, 0, 0);
        Object[] taken = {8_000_003L, "别人先占了这个标识有限公司", "910000000000000008", 1, 0, "MANUFACTURER", null,
                at, at, at, 1L, at, at};
        db.insert(EnterpriseGenerator.ENTERPRISE, taken);

        assertThat(run("load", "S", "--as-of", "2026-11-30")).isEqualTo(DatagenCli.EXIT_FAILED);
        assertThat(printed()).contains("对不上", "先执行 clean 清掉，再重新 load")
                .containsPattern("sdp_biz\\.enterprise\\s+计划\\s+205 行，库里\\s+204 行\\s+<-- 对不上");
        assertThat(run("clean")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(rows()).as("别人的那一行还在").isEqualTo(1);
    }

    /** 不拿错的密码去试：那是在共用环境上反复登录失败。连一个没有人听的端口，验证的是同一件事。 */
    @Test
    void 数据库连不上_退出码是失败_不是用法不对() {
        DatagenCli unreachable = new DatagenCli(Map.of(
                DatagenCli.ENV_TIDB_ADDRESS, "127.0.0.1:1",
                DatagenCli.ENV_BIZ_PASSWORD, "not-used",
                DatagenCli.ENV_CHECKPOINT, checkpointFile.toString()), db.tables());
        output.list.clear();
        assertThat(unreachable.run("status")).isEqualTo(DatagenCli.EXIT_FAILED);
        assertThat(printed()).contains("执行失败");
    }
}
