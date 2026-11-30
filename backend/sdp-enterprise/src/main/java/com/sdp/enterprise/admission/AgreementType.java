package com.sdp.enterprise.admission;

/**
 * 协议的种类。下游准入只要求《数据授权协议》（AUTH-14、DN-01）；PRD 05 提到的数据服务协议、价格数据授权条款
 * 到用它们的任务再加。
 */
public enum AgreementType {

    DATA_AUTHORIZATION("数据授权协议");

    private final String label;

    AgreementType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
