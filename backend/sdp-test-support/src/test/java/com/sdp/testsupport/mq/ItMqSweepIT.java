package com.sdp.testsupport.mq;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 测试进程被强杀、来不及删的主题和消费组，下一个测试进程替它删；别的测试进程正在用的不动。连测试环境里真的 RocketMQ。
 *
 * <p>“别的测试进程”在这里是同一个进程里另开的记录（放在一个临时目录下，不和真的记录混在一起）：锁着的算还在跑，
 * 放开了锁、记录文件还在的算被强杀了。真的强杀一个测试进程的情形没有自动的测试。
 *
 * <p>往共用环境里放的东西：五个 IT_GW_SWEEP_ 开头的主题、一个消费组、一条消息，结束时都删掉。
 */
@SdpIntegrationTest
class ItMqSweepIT {

    @TempDir
    Path dir;

    @Test
    void 不在了的测试进程留下的主题和消费组被删掉_还在跑的和记号还新的不动() {
        Instant now = Instant.now();
        try (ItMq mq = ItMq.connect(); RemotingMqClient client = ItMq.client();
                ItMqRuns me = ItMqRuns.open(dir, now); ItMqRuns running = ItMqRuns.open(dir, now);
                ItMqRuns runningForLong = ItMqRuns.open(dir, now.minus(Duration.ofHours(7)))) {
            ItMqRuns killed = ItMqRuns.open(dir, now.minusSeconds(120));
            String killedTopic = killed.record("IT_GW_SWEEP_KILLED_" + killed.tag());
            String killedGroup = killed.record("GID_IT_GW_SWEEP_KILLED_" + killed.tag());
            String runningTopic = running.record("IT_GW_SWEEP_RUNNING_" + running.tag());
            // 跑了很久还没完的：记号里的时间早就过了，可是记录还锁着，不能删
            String longTopic = runningForLong.record("IT_GW_SWEEP_LONG_" + runningForLong.tag());
            // 这两个没有记录文件（好比是别的机器上跑的）：只能看记号里的时间
            String oldTopic = "IT_GW_SWEEP_OLD_" + ItMqRuns.newTag(now.minus(Duration.ofHours(7)));
            String recentTopic = "IT_GW_SWEEP_RECENT_" + ItMqRuns.newTag(now.minus(Duration.ofHours(5)));
            List<String> topics = List.of(killedTopic, runningTopic, longTopic, oldTopic, recentTopic);
            try {
                topics.forEach(topic -> mq.createTopic(topic, 1));
                client.send(MqMessage.of(killedTopic, "k", new byte[] {1}), null);
                assertThat(client.poll(killedTopic, killedGroup, 1, Duration.ofMillis(200))).hasSize(1);
                assertThat(mq.topics()).containsAll(topics);
                assertThat(mq.groups()).contains(killedGroup);

                // 进程没了：锁放开了，记录文件还在
                killed.close();
                List<String> swept = mq.sweep(me, now);

                assertThat(swept).contains(killedTopic, killedGroup, oldTopic)
                        .doesNotContain(runningTopic, longTopic, recentTopic);
                assertThat(mq.topics()).contains(runningTopic, longTopic, recentTopic)
                        .doesNotContain(killedTopic, oldTopic);
                assertThat(mq.groups()).doesNotContain(killedGroup);
                assertThat(me.hasRecord(killed.tag())).as("删完以后记录文件不留").isFalse();
                assertThat(me.hasRecord(running.tag())).isTrue();
                assertThat(me.hasRecord(runningForLong.tag())).isTrue();
            } finally {
                killed.close();
                topics.forEach(mq::deleteTopic);
                mq.deleteGroup(killedGroup);
            }
            assertThat(mq.topics()).doesNotContainAnyElementsOf(topics);
            assertThat(mq.groups()).doesNotContain(killedGroup);
        }
    }
}
