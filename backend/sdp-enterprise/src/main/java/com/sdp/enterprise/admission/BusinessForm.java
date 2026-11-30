package com.sdp.enterprise.admission;

/**
 * 企业申报的企业类型（AUTH-14）：下游是经营平台受理品类的贸易、经销企业；
 * 加工企业、终端用户本版没有纳入，申请暂缓，等业务方决定（SM-03 的“暂缓”，待确认 N-82）。
 *
 * <p>和企业档案上的 {@code EnterpriseType}（厂家、关联贸易公司、贸易企业）不是一回事：那是运营认定的身份类型，
 * 这是企业申请时自己报的经营形态。
 */
public enum BusinessForm {

    TRADER("贸易、经销企业"),
    PROCESSOR("加工企业"),
    END_USER("终端用户");

    private final String label;

    BusinessForm(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
