package com.sdp.datagen;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

/**
 * 命令行入口里不用连数据库就能定下来的事：只算不写、用法不对、M 和 L 两档被拦住。
 * 这里给的环境变量都是空的：凡是走到“要连数据库”那一步的，会因为没有地址而以“用法不对”退出，不会真的去连。
 */
class DatagenCliTest {

    private final ListAppender<ILoggingEvent> output = new ListAppender<>();
    private final Logger logger = (Logger) LoggerFactory.getLogger("datagen");

    @BeforeEach
    void capture() {
        output.start();
        logger.addAppender(output);
    }

    @AfterEach
    void release() {
        logger.detachAppender(output);
    }

    private int run(String... args) {
        output.list.clear();
        return new DatagenCli(Map.of()).run(args);
    }

    private String printed() {
        return String.join("\n", output.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
    }

    @Test
    void 不带命令_打印用法_退出码是用法不对() {
        assertThat(run()).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("plan", "load", "clean", "status", "--not-shared-env", "SDP_TIDB_ADDRESS");
        assertThat(run("help")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(run("发射")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("不认识的命令：发射");
    }

    @Test
    void 只算不写_不用数据库_三档的明细行数都打印出来() {
        assertThat(run("plan")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("规模档 S", "规模档 M", "规模档 L", "5,781,000 行", "173,430,000 行",
                "7,708,000,000 行", "现在就造的", "还造不了的");

        assertThat(run("plan", "s")).isEqualTo(DatagenCli.EXIT_OK);
        assertThat(printed()).contains("规模档 S", "合计 935 行").doesNotContain("规模档 M", "规模档 L");

        assertThat(run("plan", "XL")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("档位只能是 S、M、L：XL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"M", "L", "m", "l"})
    void M和L两档没有加开关就被拦住_连数据库都不会去连(String tier) {
        assertThat(run("load", tier)).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("不许灌进共用的测试环境", "plan " + tier.toUpperCase(java.util.Locale.ROOT),
                "--not-shared-env").doesNotContain("没有设置环境变量");

        // 带着别的选项也一样拦
        assertThat(run("load", tier, "--threads", "8", "--seed", "7")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("不许灌进共用的测试环境");

        // 加了开关就放行：走到“要连数据库”那一步，因为这里没有给地址才停下
        assertThat(run("load", tier, "--not-shared-env")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("没有设置环境变量 SDP_TIDB_ADDRESS").doesNotContain("不许灌进共用的测试环境");
    }

    @Test
    void S档不用开关_开关也不能用在清理上() {
        assertThat(run("load", "S")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("没有设置环境变量 SDP_TIDB_ADDRESS").doesNotContain("不许灌进共用的测试环境");

        assertThat(run("clean", "--not-shared-env")).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("不认识的选项：--not-shared-env");
    }

    @Test
    void 只给了地址没给密码_说清楚缺哪个() {
        output.list.clear();
        int exit = new DatagenCli(Map.of("SDP_TIDB_ADDRESS", "127.0.0.1:1")).run("load", "S");
        assertThat(exit).isEqualTo(DatagenCli.EXIT_USAGE);
        assertThat(printed()).contains("没有设置环境变量 SDP_DATAGEN_BIZ_PASSWORD");
    }

    @Test
    void 选项写错了_说清楚错在哪_不去连数据库() {
        for (List<String> wrong : List.of(
                List.of("load", "不认识的选项", "load", "S", "--fast"),
                List.of("load", "load 后面要写档位", "load"),
                List.of("load", "档位只能是 S、M、L", "load", "--seed", "1"),
                List.of("load", "--seed 后面要写值", "load", "S", "--seed"),
                List.of("load", "--seed 后面要写数字：abc", "load", "S", "--seed", "abc"),
                List.of("load", "--as-of 要写成 年-月-日", "load", "S", "--as-of", "2026/11/30"),
                List.of("load", "每批的行数要在 1 到 1000 之间：1001", "load", "S", "--batch-rows", "1001"),
                List.of("load", "每批的行数要在 1 到 1000 之间：0", "load", "S", "--batch-rows", "0"),
                List.of("load", "线程数要在 1 到 16 之间：17", "load", "S", "--threads", "17"),
                List.of("load", "每秒行数不能是负数", "load", "S", "--rows-per-second", "-1"),
                List.of("clean", "不认识的选项：--threads", "clean", "--threads", "2"),
                List.of("clean", "不认识的选项：--seed", "clean", "--seed", "1"),
                List.of("clean", "每批的行数要在 1 到 1000 之间：5000", "clean", "--batch-rows", "5000"),
                List.of("status", "status 不带参数", "status", "S"))) {
            String[] args = wrong.subList(2, wrong.size()).toArray(String[]::new);
            assertThat(run(args)).as(String.join(" ", args)).isEqualTo(DatagenCli.EXIT_USAGE);
            assertThat(printed()).as(String.join(" ", args)).contains(wrong.get(1))
                    .doesNotContain("没有设置环境变量");
        }
    }
}
