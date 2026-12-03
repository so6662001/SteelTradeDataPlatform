package com.sdp.access.price;

import static com.sdp.access.AccessTestKit.admin;
import static com.sdp.access.AccessTestKit.call;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.access.AccessTestKit.TestClock;
import com.sdp.access.AccessTestKit.TestIds;
import com.sdp.access.price.PriceUploadService.CloseResult;
import com.sdp.access.price.PriceUploadService.PurgeResult;
import com.sdp.access.price.persistence.biz.JdbcPricePurgeStore;
import com.sdp.common.mq.MqDelivery;
import com.sdp.common.mq.RemotingMqClient;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import com.sdp.testsupport.mq.ItMq;
import com.sdp.testsupport.notify.InMemoryNotificationPublisher;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * 清除请求的消息在真的消息队列和真的 TiDB 上：登记以后消息进了主题，内容读得出来，同一家企业的先提交的先到；
 * 主题发不进去时请求留着，之后补发。
 *
 * <p>主题是 IT_PRC_PURGE 开头的，消费组是 GID_IT_PRC_PURGE 开头的，后面接着这个测试进程的记号，跑完都删掉。
 * 表是 it_prc_mq_ 开头的临时表。企业标识在 9660000 到 9664999 里。
 */
@SdpIntegrationTest
@Timeout(value = 3, unit = TimeUnit.MINUTES)
class PricePurgeDispatchIT {

    private static final String TOPIC = ItMq.topicName("IT_PRC_PURGE");
    private static final String MISSING_TOPIC = ItMq.topicName("IT_PRC_PURGE_MISSING");
    private static final String GROUP = ItMq.groupName("GID_IT_PRC_PURGE");
    private static final Duration IDLE = Duration.ofMillis(200);
    private static final long E1 = 9_660_401L;
    private static final long E2 = 9_660_402L;

    private static PriceItDb db;
    private static ItMq mq;
    private static RemotingMqClient client;

    private final TestClock clock = new TestClock(Instant.parse("2026-12-01T02:00:00Z"));
    private JdbcPricePurgeStore purges;
    private PriceUploadService service;

    @BeforeAll
    static void prepare() {
        db = PriceItDb.create("it_prc_mq_");
        mq = ItMq.connect();
        mq.createTopic(TOPIC, 4);
        client = ItMq.client();
    }

    @AfterAll
    static void tearDown() {
        try {
            if (client != null) {
                client.close();
            }
            if (mq != null) {
                mq.deleteTopic(TOPIC);
                mq.deleteGroup(GROUP);
                mq.close();
            }
        } finally {
            if (db != null) {
                db.close();
            }
        }
    }

    @BeforeEach
    void setUp() {
        db.truncate();
        purges = db.purgeStore();
        service = serviceWith(new MqPricePurgePublisher(client, TOPIC));
    }

    private PriceUploadService serviceWith(PricePurgePublisher publisher) {
        return new PriceUploadService(db.uploadStore(), purges, PriceUploadEligibility.ALL,
                PriceScopeCatalog.ACCEPT_ALL, new PricePurgeDispatcher(purges, publisher, clock),
                new InMemoryNotificationPublisher(), db.appTransaction(), new InMemoryAuditLogger(), new TestIds(),
                clock, false);
    }

    /** 把主题里现在有的消息都取出来并提交。 */
    private static List<MqDelivery> drain() {
        List<MqDelivery> all = new ArrayList<>();
        int idleRounds = 0;
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (idleRounds < 3 && System.nanoTime() < deadline) {
            List<MqDelivery> batch = client.poll(TOPIC, GROUP, 32, IDLE);
            if (batch.isEmpty()) {
                idleRounds++;
            } else {
                idleRounds = 0;
                all.addAll(batch);
                client.commit(GROUP, batch);
            }
        }
        return all;
    }

    private static MqDelivery only(List<MqDelivery> deliveries, long requestId) {
        List<MqDelivery> matched = deliveries.stream()
                .filter(delivery -> String.valueOf(requestId).equals(delivery.key())).toList();
        assertThat(matched).as("请求 " + requestId + " 的消息").hasSize(1);
        return matched.get(0);
    }

    @Test
    void 提交清除_消息进了主题_键是请求标识_内容读得出来_里面没有提交的人() {
        PurgeResult result = call(admin(E1),
                () -> service.submitPurge(PricePurgeRequest.Range.BEFORE_DATE, LocalDate.of(2026, 11, 1)));

        assertThat(result.dispatched()).isTrue();
        assertThat(result.request().status()).isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        MqDelivery delivery = only(drain(), result.request().requestId());
        assertThat(delivery.tag()).isEqualTo(MqPricePurgePublisher.TAG);
        assertThat(delivery.properties()).containsEntry(MqPricePurgePublisher.PROPERTY_ENTERPRISE_ID,
                String.valueOf(E1));
        PricePurgeMessage message = PricePurgeMessage.decode(delivery.body());
        assertThat(message).isEqualTo(PricePurgeMessage.of(result.request()));
        assertThat(message.beforeDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(new String(delivery.body(), StandardCharsets.UTF_8)).doesNotContain("下游成员")
                .doesNotContain(String.valueOf(admin(E1).userId()));
        // 执行方收到消息时，请求已经在表里了
        assertThat(purges.find(message.requestId())).isPresent();
    }

    @Test
    void 关闭并清除_事务提交以后消息才出去_收到时请求和关闭都已经落库() {
        call(admin(E1), () -> service.open(true, PriceUploadStatus.ON_SHARE, null, null));
        clock.advance(Duration.ofMinutes(1));

        CloseResult result = call(admin(E1), () -> service.close(true));

        MqDelivery delivery = only(drain(), result.purge().request().requestId());
        PricePurgeMessage message = PricePurgeMessage.decode(delivery.body());
        assertThat(message.range()).isEqualTo(PricePurgeRequest.Range.ALL);
        assertThat(message.beforeDate()).isNull();
        assertThat(purges.find(message.requestId()).orElseThrow().status())
                .isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(db.uploadStore().find(E1).orElseThrow().status()).isEqualTo(PriceUploadStatus.OFF);
    }

    @Test
    void 同一家企业的请求进同一个队列_先提交的先到() {
        List<Long> e1 = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            e1.add(call(admin(E1), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null)).request()
                    .requestId());
            call(admin(E2), () -> service.submitPurge(PricePurgeRequest.Range.ALL, null));
            clock.advance(Duration.ofSeconds(1));
        }

        List<MqDelivery> mine = drain().stream()
                .filter(delivery -> e1.contains(Long.valueOf(delivery.key()))).toList();

        assertThat(mine).hasSize(4);
        assertThat(mine.stream().map(MqDelivery::queueId).distinct()).as("同一家企业的在同一个队列").hasSize(1);
        assertThat(mine.stream().sorted((a, b) -> Long.compare(a.queueOffset(), b.queueOffset()))
                .map(delivery -> Long.valueOf(delivery.key()))).as("队列里的先后就是提交的先后").containsExactlyElementsOf(e1);
    }

    @Test
    void 主题发不进去_页面不报错_请求留在已登记_接好以后补发出去() {
        PriceUploadService broken = serviceWith(new MqPricePurgePublisher(client, MISSING_TOPIC));

        PurgeResult result = call(admin(E1), () -> broken.submitPurge(PricePurgeRequest.Range.ALL, null));

        assertThat(result.dispatched()).isFalse();
        assertThat(result.request().status()).isEqualTo(PricePurgeRequest.Status.REQUESTED);
        assertThat(purges.undispatched(10)).extracting(PricePurgeRequest::requestId)
                .containsExactly(result.request().requestId());

        clock.advance(Duration.ofMinutes(5));
        int sent = new PricePurgeDispatcher(purges, new MqPricePurgePublisher(client, TOPIC), clock).redispatch(10);

        assertThat(sent).isEqualTo(1);
        assertThat(purges.find(result.request().requestId()).orElseThrow().status())
                .isEqualTo(PricePurgeRequest.Status.DISPATCHED);
        assertThat(PricePurgeMessage.decode(only(drain(), result.request().requestId()).body()).enterpriseId())
                .isEqualTo(E1);
        assertThat(purges.undispatched(10)).isEmpty();
    }
}
