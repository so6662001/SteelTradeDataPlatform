package com.sdp.enterprise.qualification;

import java.util.List;

/**
 * 可见范围“集团主体取并集”（AUTH-13，已确认 N-80）要问的两件事：这家企业和哪些企业同属一个购买主体；
 * 这个购买主体下有哪些成员企业。
 *
 * <p>默认的实现问购买主体和成员关系（{@link BuyerGroupLookup}，业务后台用）。
 * 读不到购买主体那几张表的应用登记自己的实现；只把自己算进去是更严的做法（范围只会少，不会多）。
 */
public interface QualificationGroupLookup {

    /** 和这家企业同属一个购买主体的全部企业，含它自己。它还没有购买主体时只有它自己。 */
    List<Long> membersWith(long enterpriseId);

    /** 这个购买主体下现在的成员企业，含本部。没有这个购买主体是空的。 */
    List<Long> membersOf(long buyerId);
}
