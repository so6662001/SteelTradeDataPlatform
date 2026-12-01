package com.sdp.access.rule;

import java.util.List;
import java.util.Objects;

/**
 * 一个上传条件：只上传（或排除）某个维度上符合某种运算的数据。
 *
 * @param values 取值，都是文字。{@link UploadRuleDim.Kind#VALUES}、{@link UploadRuleDim.Kind#REGIONS} 是一组编码；
 *               {@link UploadRuleDim.Kind#DATE} 是一个 yyyy-MM-dd 的日期；{@link UploadRuleDim.Kind#THRESHOLD} 是一个数；
 *               {@link UploadRuleDim.Kind#RANGE} 是两个数（下限含、上限不含）
 * @param labels 给人看的名称，和 values 一一对应（大类名称、品牌名称这些）；没有名称的维度为空列表。不参与判定，也不算进内容指纹
 */
public record UploadRuleCondition(UploadRuleMode mode, UploadRuleDim dim, UploadRuleOp op, List<String> values,
                                  List<String> labels) {

    public UploadRuleCondition {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(dim, "dim");
        Objects.requireNonNull(op, "op");
        values = List.copyOf(values);
        labels = labels == null ? List.of() : List.copyOf(labels);
    }

    public UploadRuleCondition(UploadRuleMode mode, UploadRuleDim dim, UploadRuleOp op, List<String> values) {
        this(mode, dim, op, values, List.of());
    }

    /** 判定上是不是同一个条件：条件类型、维度、运算、取值都一样（名称不算）。 */
    public boolean sameAs(UploadRuleCondition other) {
        return mode == other.mode && dim == other.dim && op == other.op && values.equals(other.values);
    }
}
