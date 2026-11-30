package com.sdp.enterprise.admission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 企业提交准入申请时填的内容。申请的是哪家企业、谁提交的不在这里，取自登录态。
 *
 * @param categories        申报的经营大类，至少一个，正好一个主营（DN-129）
 * @param businessForm      企业类型
 * @param regionCode        所在地的行政区划代码，可以不填
 * @param steelScaleTier    规模档（钢材）的档位编码，可以不填；申报了钢材大类才能填
 * @param nonSteelScaleTier 规模档（非钢材）的档位编码，可以不填；申报了非钢材大类才能填
 */
public record AdmissionSubmission(List<DeclaredCategory> categories, BusinessForm businessForm, String regionCode,
        String steelScaleTier, String nonSteelScaleTier) {

    public AdmissionSubmission {
        // 不用 List.copyOf：里面混了 null 的要留给 AdmissionRules 按“格式不对”拒绝，不在这里抛空指针
        categories = categories == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(categories));
    }
}
