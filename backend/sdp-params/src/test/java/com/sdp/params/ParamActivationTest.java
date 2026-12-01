package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static com.sdp.params.ParamTestKit.SUPER;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditActorType;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.params.EffectiveContent;
import com.sdp.common.params.ParamSnapshot;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.event.ParamChangeEventType;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 到时间生效、版本、历史版本，以及读参数的一方什么时候读到新值。 */
class ParamActivationTest {

    /** 拿“把 k 调大”当例子的用例很多：最小回补批量先放到 10，给 k 留出余地（见 withBackfillBatchHeadroom 的说明）。 */
    private final ParamTestKit kit = new ParamTestKit().withBackfillBatchHeadroom();
    private final CachedParamReader reader = new CachedParamReader(kit.effective.platform(), kit.paramClock,
            Duration.ZERO);
    private final StoredParamHistory history = new StoredParamHistory(kit.changes);

    /** 提交并复核通过一条 k 的变更，days 天后生效。 */
    private long approved(String value, int days) {
        long id = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.k", value, kit.now().plusDays(days), null))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(id, null));
        return id;
    }

    @Test
    void 生效时间到了才生效_之前读参数的一方读到的一直是旧值() {
        // 生效表里本来就有一条（最小回补批量的余地），修订号从它算起
        int revisionBefore = reader.fresh().revision();
        assertThat(reader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        long id = approved("6", 2);

        // 待复核、待生效的时候都读不到新值
        assertThat(reader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        kit.clock.set(ParamTestKit.START.plusDays(2).minusSeconds(1));
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(reader.fresh().intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(5);
        assertThat(reader.fresh().get(PlatformParams.DISCLOSURE_K).usingDefault()).isTrue();

        kit.clock.set(ParamTestKit.START.plusDays(2));
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        ParamSnapshot after = reader.fresh();
        assertThat(after.intValue(PlatformParams.DISCLOSURE_K)).isEqualTo(6);
        assertThat(after.get(PlatformParams.DISCLOSURE_K).versionNo()).isEqualTo(1);
        assertThat(after.get(PlatformParams.DISCLOSURE_K).usingDefault()).isFalse();
        assertThat(after.get(PlatformParams.DISCLOSURE_K).effectiveFrom()).isEqualTo(kit.now());
        assertThat(after.revision()).isEqualTo(revisionBefore + 1);

        ParamChange change = kit.changes.find(id).orElseThrow();
        assertThat(change.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(change.activatedAt()).isEqualTo(kit.now());
        assertThat(kit.eventTypes()).endsWith(ParamChangeEventType.ACTIVATED);
        assertThat(kit.events.get(kit.events.size() - 1).actorId()).isNull();
    }

    @Test
    void 新版本生效_版本号加一_原来的版本变成已被取代_历史版本都查得到() {
        long first = approved("6", 1);
        kit.clock.set(ParamTestKit.START.plusDays(1));
        kit.activator.activateDue();
        LocalDateTime firstAt = kit.now();

        long second = approved("7", 1);
        kit.clock.set(ParamTestKit.START.plusDays(2));
        kit.activator.activateDue();
        LocalDateTime secondAt = kit.now();

        ParamChange old = kit.changes.find(first).orElseThrow();
        assertThat(old.status()).isEqualTo(ParamChangeStatus.SUPERSEDED);
        assertThat(old.supersededAt()).isEqualTo(secondAt);
        assertThat(old.supersededBy()).isEqualTo(second);
        assertThat(old.versionNo()).isEqualTo(1);
        ParamChange current = kit.changes.find(second).orElseThrow();
        assertThat(current.status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
        assertThat(current.versionNo()).isEqualTo(2);
        assertThat(current.beforeValue()).isEqualTo("6");

        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k"))
                .contains(new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 2, "7", secondAt, second));

        List<EffectiveContent> versions = history.versions(PlatformParams.CHANGE_TYPE, "disclosure.k");
        assertThat(versions).containsExactly(
                new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 2, "7", secondAt, second),
                new EffectiveContent(PlatformParams.CHANGE_TYPE, "disclosure.k", 1, "6", firstAt, first));
    }

    @Test
    void 按时刻查当时生效的版本_历史考核期按当时的规则算靠它() {
        long first = approved("6", 1);
        kit.clock.set(ParamTestKit.START.plusDays(1));
        kit.activator.activateDue();
        long second = approved("7", 1);
        kit.clock.set(ParamTestKit.START.plusDays(2));
        kit.activator.activateDue();

        // 第一版生效之前：那时还没有任何版本（用的是默认值）
        assertThat(history.versionAt(PlatformParams.CHANGE_TYPE, "disclosure.k", ParamTestKit.START)).isEmpty();
        assertThat(history.versionAt(PlatformParams.CHANGE_TYPE, "disclosure.k", ParamTestKit.START.plusDays(1))
                .map(EffectiveContent::changeId)).contains(first);
        assertThat(history.versionAt(PlatformParams.CHANGE_TYPE, "disclosure.k",
                ParamTestKit.START.plusDays(2).minusNanos(1_000_000)).map(EffectiveContent::versionNo)).contains(1);
        assertThat(history.versionAt(PlatformParams.CHANGE_TYPE, "disclosure.k", ParamTestKit.START.plusDays(2))
                .map(EffectiveContent::changeId)).contains(second);
        assertThat(history.versionAt(PlatformParams.CHANGE_TYPE, "disclosure.k", ParamTestKit.START.plusDays(99))
                .map(EffectiveContent::value)).contains("7");
        assertThat(history.versions(PlatformParams.CHANGE_TYPE, "disclosure.nMin")).isEmpty();
    }

    @Test
    void 生效以后的版本不能改_内容和生效时刻不再变_要改只能出新版本() {
        long first = approved("6", 1);
        kit.clock.set(ParamTestKit.START.plusDays(1));
        kit.activator.activateDue();
        ParamChange frozen = kit.changes.find(first).orElseThrow();

        // 对已生效的变更再做什么都改不动它的内容
        kit.rejected(SUPER, () -> kit.service.approve(first, null), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(SUPER, () -> kit.service.reject(first, "x"), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(AUDITOR, () -> kit.service.withdraw(first), CommonErrorCode.STATE_CONFLICT);
        kit.rejected(AUDITOR, () -> kit.service.cancel(first, "x"), CommonErrorCode.STATE_CONFLICT);
        assertThat(kit.activator.activate(first)).isFalse();

        // 出了新版本以后，第一版的内容、版本号、生效时刻还是原样，只是状态变成已被取代
        approved("7", 1);
        kit.clock.set(ParamTestKit.START.plusDays(2));
        kit.activator.activateDue();
        ParamChange later = kit.changes.find(first).orElseThrow();
        assertThat(later.afterValue()).isEqualTo(frozen.afterValue());
        assertThat(later.versionNo()).isEqualTo(frozen.versionNo());
        assertThat(later.activatedAt()).isEqualTo(frozen.activatedAt());
        assertThat(later.status()).isEqualTo(ParamChangeStatus.SUPERSEDED);
    }

    @Test
    void 生效是系统做的_留痕里的主体是系统任务_带着前后的内容() {
        approved("6", 1);
        kit.audit.clear();
        kit.clock.set(ParamTestKit.START.plusDays(1));
        kit.activator.activateDue();

        List<InMemoryAuditLogger.Row> rows = kit.audit.rows();
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome)
                .containsExactly(AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        InMemoryAuditLogger.Row row = rows.get(0);
        assertThat(row.actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(row.actor().name()).isEqualTo(ParamActivator.TASK_NAME);
        assertThat(row.event().summary()).isEqualTo("变更到时间生效：平台参数“单元格最小贡献企业数”");
        assertThat(row.event().refNo()).isEqualTo("CHG-20261123-01");
        assertThat(row.event().before().asMap()).containsEntry("content", "5");
        assertThat(row.event().after().asMap()).containsEntry("content", "6").containsEntry("status", "EFFECTIVE");
    }

    @Test
    void 留痕写不进去_这一轮不生效_下一轮再试() {
        long id = approved("6", 1);
        kit.clock.set(ParamTestKit.START.plusDays(1));
        kit.audit.failWrites(true);
        assertThat(kit.activator.activateDue()).isZero();
        assertThat(kit.changes.find(id).orElseThrow().status()).isEqualTo(ParamChangeStatus.PENDING_EFFECTIVE);
        assertThat(kit.effective.platform().find(PlatformParams.CHANGE_TYPE, "disclosure.k")).isEmpty();

        kit.audit.failWrites(false);
        assertThat(kit.activator.activateDue()).isEqualTo(1);
        assertThat(kit.changes.find(id).orElseThrow().status()).isEqualTo(ParamChangeStatus.EFFECTIVE);
    }

    @Test
    void 一轮里有多条到时间的_先到的先生效_一条出错不影响别的() {
        int revisionBefore = reader.fresh().revision();
        long k = approved("6", 2);
        long nMin = kit.as(AUDITOR, () -> kit.service.submit(
                kit.platform("disclosure.nMin", "25", kit.now().plusDays(1), null))).change().changeId();
        kit.as(SUPER, () -> kit.service.approve(nMin, null));
        kit.clock.set(ParamTestKit.START.plusDays(3));

        assertThat(kit.activator.activateDue()).isEqualTo(2);
        List<Long> order = kit.events.stream().filter(event -> event.type() == ParamChangeEventType.ACTIVATED)
                .map(event -> event.changeId()).toList();
        assertThat(order).containsExactly(nMin, k);
        assertThat(reader.fresh().revision()).isEqualTo(revisionBefore + 2);
    }

    @Test
    void 规则型变更也留版本_读的一方读到的是此刻生效的那一版() {
        StoredEffectiveContentReader rules = new StoredEffectiveContentReader(kit.effective);
        assertThat(rules.current(ParamTestKit.GateRule.CODE, "default")).isEmpty();

        long first = kit.as(ParamTestKit.OPERATOR, () -> kit.service.submit(kit.gateRule("{\"v\":1}")))
                .change().changeId();
        assertThat(rules.current(ParamTestKit.GateRule.CODE, "default")).isEmpty();
        kit.as(AUDITOR, () -> kit.service.approve(first, null));
        Optional<EffectiveContent> v1 = rules.current(ParamTestKit.GateRule.CODE, "default");
        assertThat(v1.orElseThrow().value()).isEqualTo("{\"v\":1}");
        assertThat(v1.orElseThrow().versionNo()).isEqualTo(1);

        kit.clock.advance(Duration.ofHours(1));
        long second = kit.as(ParamTestKit.OPERATOR, () -> kit.service.submit(kit.gateRule("{\"v\":2}")))
                .change().changeId();
        assertThat(kit.changes.find(second).orElseThrow().beforeValue()).isEqualTo("{\"v\":1}");
        kit.as(AUDITOR, () -> kit.service.approve(second, null));
        assertThat(rules.current(ParamTestKit.GateRule.CODE, "default").orElseThrow().versionNo()).isEqualTo(2);
        assertThat(history.versions(ParamTestKit.GateRule.CODE, "default")).extracting(EffectiveContent::value)
                .containsExactly("{\"v\":2}", "{\"v\":1}");
    }
}
