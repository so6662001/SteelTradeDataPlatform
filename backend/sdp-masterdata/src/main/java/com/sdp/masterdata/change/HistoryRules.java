package com.sdp.masterdata.change;

import com.sdp.masterdata.dimension.DimensionChangeLogEntry.HistoryHandling;
import java.util.Collection;
import java.util.Comparator;

/**
 * 一个操作生效以后历史数据怎么办，以及它在不在归一回补的适用范围内（PRD 08 第 1.7 节“历史回补”一组的最后两行、MD-42）。
 * 是明确的分类规则，纯函数：
 * <ul>
 *   <li><b>在范围内</b>（进归一回补批次）：规格归一引起的历史回补——标准规格清单新增规格、给标准规格登记别名或等价写法
 *       （待归一写法经处理）、公称口径与外径对照表新增公称口径或写法。统计维度模块生效时在变更日志里把它们记成
 *       {@code BACKFILL}，这里只认这个标记，不另外猜。</li>
 *   <li><b>不在范围内，照旧</b>：标准化深度提升后整层开放的回补（MD-11，按原规则）；清单、合并组、取值表变更后的重算
 *       （启停、去掉别名、合并组、取值表新增取值和等价写法、分段发布、公斤段理论重量：默认不重算，可以申请重算，PV-91、PV-128）；
 *       第二维度类型改了的不能重算；品名改归、大类启停不重算；其余的不涉及历史数据。
 *       数据池成员变更、待映射数据映射后的回补、补传和更正后的重算不是主数据变更，不经过这里。</li>
 * </ul>
 */
public final class HistoryRules {

    private HistoryRules() {
    }

    /**
     * @param op          操作
     * @param dimHandling 统计维度的操作生效（或试做）时变更日志里记的“历史怎么办”；别的操作给 null
     */
    public static HistoryTreatment treatmentOf(ChangeOp op, HistoryHandling dimHandling) {
        if (op.kind().dimension()) {
            if (dimHandling == null) {
                throw new IllegalArgumentException("统计维度的操作要给变更日志里的历史处理方式");
            }
            return switch (dimHandling) {
                case BACKFILL -> HistoryTreatment.BACKFILL_BATCH;
                case RECALC -> HistoryTreatment.RECALC_ON_REQUEST;
                case KEEP -> HistoryTreatment.NO_RECALC;
                case NONE -> HistoryTreatment.NONE;
            };
        }
        return switch (op.kind()) {
            case PRODUCT_UPDATE -> {
                if (op.body().get("depth") != null) {
                    yield HistoryTreatment.LAYER_OPEN;
                }
                if (op.body().get("dim2") != null) {
                    yield HistoryTreatment.NEVER_RECALC;
                }
                yield op.body().get("templateCode") != null ? HistoryTreatment.NO_RECALC : HistoryTreatment.NONE;
            }
            case PRODUCT_MOVE -> HistoryTreatment.NO_RECALC;
            case CATEGORY_UPDATE -> op.body().get("status") != null ? HistoryTreatment.NO_RECALC
                    : HistoryTreatment.NONE;
            default -> HistoryTreatment.NONE;
        };
    }

    /** 一张变更单取各个操作里最要紧的那一种；没有操作时是不涉及。 */
    public static HistoryTreatment overall(Collection<HistoryTreatment> treatments) {
        return treatments.stream().max(Comparator.naturalOrder()).orElse(HistoryTreatment.NONE);
    }

    /** 给人看的说明。 */
    public static String describe(HistoryTreatment treatment) {
        return switch (treatment) {
            case NONE -> "不涉及历史数据";
            case NO_RECALC -> "历史数据不重算，生效日期之前的仍按原来的口径展示";
            case NEVER_RECALC -> "第二维度的类型改了，历史数据一律不按新类型重算";
            case RECALC_ON_REQUEST -> "历史数据默认不重算；可以申请按新方案重算";
            case LAYER_OPEN -> "标准化深度调整后整层开放的回补按原规则处理，不进归一回补批次";
            case BACKFILL_BATCH -> "生效日及以后的业务日期按新规则归一；历史数据不立即回补，复核通过后进入归一回补批次，"
                    + "到回补生效日逐个历史格子判定";
        };
    }
}
