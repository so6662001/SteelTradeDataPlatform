package com.sdp.enterprise.qualification;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 可见范围“集团主体取并集”（AUTH-13，已确认 N-80）要问的两件事：这家企业和哪些企业同属一个购买主体；
 * 这个购买主体下有哪些成员企业。运营的指标“已取得资格的厂家”按购买主体归并（PG-O03）另问一件：这些企业各自算在谁名下。
 *
 * <p>默认的实现问购买主体和成员关系（{@link BuyerGroupLookup}，业务后台用）。
 * 读不到购买主体那几张表的应用登记自己的实现；只把自己算进去是更严的做法（范围只会少，不会多）。
 */
public interface QualificationGroupLookup {

    /** 和这家企业同属一个购买主体的全部企业，含它自己。它还没有购买主体时只有它自己。 */
    List<Long> membersWith(long enterpriseId);

    /** 这个购买主体下现在的成员企业，含本部。没有这个购买主体是空的。 */
    List<Long> membersOf(long buyerId);

    /**
     * 这些企业各自算在哪个购买主体名下，用那个购买主体的本部企业的标识代表它：归并已生效的关联企业对应本部企业，
     * 别的（本部自己、没有被归并的、还没有购买主体的）对应它自己。待复核、已解除的归并不算。
     * 只用来数“归并以后有几个”，读出来的对应关系不出现在接口的返回里。
     *
     * @return 企业 → 代表它所在购买主体的本部企业，给了的企业都在结果里；这个实现不知道归并关系时为空（答不了，
     *         调用的一方不能把它当成“都没有归并”）
     */
    Optional<Map<Long, Long>> principalsOf(Collection<Long> enterpriseIds);
}
