package com.sdp.enterprise.listing;

/** 上架审核的结论。枚举名会写进数据库，定了以后不要改。 */
public enum ReviewConclusion {

    APPROVE("通过", ListingTransition.APPROVE),
    REJECT("驳回", ListingTransition.REJECT);

    private final String label;
    private final ListingTransition transition;

    ReviewConclusion(String label, ListingTransition transition) {
        this.label = label;
        this.transition = transition;
    }

    /** 通知里的说法，在通知事件登记的词表里。 */
    public String label() {
        return label;
    }

    public ListingTransition transition() {
        return transition;
    }
}
