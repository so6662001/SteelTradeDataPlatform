package com.sdp.params.disclosure;

/** 分品类披露粒度的组件在 Spring 里的名字。测试要把存取换成临时表时，按这个名字登记自己的那一个。 */
public final class DisclosureParamBeans {

    /** disclosure_granularity、disclosure_granularity_version 的存取。 */
    public static final String GRANULARITY_STORE = "disclosureGranularityStore";

    private DisclosureParamBeans() {
    }
}
