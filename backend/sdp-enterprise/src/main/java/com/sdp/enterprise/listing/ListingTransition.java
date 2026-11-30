package com.sdp.enterprise.listing;

import java.util.Set;

/**
 * SM-05 状态图上的六条转换，一条不多一条不少（{@code ListingStateMachineTest} 读 PRD 原文逐条对）。
 *
 * <p>图上没有的都不允许：待审核期间企业不能改、不能撤回；未上架、已下架的不能直接变成已上架；
 * 已下架的不回到未上架，重新申请是“已下架 → 待审核”。
 */
public enum ListingTransition {

    /** 未上架 → 待审核。 */
    APPLY("选择上架方式并确认画像", ListingStatus.NOT_LISTED, ListingStatus.PENDING, Set.of(ListingActor.ENTERPRISE)),

    /** 待审核 → 已上架。 */
    APPROVE("运营审核通过", ListingStatus.PENDING, ListingStatus.LISTED, Set.of(ListingActor.OPERATOR)),

    /** 待审核 → 未上架。 */
    REJECT("审核不通过", ListingStatus.PENDING, ListingStatus.NOT_LISTED, Set.of(ListingActor.OPERATOR)),

    /** 已上架 → 已上架：确认以后立即生效，不再审核。 */
    CHANGE("变更上架方式或画像，重新确认", ListingStatus.LISTED, ListingStatus.LISTED, Set.of(ListingActor.ENTERPRISE)),

    /** 已上架 → 已下架：企业改为不上架（企业），企业退出板块（系统），运营下架（运营）。 */
    DELIST("企业改为不上架，或退出，或运营下架", ListingStatus.LISTED, ListingStatus.DELISTED,
            Set.of(ListingActor.ENTERPRISE, ListingActor.SYSTEM, ListingActor.OPERATOR)),

    /** 已下架 → 待审核。 */
    REAPPLY("重新申请上架", ListingStatus.DELISTED, ListingStatus.PENDING, Set.of(ListingActor.ENTERPRISE));

    private final String label;
    private final ListingStatus from;
    private final ListingStatus to;
    private final Set<ListingActor> actors;

    ListingTransition(String label, ListingStatus from, ListingStatus to, Set<ListingActor> actors) {
        this.label = label;
        this.from = from;
        this.to = to;
        this.actors = actors;
    }

    /** SM-05 状态图上这条边的说明。 */
    public String label() {
        return label;
    }

    public ListingStatus from() {
        return from;
    }

    public ListingStatus to() {
        return to;
    }

    /** 谁能触发。 */
    public Set<ListingActor> actors() {
        return actors;
    }
}
