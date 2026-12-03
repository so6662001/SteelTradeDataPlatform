package com.sdp.params;

import static com.sdp.params.ParamTestKit.AUDITOR;
import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.params.PlatformParams;
import com.sdp.common.params.ReviewableChangeType;
import com.sdp.params.ParamViews.ChangeView;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 变更单带着影响说明时留痕里记什么（T-M4-25）：提交时算出的受影响对象记个数和编码；
 * 生效时实际跟着改了哪些另记，和提交时的清单可以不一样。
 */
class ParamAuditImpactTest {

    private static final String K = "disclosure.k";

    private static ParamChangeImpact impact(String... objectKeys) {
        return new ParamChangeImpact(List.of(objectKeys).stream()
                .map(key -> new ParamChangeImpact.Item(key, key + " 的名称", "TEN_DAY", "旬", "MONTH", "月")).toList());
    }

    private static ParamTestKit kitWith(ParamChangeImpact atSubmit) {
        ParamChangeFollowUp followUp = new ParamChangeFollowUp() {
            @Override
            public boolean appliesTo(String paramType, String objectKey) {
                return PlatformParams.CHANGE_TYPE.equals(paramType) && K.equals(objectKey);
            }

            @Override
            public ParamChangeImpact impactAtSubmit(String objectKey, String beforeValue, String afterValue) {
                return atSubmit;
            }

            @Override
            public ParamChangeImpact onActivated(ParamChange change, int versionNo, LocalDateTime now) {
                return null;
            }
        };
        ParamTestKit kit = new ParamTestKit(new InMemoryParamChangeStore(),
                new EffectiveStores(new InMemoryParamEffectiveStore(), new InMemoryParamEffectiveStore()),
                ParamTestKit.noTransaction(), 1000L, built -> List.of(followUp));
        return kit.withBackfillBatchHeadroom();
    }

    private static Map<String, String> submitAudit(ParamTestKit kit) {
        List<InMemoryAuditLogger.Row> rows = kit.audit.rows().stream()
                .filter(row -> row.outcome() == AuditOutcome.SUCCESS && K.equals(row.event().objectId())).toList();
        assertThat(rows).hasSize(1);
        return rows.get(0).event().after().asMap();
    }

    @Test
    void 提交的留痕记受影响对象的个数和编码_空清单记零个_没有影响说明的不记() {
        ParamTestKit two = kitWith(impact("PIPE", "MEDIUM_PLATE"));
        ChangeView view = two.as(AUDITOR, () -> two.service.submit(two.platformNow(K, "6")));
        assertThat(view.change().impact()).isEqualTo(impact("PIPE", "MEDIUM_PLATE").toJson());
        assertThat(submitAudit(two)).containsEntry(ParamAudit.IMPACT_COUNT, "2")
                .containsEntry(ParamAudit.IMPACT_OBJECTS, "PIPE,MEDIUM_PLATE");

        ParamTestKit none = kitWith(ParamChangeImpact.none());
        none.as(AUDITOR, () -> none.service.submit(none.platformNow(K, "6")));
        assertThat(submitAudit(none)).containsEntry(ParamAudit.IMPACT_COUNT, "0")
                .doesNotContainKey(ParamAudit.IMPACT_OBJECTS);

        ParamTestKit absent = kitWith(null);
        ChangeView plain = absent.as(AUDITOR, () -> absent.service.submit(absent.platformNow(K, "6")));
        assertThat(plain.change().impact()).isNull();
        assertThat(submitAudit(absent)).doesNotContainKeys(ParamAudit.IMPACT_COUNT, ParamAudit.IMPACT_OBJECTS,
                ParamAudit.FOLLOW_UP_COUNT, ParamAudit.FOLLOW_UP_OBJECTS);
    }

    @Test
    void 生效的留痕另记实际跟着改了哪些_和提交时的清单可以不一样() {
        ParamTestKit kit = kitWith(impact("PIPE", "MEDIUM_PLATE"));
        ParamChange change = kit.as(AUDITOR, () -> kit.service.submit(kit.platformNow(K, "6"))).change();
        ReviewableChangeType type = kit.registry.require(PlatformParams.CHANGE_TYPE);

        Map<String, String> after = ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, 1, null,
                impact("MEDIUM_PLATE", "SECTION_STEEL", "SPECIAL_STEEL")).asMap();
        assertThat(after).containsEntry(ParamAudit.IMPACT_COUNT, "2")
                .containsEntry(ParamAudit.IMPACT_OBJECTS, "PIPE,MEDIUM_PLATE")
                .containsEntry(ParamAudit.FOLLOW_UP_COUNT, "3")
                .containsEntry(ParamAudit.FOLLOW_UP_OBJECTS, "MEDIUM_PLATE,SECTION_STEEL,SPECIAL_STEEL")
                .containsEntry("versionNo", "1");

        // 生效时一个都没有跟着改：记零个；这种变更本来就不带着别的对象改的：不记
        assertThat(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, 1, null, ParamChangeImpact.none())
                .asMap()).containsEntry(ParamAudit.FOLLOW_UP_COUNT, "0")
                .doesNotContainKey(ParamAudit.FOLLOW_UP_OBJECTS);
        assertThat(ParamAudit.after(type, change, ParamChangeStatus.EFFECTIVE, 1, null, null).asMap())
                .doesNotContainKeys(ParamAudit.FOLLOW_UP_COUNT, ParamAudit.FOLLOW_UP_OBJECTS);
    }
}
