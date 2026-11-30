package com.sdp.masterdata.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 归一回补的适用范围（PRD 08 第 1.7 节“历史回补”一组的最后两行、MD-42）：哪些进回补批次，哪些照旧。
 */
class HistoryRulesTest {

    private static ChangeOp op(ChangeOpKind kind, Map<String, Object> body) {
        return new ChangeOp(kind, body);
    }

    @Test
    void 在范围内的只有统计维度模块记成回补的那三类_清单新增规格_登记别名_对照表新增写法() {
        for (ChangeOpKind kind : List.of(ChangeOpKind.STD_VALUE_ADD, ChangeOpKind.ALIAS_ADD,
                ChangeOpKind.DN_ENTRY_ADD)) {
            HistoryTreatment treatment = HistoryRules.treatmentOf(op(kind, Map.of()), HistoryHandling.BACKFILL);
            assertThat(treatment).as(kind.name()).isEqualTo(HistoryTreatment.BACKFILL_BATCH);
            assertThat(treatment.inBackfillScope()).isTrue();
        }
    }

    @Test
    void 取值表新增取值和等价写法_启停_合并组_分段_理论重量不在范围内_照旧可以申请重算() {
        for (ChangeOpKind kind : List.of(ChangeOpKind.STD_VALUE_ADD, ChangeOpKind.ALIAS_ADD,
                ChangeOpKind.STD_VALUE_STATUS, ChangeOpKind.ALIAS_REMOVE, ChangeOpKind.DN_ENTRY_REMOVE,
                ChangeOpKind.MERGE_GROUP_SAVE, ChangeOpKind.MERGE_GROUP_DISSOLVE, ChangeOpKind.BAND_PUBLISH,
                ChangeOpKind.THEORY_WEIGHT_SAVE)) {
            HistoryTreatment treatment = HistoryRules.treatmentOf(op(kind, Map.of()), HistoryHandling.RECALC);
            assertThat(treatment).as(kind.name()).isEqualTo(HistoryTreatment.RECALC_ON_REQUEST);
            assertThat(treatment.inBackfillScope()).as(kind.name()).isFalse();
        }
    }

    @Test
    void 统计维度的操作只认变更日志里的标记_不涉及和不移出也都不在范围内() {
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.CANDIDATE_DROP, Map.of()), HistoryHandling.NONE))
                .isEqualTo(HistoryTreatment.NONE);
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.THEORY_WEIGHT_SAVE, Map.of()), HistoryHandling.KEEP))
                .isEqualTo(HistoryTreatment.NO_RECALC);
        assertThatThrownBy(() -> HistoryRules.treatmentOf(op(ChangeOpKind.ALIAS_ADD, Map.of()), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 标准化深度提升后整层开放的回补不在范围内_按原规则() {
        HistoryTreatment treatment = HistoryRules.treatmentOf(
                op(ChangeOpKind.PRODUCT_UPDATE, Map.of("productId", 1, "depth", 5)), null);
        assertThat(treatment).isEqualTo(HistoryTreatment.LAYER_OPEN);
        assertThat(treatment.inBackfillScope()).isFalse();
    }

    @Test
    void 品类树材质厂家品牌的操作都不在范围内() {
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.PRODUCT_UPDATE,
                Map.of("productId", 1, "dim2", Map.of("type", "KG"))), null)).isEqualTo(HistoryTreatment.NEVER_RECALC);
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.PRODUCT_UPDATE,
                Map.of("productId", 1, "templateCode", "PIPE")), null)).isEqualTo(HistoryTreatment.NO_RECALC);
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.PRODUCT_UPDATE, Map.of("productId", 1, "name", "x")),
                null)).isEqualTo(HistoryTreatment.NONE);
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.PRODUCT_MOVE, Map.of()), null))
                .isEqualTo(HistoryTreatment.NO_RECALC);
        assertThat(HistoryRules.treatmentOf(op(ChangeOpKind.CATEGORY_UPDATE,
                Map.of("categoryId", 1, "status", "DISABLED")), null)).isEqualTo(HistoryTreatment.NO_RECALC);
        Set<ChangeOpKind> rest = EnumSet.allOf(ChangeOpKind.class);
        rest.removeIf(kind -> kind.dimension() || kind == ChangeOpKind.PRODUCT_UPDATE
                || kind == ChangeOpKind.PRODUCT_MOVE);
        for (ChangeOpKind kind : rest) {
            HistoryTreatment treatment = HistoryRules.treatmentOf(op(kind, Map.of()), null);
            assertThat(treatment).as(kind.name()).isEqualTo(HistoryTreatment.NONE);
            assertThat(treatment.inBackfillScope()).isFalse();
        }
    }

    @Test
    void 只有进入归一回补批次这一种算在范围内() {
        for (HistoryTreatment treatment : HistoryTreatment.values()) {
            assertThat(treatment.inBackfillScope()).as(treatment.name())
                    .isEqualTo(treatment == HistoryTreatment.BACKFILL_BATCH);
            assertThat(HistoryRules.describe(treatment)).isNotBlank();
        }
    }

    @Test
    void 一张单取最要紧的那一种() {
        assertThat(HistoryRules.overall(List.of())).isEqualTo(HistoryTreatment.NONE);
        assertThat(HistoryRules.overall(List.of(HistoryTreatment.NONE, HistoryTreatment.NO_RECALC)))
                .isEqualTo(HistoryTreatment.NO_RECALC);
        assertThat(HistoryRules.overall(List.of(HistoryTreatment.RECALC_ON_REQUEST, HistoryTreatment.NEVER_RECALC)))
                .isEqualTo(HistoryTreatment.RECALC_ON_REQUEST);
        assertThat(HistoryRules.overall(List.of(HistoryTreatment.RECALC_ON_REQUEST, HistoryTreatment.BACKFILL_BATCH,
                HistoryTreatment.LAYER_OPEN))).isEqualTo(HistoryTreatment.BACKFILL_BATCH);
    }
}
