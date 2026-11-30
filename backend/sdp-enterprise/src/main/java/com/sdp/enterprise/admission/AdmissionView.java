package com.sdp.enterprise.admission;

import java.util.List;

/**
 * 一份申请连同最近一次申报的经营大类（主营的在最前），大类在不在受理范围内是现问的。
 */
public record AdmissionView(AdmissionApplication application, List<EvaluatedCategory> categories) {

    public AdmissionView {
        categories = List.copyOf(categories);
    }
}
