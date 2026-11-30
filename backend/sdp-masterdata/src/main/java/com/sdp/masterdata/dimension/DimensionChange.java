package com.sdp.masterdata.dimension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * 对统计维度、分段与取值表的一个改动。交给 {@link DimensionChangeService} 校验和生效。
 *
 * <p>MD-40 待归一队列的几种处理方式对应到这里：新增为标准规格是 {@link AddStdValue}；对到已有的标准规格、
 * 确认按公称口径还是按外径处理（可以只对一家企业）是 {@link AddAlias}；登记为某个公称口径的外径写法是 {@link AddDnEntry}。
 * 这几种带上 {@code fromPending}（或 {@code pendingText}）就在变更日志里记成“对待归一写法的处理”。
 * “忽略”不改任何数据，待归一队列自己记（队列在 T-M1-05、M2）。
 */
public sealed interface DimensionChange {

    /**
     * 标准规格清单新增规格、标准取值表新增取值（MD-26、MD-34）。同样写法的候选取值已经在表里时，就是把它转成已启用（候选入表，MD-27）。
     *
     * @param productId       品名
     * @param dimId           维度
     * @param value           规格的写法或取值的数：按这个维度的归一方式校验并整理成标准写法
     * @param displayName     显示的写法；null 时按标准写法（数值按 2.0 这样的写法）
     * @param pendingText     是对待归一队列里哪一种写法的处理；不是时为 null
     * @param enterpriseCount 评审时近一段时间上传过它的企业数，只记进变更日志；没有统计时为 null
     */
    record AddStdValue(long productId, long dimId, String value, String displayName, String pendingText,
                       Integer enterpriseCount) implements DimensionChange {
    }

    /**
     * 登记一个候选取值（MD-27）：上传里出现了取值表以外的数值。只有标准取值表的维度能登记；
     * 管材的规格对不上清单的不进候选，进待归一队列（MD-34）。
     */
    record RegisterCandidate(long productId, long dimId, String value) implements DimensionChange {
    }

    /** 忽略一个候选取值：从表里去掉。以后上传里再出现，可以再登记。 */
    record DropCandidate(long valueId) implements DimensionChange {
    }

    /** 启用或停用一个标准规格、标准取值。已在合并组里的规格，停用前先调整合并组（需求 10.7）。 */
    record SetStdValueStatus(long valueId, boolean enabled) implements DimensionChange {
    }

    /**
     * 给一个标准取值登记别名或等价写法。
     *
     * @param valueId      对到哪个标准取值
     * @param aliasText    写法
     * @param enterpriseId 只对哪家企业起作用；0 是全部企业
     * @param fromPending  是不是对待归一队列里这种写法的处理
     */
    record AddAlias(long valueId, String aliasText, long enterpriseId, boolean fromPending)
            implements DimensionChange {
    }

    /** 去掉一个别名。去掉以后这种写法的新数据不再自动归一。 */
    record RemoveAlias(long aliasId) implements DimensionChange {
    }

    /**
     * 公称口径与外径对照表新增一行（MD-38）：新的公称口径（给它的标准外径）、企业常报的外径写法、英制或俗称。
     *
     * @param dnCode      公称口径，如 DN50
     * @param kind        标准外径、外径写法、英制或俗称
     * @param text        外径的数，或者叫法
     * @param fromPending 是不是对待归一队列里这种写法的处理
     */
    record AddDnEntry(String dnCode, DnEntry.Kind kind, String text, boolean fromPending)
            implements DimensionChange {
    }

    /** 对照表去掉一种外径写法或叫法。标准外径不能去掉。 */
    record RemoveDnEntry(long mapId) implements DimensionChange {
    }

    /**
     * 新建或调整一个规格合并组（MD-37）。
     *
     * @param family  品名族
     * @param groupId 调整哪个组；新建时为 null
     * @param members 调整以后组里的全部规格
     */
    record SaveMergeGroup(DimDef.SpecNorm family, Long groupId, List<String> members) implements DimensionChange {

        public SaveMergeGroup {
            members = members == null ? List.of() : List.copyOf(members);
        }
    }

    /** 解散一个规格合并组。 */
    record DissolveMergeGroup(DimDef.SpecNorm family, long groupId) implements DimensionChange {
    }

    /**
     * 外径匹配容差调整了（需求 10.7、PRD 08 第 3.3 节）。容差的值在参数中心（ingest.outerDiameterToleranceMm），
     * 这里不改它：校验新容差下对照表里不同公称口径的外径范围不重叠，生效时记一条归一规则的变更日志。
     * 调小时已经入库的数据不移出。
     *
     * @param previous 原来的容差，毫米
     * @param current  调整以后的容差，毫米
     */
    record AdjustTolerance(BigDecimal previous, BigDecimal current) implements DimensionChange {
    }

    /**
     * 分段字典发布一个新版本（MD-19）。只有分段披露的维度（建材、型材、其他品类）能发布。
     *
     * @param productId     品名
     * @param dimId         维度
     * @param kind          怎么分段
     * @param effectiveDate 生效日期
     * @param bands         各段，按显示的顺序
     */
    record PublishBandScheme(long productId, long dimId, BandScheme.Kind kind, LocalDate effectiveDate,
                             List<BandDraft> bands) implements DimensionChange {

        public PublishBandScheme {
            bands = bands == null ? List.of() : List.copyOf(bands);
        }
    }

    /**
     * 要发布的一段。
     *
     * @param name    显示名称
     * @param lower   数值段的下界（含）；开口的首段为 null。上界不用给：就是比它大的最小的那个下界（PV-79 左闭右开、互不重叠、覆盖全部）
     * @param members 按规格归组时这一段里的规格；数值段给空的
     */
    record BandDraft(String name, BigDecimal lower, List<String> members) {

        public BandDraft {
            members = members == null ? List.of() : List.copyOf(members);
        }
    }

    /**
     * 保存一个型号的理论重量（MD-21）：没有就新增，有就修改。
     *
     * @param productId  品名，要是型材模板的
     * @param modelCode  型号
     * @param kgPerMeter 每米的理论重量，千克
     * @param standard   依据的标准；可以为 null
     */
    record SaveTheoryWeight(long productId, String modelCode, BigDecimal kgPerMeter, String standard)
            implements DimensionChange {
    }
}
