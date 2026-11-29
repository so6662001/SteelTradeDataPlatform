package com.sdp.enterprise.buyer;

import java.time.LocalDateTime;

/**
 * 一条集团归并关系：一家关联企业归并在一个购买主体下面。本部企业不在这里面。
 *
 * @param memberId     关系标识
 * @param buyerId      归并到哪个购买主体
 * @param enterpriseId 被归并的关联企业
 * @param role         角色
 * @param basis        关联依据
 * @param note         说明；没有为 null
 * @param status       状态
 * @param registeredBy 登记人
 * @param registeredAt 登记时间
 * @param reviewedBy   复核人；还没复核为 null
 * @param reviewedAt   复核时间
 * @param endedBy      解除人；没有解除为 null
 * @param endedAt      解除时间
 * @param endReason    解除的依据；没有为 null
 */
public record BuyerMember(long memberId, long buyerId, long enterpriseId, MemberRole role, AffiliationBasis basis,
        String note, MemberStatus status, long registeredBy, LocalDateTime registeredAt, Long reviewedBy,
        LocalDateTime reviewedAt, Long endedBy, LocalDateTime endedAt, String endReason) {

    /** 说明和依据是人写的文字，不进日志。 */
    @Override
    public String toString() {
        return "BuyerMember[memberId=" + memberId + ", buyerId=" + buyerId + ", enterpriseId=" + enterpriseId
                + ", role=" + role + ", status=" + status + "]";
    }
}
