package com.sdp.params.persistence.biz;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.app.SdpApp;
import com.sdp.common.params.ChangeDirection;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamNotice;
import com.sdp.params.Actor;
import com.sdp.params.EffectiveMode;
import com.sdp.params.PairSubmitCommand;
import com.sdp.params.ParamChange;
import com.sdp.params.ParamChangeStatus;
import com.sdp.params.ParamChangeStore;
import com.sdp.params.ParamTestKit;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 返工里两条改数据的迁移脚本（V273、V274）在照迁移脚本建的临时表上跑（it_params_mig_ 开头）：先把表里的行摆成返工以前的样子，
 * 执行脚本，看改得对不对、不该动的动没动、再跑一遍变不变；然后用存取实现和服务读这些行，看程序认不认得改过以后的数据。
 * 脚本原文从 deploy/migration/tidb/biz 读，只把表名换成临时表的。
 */
@SdpIntegrationTest
class ParamReworkMigrationIT {

    private static final String PAIR_MERGE = "deploy/migration/tidb/biz/V273__param_change_pair_no_merge.sql";
    private static final String ANNOUNCE_BACKFILL = "deploy/migration/tidb/biz/V274__param_change_announce_backfill.sql";
    private static final String TYPE = PlatformParams.CHANGE_TYPE;
    private static final Actor ALICE = new Actor(9510101L, "alice", "提交人甲");
    private static final Actor BOB = new Actor(9510102L, "bob", "复核人乙");
    private static final LocalDateTime T0 = ParamTestKit.START;

    private static ParamsItDb.Tables tables;
    private static JdbcTemplate admin;
    private static JdbcTemplate bizJdbc;

    @BeforeAll
    static void createTables() {
        tables = ParamsItDb.create("mig");
        admin = ParamsItDb.admin();
        bizJdbc = ParamsItDb.as(SdpApp.BIZ_API);
    }

    @AfterAll
    static void dropTables() {
        tables.drop();
    }

    @BeforeEach
    void clean() {
        tables.truncate();
    }

    private Map<String, Object> row(long changeId) {
        return admin.queryForMap("SELECT * FROM " + tables.change() + " WHERE change_id = ?", changeId);
    }

    // ---------------------------------------------------------------- V273：老的两项一起改并成一个申请编号

    @Test
    void 老的两项一起改_随行的一行改成主的编号并让出编号_别的行不动_再跑一遍不变_之后当天还能接着提交() {
        ParamTestKit kit = new ParamTestKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc),
                ParamsItDb.transaction(bizJdbc), 9_510_700_000_000L);
        long first = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25"))).change()
                .changeId();
        ChangeView sheet = kit.as(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", null, "9",
                "测试用的变更原因", EffectiveMode.ON_APPROVAL, null, null, ParamTestKit.ANNOUNCE_OFF_REASON, true)));
        long leadId = sheet.change().changeId();
        long companionId = sheet.pair().partner().changeId();
        long last = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.dominance1", "45")))
                .change().changeId();
        // 摆成返工以前的样子：一张变更单的两行各占一个编号（连着的两个），后面的变更接着往下排
        admin.update("UPDATE " + tables.change() + " SET change_no = 'CHG-20261123-04' WHERE change_id = ?", last);
        admin.update("UPDATE " + tables.change() + " SET change_no = 'CHG-20261123-03', change_no_holder = 1 "
                + "WHERE change_id = ?", companionId);
        assertThat(admin.queryForList("SELECT change_no FROM " + tables.change() + " ORDER BY change_no",
                String.class)).containsExactly("CHG-20261123-01", "CHG-20261123-02", "CHG-20261123-03",
                        "CHG-20261123-04");
        Map<String, Object> firstBefore = row(first);
        Map<String, Object> leadBefore = row(leadId);
        Map<String, Object> lastBefore = row(last);

        assertThat(ParamsItDb.runDataScript(PAIR_MERGE, "param_change", tables.change())).isEqualTo(1);

        Map<String, Object> companion = row(companionId);
        assertThat(companion.get("change_no")).isEqualTo("CHG-20261123-02");
        assertThat(companion.get("change_no_holder")).isNull();
        assertThat(companion.get("status")).isEqualTo("IN_REVIEW");
        assertThat(companion.get("in_flight_key")).isEqualTo("PLATFORM_PARAM:disclosure.minBackfillBatch");
        // 主的一行、两条单项变更一个字段都没动
        assertThat(row(leadId)).isEqualTo(leadBefore);
        assertThat(row(first)).isEqualTo(firstBefore);
        assertThat(row(last)).isEqualTo(lastBefore);
        Map<String, Object> companionAfterFirstRun = row(companionId);

        // 再跑一遍：一行也不改
        assertThat(ParamsItDb.runDataScript(PAIR_MERGE, "param_change", tables.change())).isZero();
        assertThat(row(companionId)).isEqualTo(companionAfterFirstRun);

        // 程序读到的是一张一个编号的变更单，照常复核、一起生效
        ChangeView view = kit.as(SUPER, () -> kit.service.get(companionId));
        assertThat(view.change().changeNo()).isEqualTo("CHG-20261123-02");
        assertThat(view.pair().pairNo()).isEqualTo("CHG-20261123-02");
        assertThat(view.pair().partner().changeNo()).isEqualTo("CHG-20261123-02");
        kit.as(SUPER, () -> kit.service.approve(companionId, "同意"));
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change()
                + " WHERE pair_id = ? AND status = 'EFFECTIVE'", Integer.class, leadId)).isEqualTo(2);

        // 当天再提交：03 让出来以后不再用，用掉的编号是 3 个，按个数加一算出来的 04 已经有了，要挪到 05
        assertThat(kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.dominance2", "65")))
                .change().changeNo()).isEqualTo("CHG-20261123-05");
        // 一起改的变更单也一样挪过去
        assertThat(kit.as(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("9", "12", "10",
                "测试用的变更原因", EffectiveMode.ON_APPROVAL, null, null, ParamTestKit.ANNOUNCE_OFF_REASON, true)))
                .change().changeNo()).isEqualTo("CHG-20261123-06");
        assertThat(admin.queryForObject("SELECT COUNT(*) FROM " + tables.change()
                + " WHERE change_no = 'CHG-20261123-06'", Integer.class)).isEqualTo(3);
    }

    @Test
    void 表里没有老的两项一起改_一行也不改_返工以后提交的变更单本来就是一个编号() {
        ParamTestKit kit = new ParamTestKit(tables.changeStore(bizJdbc), tables.effectiveStores(bizJdbc),
                ParamsItDb.transaction(bizJdbc), 9_510_710_000_000L);
        assertThat(ParamsItDb.runDataScript(PAIR_MERGE, "param_change", tables.change())).isZero();

        kit.as(AUDITOR, () -> kit.service.submitPair(new PairSubmitCommand("8", "12", "9", "测试用的变更原因",
                EffectiveMode.ON_APPROVAL, null, null, ParamTestKit.ANNOUNCE_OFF_REASON, true)));
        kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow("disclosure.nMin", "25")));
        List<Map<String, Object>> before = admin.queryForList("SELECT * FROM " + tables.change()
                + " ORDER BY change_id");

        assertThat(ParamsItDb.runDataScript(PAIR_MERGE, "param_change", tables.change())).isZero();
        assertThat(admin.queryForList("SELECT * FROM " + tables.change() + " ORDER BY change_id"))
                .isEqualTo(before);
    }

    // ---------------------------------------------------------------- V274：补公告的发出日和发没发过

    private long nextId = 9_510_720_000_000L;

    /** 一条返工以前的变更：没有公告的发出日，公告发没发只看待发的标记还在不在。 */
    private long old(ParamChangeStore store, String objectKey, ParamChangeStatus status, int announceDays,
            LocalDateTime effectiveAt, ParamNotice.Kind notice, LocalDateTime reviewedAt) {
        long id = ++nextId;
        store.insert(ParamChange.builder().changeId(id).changeNo("CHG-20261123-" + (id % 100)).paramType(TYPE)
                .objectKey(objectKey).objectName("对象 " + objectKey).beforeValue("5").afterValue("4")
                .beforeLabel("5 家").afterLabel("4 家").direction(ChangeDirection.LOOSEN).reason("原因")
                .effectiveMode(effectiveAt == null ? EffectiveMode.ON_APPROVAL : EffectiveMode.AT_TIME)
                .effectiveAt(effectiveAt).announceDays(announceDays).reviewRequired(reviewedAt != null
                        || status == ParamChangeStatus.IN_REVIEW)
                .status(status).submitter(ALICE).submittedAt(T0.minusDays(20)).build(), notice);
        if (reviewedAt != null) {
            admin.update("UPDATE " + tables.change() + " SET reviewer_id = ?, reviewer_account = ?, "
                    + "reviewer_name = ?, reviewed_at = ? WHERE change_id = ?", BOB.id(), BOB.account(), BOB.name(),
                    reviewedAt, id);
        }
        return id;
    }

    @Test
    void 老的变更补上公告的发出日_发过的记成发过_没发的留给定时任务到发出日再发_不公告的不动_再跑一遍不变() {
        ParamChangeStore store = tables.changeStore(bizJdbc);
        LocalDateTime reviewed = T0.minusDays(2);
        long sent = old(store, "disclosure.k", ParamChangeStatus.PENDING_EFFECTIVE, 7, T0.plusDays(10), null,
                reviewed);
        long unsent = old(store, "disclosure.nMin", ParamChangeStatus.PENDING_EFFECTIVE, 7, T0.plusDays(10),
                ParamNotice.Kind.ANNOUNCEMENT, reviewed);
        long inReview = old(store, "disclosure.dominance1", ParamChangeStatus.IN_REVIEW, 10, T0.plusDays(30),
                ParamNotice.Kind.REVIEW_PENDING, null);
        long effective = old(store, "disclosure.dominance2", ParamChangeStatus.EFFECTIVE, 7, T0.minusDays(1), null,
                T0.minusDays(9));
        long noReview = old(store, "ingest.batchMaxRows", ParamChangeStatus.PENDING_EFFECTIVE, 7, T0.plusDays(10),
                null, null);
        long noAnnounce = old(store, "price.kPrice", ParamChangeStatus.PENDING_EFFECTIVE, 0, T0.plusDays(2), null,
                reviewed);
        long withdrawn = old(store, "disclosure.rollupMinStandalone", ParamChangeStatus.WITHDRAWN, 7,
                T0.plusDays(10), null, reviewed);
        long onApproval = old(store, "disclosure.minBackfillBatch", ParamChangeStatus.IN_REVIEW, 0, null,
                ParamNotice.Kind.REVIEW_PENDING, null);
        Map<String, Object> noAnnounceBefore = row(noAnnounce);
        Map<String, Object> onApprovalBefore = row(onApproval);

        assertThat(ParamsItDb.runDataScript(ANNOUNCE_BACKFILL, "param_change", tables.change())).isEqualTo(6);

        // 复核通过以后公告已经发出去了的（标记清掉了）：发出日按新规则补，开始和发完的时刻按复核通过的时刻
        ParamChange sentChange = store.find(sent).orElseThrow();
        assertThat(sentChange.announceAt()).isEqualTo(T0.plusDays(3));
        assertThat(sentChange.announceStartedAt()).isEqualTo(reviewed);
        assertThat(sentChange.announcedAt()).isEqualTo(reviewed);
        // 公告还没发出去的（标记还在）：只补发出日
        ParamChange unsentChange = store.find(unsent).orElseThrow();
        assertThat(unsentChange.announceAt()).isEqualTo(T0.plusDays(3));
        assertThat(unsentChange.announceStartedAt()).isNull();
        assertThat(unsentChange.announcedAt()).isNull();
        assertThat(row(unsent).get("notice_pending")).isEqualTo("ANNOUNCEMENT");
        // 还在待复核的：只补发出日，待复核的标记不动
        ParamChange inReviewChange = store.find(inReview).orElseThrow();
        assertThat(inReviewChange.announceAt()).isEqualTo(T0.plusDays(20));
        assertThat(inReviewChange.announceStartedAt()).isNull();
        assertThat(row(inReview).get("notice_pending")).isEqualTo("REVIEW_PENDING");
        // 已经生效的：公告当年发过
        ParamChange effectiveChange = store.find(effective).orElseThrow();
        assertThat(effectiveChange.announceAt()).isEqualTo(T0.minusDays(8));
        assertThat(effectiveChange.announcedAt()).isEqualTo(T0.minusDays(9));
        // 不须复核的没有复核时刻：按提交的时刻
        ParamChange noReviewChange = store.find(noReview).orElseThrow();
        assertThat(noReviewChange.announceStartedAt()).isEqualTo(T0.minusDays(20));
        assertThat(noReviewChange.announcedAt()).isEqualTo(T0.minusDays(20));
        // 已经撤回的：只补发出日，不记发过（之后不会再有什么事发生在它身上）
        ParamChange withdrawnChange = store.find(withdrawn).orElseThrow();
        assertThat(withdrawnChange.announceAt()).isEqualTo(T0.plusDays(3));
        assertThat(withdrawnChange.announceStartedAt()).isNull();
        // 不公告的两条一个字段都没动；天数是 0、没有关闭原因的老数据不算“关闭了提前公告”
        assertThat(row(noAnnounce)).isEqualTo(noAnnounceBefore);
        assertThat(row(onApproval)).isEqualTo(onApprovalBefore);
        assertThat(store.find(noAnnounce).orElseThrow().announceOff()).isFalse();

        // 再跑一遍：一行也不改
        List<Map<String, Object>> afterFirstRun = admin.queryForList("SELECT * FROM " + tables.change()
                + " ORDER BY change_id");
        assertThat(ParamsItDb.runDataScript(ANNOUNCE_BACKFILL, "param_change", tables.change())).isZero();
        assertThat(admin.queryForList("SELECT * FROM " + tables.change() + " ORDER BY change_id"))
                .isEqualTo(afterFirstRun);

        // 程序认得补过的数据：没发的公告没到发出日找不到，到了发出日找得到
        assertThat(store.findNoticePending(T0.plusDays(3).minusSeconds(1), 100))
                .extracting(pending -> pending.change().changeId()).containsExactlyInAnyOrder(inReview, onApproval);
        assertThat(store.findNoticePending(T0.plusDays(3), 100))
                .filteredOn(pending -> pending.kind() == ParamNotice.Kind.ANNOUNCEMENT)
                .extracting(pending -> pending.change().changeId()).containsExactly(unsent);
        // 发过公告的在生效前撤销：记上公告作废；没发过的不记
        assertThat(store.requestCancel(sent, ALICE, T0, "不调了")).isTrue();
        assertThat(store.approveCancel(sent, BOB, T0.plusHours(1), null)).isTrue();
        assertThat(row(sent).get("notice_pending")).isEqualTo("ANNOUNCE_VOID");
        assertThat(store.requestCancel(unsent, ALICE, T0, "不调了")).isTrue();
        assertThat(store.approveCancel(unsent, BOB, T0.plusHours(1), null)).isTrue();
        assertThat(row(unsent).get("notice_pending")).isNull();
    }
}
