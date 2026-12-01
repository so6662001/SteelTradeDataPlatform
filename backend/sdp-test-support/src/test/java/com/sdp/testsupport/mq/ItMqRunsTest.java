package com.sdp.testsupport.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 测试用的主题名、消费组名后面那个“测试进程的记号”：每次运行不同；记下用过的名字；
 * 进程还在的记录不让别人动，不在了的才交出来，而且只交以它自己的记号结尾的名字。
 */
class ItMqRunsTest {

    private static final Instant NOW = Instant.parse("2026-12-01T06:35:12Z");

    @TempDir
    Path dir;

    @Test
    void 记号里带着起记号的时间_同一秒起的两个记号也不同() {
        try (ItMqRuns one = ItMqRuns.open(dir, NOW); ItMqRuns other = ItMqRuns.open(dir, NOW)) {
            assertThat(one.tag()).matches("R261201063512[A-Z0-9]{3}");
            assertThat(other.tag()).matches("R261201063512[A-Z0-9]{3}").isNotEqualTo(one.tag());
            assertThat(ItMqRuns.startedAt(one.tag())).isEqualTo(NOW);
        }
        assertThatThrownBy(() -> ItMqRuns.startedAt("IT_GW_MQ_BASIC")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 认得出带记号的名字_写死的名字和正式的主题不算() {
        assertThat(ItMqRuns.tagOf("IT_GW_MQ_BASIC_R261201063512K7Q")).contains("R261201063512K7Q");
        assertThat(ItMqRuns.tagOf("GID_IT_GW_MQ_A_R261201063512K7Q")).contains("R261201063512K7Q");
        assertThat(ItMqRuns.tagOf("IT_GW_MQ_BASIC")).isEmpty();
        assertThat(ItMqRuns.tagOf("IT_UPS_SALES")).isEmpty();
        assertThat(ItMqRuns.tagOf("GID_IT_GW_MQ_A")).isEmpty();
        assertThat(ItMqRuns.tagOf("SDP_INGEST")).isEmpty();
        assertThat(ItMqRuns.tagOf("SDP_INGEST_R261201063512K7Q")).isEmpty();
        assertThat(ItMqRuns.tagOf("GID_SDP_PROCESSOR_CALL_LOG_R261201063512K7Q")).isEmpty();
        assertThat(ItMqRuns.tagOf("%RETRY%GID_IT_GW_MQ_A_R261201063512K7Q")).isEmpty();
        assertThat(ItMqRuns.tagOf("IT_GW_MQ_BASIC_R261201063512K7")).isEmpty();
        assertThat(ItMqRuns.tagOf("IT_GW_MQ_BASIC_R261201063512k7q")).isEmpty();
    }

    @Test
    void 进程还在的记录不交出来_放开锁以后才交_名字是它记下的那些() {
        try (ItMqRuns me = ItMqRuns.open(dir, NOW)) {
            ItMqRuns other = ItMqRuns.open(dir, NOW.minusSeconds(60));
            String topic = other.record("IT_GW_X_" + other.tag());
            String group = other.record("GID_IT_GW_X_" + other.tag());
            assertThat(other.record(topic)).isEqualTo(topic);

            assertThat(me.deadRuns()).isEmpty();
            assertThat(me.hasRecord(other.tag())).isTrue();

            other.close();
            List<ItMqRuns.DeadRun> dead = me.deadRuns();
            assertThat(dead).hasSize(1);
            assertThat(dead.get(0).tag()).isEqualTo(other.tag());
            assertThat(dead.get(0).names()).containsExactly(topic, group);
            // 有人正在处理它的时候，再来一个要的拿不到
            assertThat(me.deadRuns()).isEmpty();

            // 没删完就放手：记录还在，下一次还交出来
            dead.get(0).close();
            List<ItMqRuns.DeadRun> again = me.deadRuns();
            assertThat(again).hasSize(1);
            assertThat(again.get(0).names()).containsExactly(topic, group);
            again.get(0).forget();
            again.get(0).close();

            assertThat(me.deadRuns()).isEmpty();
            assertThat(me.hasRecord(other.tag())).isFalse();
        }
    }

    @Test
    void 自己的记录不交出来_不是记录文件的不看() throws IOException {
        try (ItMqRuns me = ItMqRuns.open(dir, NOW)) {
            me.record("IT_GW_X_" + me.tag());
            Files.writeString(dir.resolve("notes.txt"), "IT_GW_X_R261201063512K7Q\n");
            Files.writeString(dir.resolve("run-NOT_A_TAG.txt"), "IT_GW_X_R261201063512K7Q\n");

            assertThat(me.deadRuns()).isEmpty();
            assertThat(me.hasRecord(me.tag())).isTrue();
        }
    }

    @Test
    void 记录文件里不是以它的记号结尾的名字不认() throws IOException {
        String tag = "R261130120000AB1";
        Files.writeString(dir.resolve("run-" + tag + ".txt"), "SDP_INGEST\nIT_GW_Y_R261130120000ZZ9\n"
                + "IT_GW_Y\nGID_SDP_PROCESSOR_CALL_LOG\n\nIT_GW_Z_" + tag + "\nGID_IT_GW_Z_" + tag + "\n");
        try (ItMqRuns me = ItMqRuns.open(dir, NOW)) {
            List<ItMqRuns.DeadRun> dead = me.deadRuns();
            assertThat(dead).hasSize(1);
            try (ItMqRuns.DeadRun run = dead.get(0)) {
                assertThat(run.names()).containsExactly("IT_GW_Z_" + tag, "GID_IT_GW_Z_" + tag);
            }
        }
    }

    @Test
    void 测试辅助起的名字_接着这个测试进程的记号_记在本机的记录文件里_起名只收测试自己的前缀() throws IOException {
        String topic = ItMq.topicName("IT_GW_NAMES_T");
        String group = ItMq.groupName("GID_IT_GW_NAMES_G");

        assertThat(ItMq.runTag()).matches("R\\d{12}[A-Z0-9]{3}");
        assertThat(topic).isEqualTo("IT_GW_NAMES_T_" + ItMq.runTag()).isEqualTo(ItMq.topicName("IT_GW_NAMES_T"));
        assertThat(group).isEqualTo("GID_IT_GW_NAMES_G_" + ItMq.runTag());
        assertThat(ItMqRuns.tagOf(topic)).contains(ItMq.runTag());
        assertThat(ItMqRuns.tagOf(group)).contains(ItMq.runTag());
        Path record = Path.of(System.getProperty("java.io.tmpdir"), "sdp-it-mq", "run-" + ItMq.runTag() + ".txt");
        assertThat(Files.readAllLines(record)).contains(topic, group);

        assertThatThrownBy(() -> ItMq.topicName("SDP_INGEST")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ItMq.topicName("it_gw_lower")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ItMq.groupName("GID_SDP_PROCESSOR_CALL_LOG"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ItMq.groupName("GID_IT_GW A")).isInstanceOf(IllegalArgumentException.class);
    }
}
