package com.sdp.enterprise;

import static com.sdp.enterprise.EnterpriseTestKit.as;
import static com.sdp.enterprise.EnterpriseTestKit.downstreamAdmin;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.context.PortalSide;
import com.sdp.enterprise.EnterpriseTestKit.TestClock;
import com.sdp.enterprise.EnterpriseTestKit.TestIds;
import com.sdp.enterprise.buyer.Buyer;
import com.sdp.enterprise.buyer.BuyerQueries;
import com.sdp.enterprise.buyer.BuyerStatus;
import com.sdp.enterprise.persistence.biz.EnterpriseTables;
import com.sdp.enterprise.persistence.biz.JdbcBuyerStore;
import com.sdp.enterprise.persistence.biz.JdbcEnterpriseStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusEventStore;
import com.sdp.enterprise.persistence.biz.JdbcSectorStatusStore;
import com.sdp.enterprise.status.SectorStatus;
import com.sdp.enterprise.status.SectorStatusChangedEvent;
import com.sdp.enterprise.status.SectorStatusEventDispatcher;
import com.sdp.enterprise.status.SectorStatusService;
import com.sdp.enterprise.status.SectorTransition;
import com.sdp.ports.identity.stub.StubSeedAccounts;
import com.sdp.ports.identity.stub.StubSeedAccounts.SeedEnterprise;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 种子脚本在真的 TiDB 上执行（表名换成 it_ent_seed_ 开头的临时表，别的一字不改）：
 * 执行得过，重复执行不出错、不冲掉测试时改过的状态，写进去的行本模块的代码读得出来、接着能用。
 */
@SdpIntegrationTest
class EnterpriseSeedScriptIT {

    private static EnterpriseItDb db;
    private static JdbcEnterpriseStore enterprises;
    private static JdbcSectorStatusStore statuses;
    private static JdbcSectorStatusEventStore events;
    private static JdbcBuyerStore buyers;

    @BeforeAll
    static void createTables() {
        db = EnterpriseItDb.create("it_ent_seed_");
        EnterpriseTables tables = db.tables();
        enterprises = new JdbcEnterpriseStore(db.app(), tables);
        statuses = new JdbcSectorStatusStore(db.app(), tables);
        events = new JdbcSectorStatusEventStore(db.app(), tables);
        buyers = new JdbcBuyerStore(db.app(), tables);
    }

    @AfterAll
    static void dropTables() {
        db.close();
    }

    /** 用业务后台的账号执行脚本（它对业务库有读写权限），表名换成临时表。 */
    private static void runScript() {
        Map<String, String> names = Map.of("enterprise", db.tables().enterprise(), "enterprise_downstream_status",
                db.tables().status(), "enterprise_status_event", db.tables().event(), "buyer", db.tables().buyer());
        for (String statement : SeedScript.load().statements()) {
            String sql = statement;
            for (Map.Entry<String, String> name : names.entrySet()) {
                sql = sql.replaceFirst("INTO " + name.getKey() + "\\s", "INTO " + name.getValue() + " ");
            }
            assertThat(sql).as("表名要换成临时表").contains("it_ent_seed_");
            db.app().update(sql);
        }
    }

    private static boolean has(SeedEnterprise enterprise, PortalSide side) {
        return StubSeedAccounts.all().stream().filter(seed -> enterprise.equals(seed.enterprise()))
                .anyMatch(seed -> seed.rolesBySide().containsKey(side));
    }

    private static long count(String table) {
        Long count = db.admin().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return count == null ? 0 : count;
    }

    @Test
    void 执行两遍_种子企业读得出来_身份和登录替身一致_改过的状态不被冲掉() {
        db.truncate();
        runScript();
        List<Long> counts = new ArrayList<>();
        for (String table : List.of(db.tables().enterprise(), db.tables().status(), db.tables().event(),
                db.tables().buyer(), db.tables().member())) {
            counts.add(count(table));
        }
        assertThat(counts).containsExactly(7L, 2L, 4L, 6L, 0L);

        BuyerQueries buyerQueries = new BuyerQueries(buyers);
        for (SeedEnterprise seed : StubSeedAccounts.enterprises()) {
            boolean upstream = has(seed, PortalSide.UPSTREAM);
            boolean downstream = has(seed, PortalSide.DOWNSTREAM);
            Optional<EnterpriseProfile> profile = enterprises.find(seed.enterpriseId());
            assertThat(profile.isPresent()).as(seed.name()).isEqualTo(upstream || downstream);
            profile.ifPresent(found -> {
                assertThat(found.name()).isEqualTo(seed.name());
                assertThat(found.upstream()).isEqualTo(upstream);
                assertThat(found.downstream()).isEqualTo(downstream);
            });
            assertThat(statuses.find(seed.enterpriseId()).isPresent()).as(seed.name() + " 的板块状态")
                    .isEqualTo(downstream);
            Optional<Buyer> buyer = buyerQueries.buyerOf(seed.enterpriseId());
            assertThat(buyer.isPresent()).as(seed.name() + " 的购买主体").isEqualTo(upstream);
            buyer.ifPresent(found -> assertThat(found.status()).isEqualTo(BuyerStatus.ACTIVE));
        }
        assertThat(buyerQueries.countActiveBuyers()).isEqualTo(6);

        // 下游种子企业是“正常”，收数据；事件是已经发出的，没有待补发的
        long downstreamId = 9_200_011L;
        assertThat(statuses.find(downstreamId).orElseThrow().status()).isEqualTo(SectorStatus.NORMAL);
        assertThat(statuses.uploadAccepted(downstreamId)).isTrue();
        assertThat(events.historyOf(downstreamId, 10)).extracting(SectorStatusChangedEvent::transition)
                .containsExactly(SectorTransition.ADMIT, SectorTransition.FIRST_VALID_REPORT);
        assertThat(events.enterprisesWithPending(0, 10)).isEmpty();
        assertThat(new EnterpriseQueries(enterprises, statuses)
                .pageDownstream(DownstreamEnterpriseFilter.NONE, null, 20).items())
                .extracting(DownstreamEnterprise::enterpriseId).containsExactly(9_200_021L, downstreamId);

        // 种子企业的管理员暂停上传（接着种子的状态往下走，版本号从 2 到 3），再执行一遍脚本
        InMemoryAuditLogger audit = new InMemoryAuditLogger();
        TestClock clock = new TestClock(Instant.parse("2026-11-29T02:00:00Z"));
        TestIds ids = new TestIds();
        EnterpriseProfileService profiles = new EnterpriseProfileService(enterprises, buyers, ids, audit,
                db.appTransaction(), Optional::empty, clock);
        SectorStatusService service = new SectorStatusService(statuses, events,
                new SectorStatusEventDispatcher(events, List::of, db.appTransaction(), Duration.ofSeconds(60)),
                profiles, ids, audit, db.appTransaction(), clock, Duration.ofDays(7));
        as(downstreamAdmin(downstreamId), () -> service.pauseByEnterpriseAdmin(true));
        db.admin().update("UPDATE " + db.tables().enterprise() + " SET name = '被改掉的名称' WHERE enterprise_id = ?",
                downstreamId);

        runScript();

        assertThat(statuses.find(downstreamId).orElseThrow().status()).as("改过的状态不被冲掉")
                .isEqualTo(SectorStatus.PAUSED);
        assertThat(statuses.find(downstreamId).orElseThrow().statusVersion()).isEqualTo(3);
        assertThat(events.historyOf(downstreamId, 10)).hasSize(3);
        assertThat(enterprises.find(downstreamId).orElseThrow().name()).as("档案按种子的定义覆盖")
                .isEqualTo("虚构庚钢贸有限公司");
        assertThat(count(db.tables().enterprise())).isEqualTo(7);
        assertThat(count(db.tables().buyer())).isEqualTo(6);
    }
}
