package com.sdp.access.rule;

import com.sdp.access.AccessTime;
import com.sdp.access.rule.persistence.biz.JdbcUploadRuleStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 上传条件规则的只读入口：某一刻执行的是哪个版本，以及拿它过滤一批上传来的数据（US-S02）。
 * 不看登录态、不留痕、不改任何数据；企业标识由调用的一方给（网关从验签通过的应用上取）。
 *
 * <p>执行哪个版本只看生效时间：已保存、生效时间不晚于那一刻的最后一个版本。到期标状态的任务晚跑不影响这里；
 * 规则变更只影响生效后上传的数据（DN-26），所以过滤用的是平台收到这批数据的那一刻执行的版本，不看业务日期。
 * 从来没有设过规则的企业没有版本，全量上传。
 */
public class UploadRuleQueryService {

    private final JdbcUploadRuleStore versions;
    private final Clock clock;

    public UploadRuleQueryService(JdbcUploadRuleStore versions, Clock clock) {
        this.versions = versions;
        this.clock = clock;
    }

    /**
     * 过滤一批数据的结果。
     *
     * @param kept         留下的（顺序不变）
     * @param filtered     被规则过滤的条数。被过滤的数据调用方不许再往消息队列、归档、日志里放，只把这个数记进批次结果
     * @param undetermined 留下的里面，有几条是有条件判断不了的（见 {@link UploadRuleEvaluator}）
     * @param versionNo    用的是哪个版本；这家企业那一刻没有规则为 null
     */
    public record Filtered<T>(List<T> kept, int filtered, int undetermined, Integer versionNo) {

        public Filtered {
            kept = List.copyOf(kept);
        }
    }

    /**
     * 这一刻执行的版本。
     *
     * @param at 哪一刻（东八区）；null 是现在
     * @return 这家企业到这一刻还没有生效过任何版本时为空（全量上传）
     */
    public Optional<UploadRuleVersion> effectiveAt(long enterpriseId, UploadRuleDataType dataType, LocalDateTime at) {
        if (dataType == null) {
            throw new IllegalArgumentException("没有写明数据类型");
        }
        return versions.effectiveAt(enterpriseId, dataType, at == null ? AccessTime.now(clock) : at);
    }

    /**
     * 在写消息队列之前，拿收到这批数据时执行的规则过滤一遍（接入服务的二次过滤，US-S02 第 1 条）。一批只读一次库。
     *
     * @param dailySummary 这一批是不是销售日汇总记录；行级销售、库存快照是 false
     * @param receivedAt   平台收到这批数据的时间（东八区）
     * @param items        解析好的行
     * @param rowOf        从一行里取出判定要看的内容
     */
    public <T> Filtered<T> filter(long enterpriseId, UploadRuleDataType dataType, boolean dailySummary,
            LocalDateTime receivedAt, List<T> items, Function<T, UploadRuleRow> rowOf) {
        if (receivedAt == null || items == null || rowOf == null) {
            throw new IllegalArgumentException("没有写明收到数据的时间、数据或者取行内容的办法");
        }
        Optional<UploadRuleVersion> version = effectiveAt(enterpriseId, dataType, receivedAt);
        if (version.isEmpty() || version.get().conditions().isEmpty()) {
            return new Filtered<>(items, 0, 0, version.map(UploadRuleVersion::versionNo).orElse(null));
        }
        List<UploadRuleCondition> conditions = version.get().conditions();
        List<T> kept = new ArrayList<>(items.size());
        int undetermined = 0;
        for (T item : items) {
            UploadRuleEvaluator.Verdict verdict = UploadRuleEvaluator.evaluate(conditions, rowOf.apply(item),
                    dailySummary);
            if (verdict.kept()) {
                kept.add(item);
                undetermined += verdict.undetermined() ? 1 : 0;
            }
        }
        return new Filtered<>(kept, items.size() - kept.size(), undetermined, version.get().versionNo());
    }
}
