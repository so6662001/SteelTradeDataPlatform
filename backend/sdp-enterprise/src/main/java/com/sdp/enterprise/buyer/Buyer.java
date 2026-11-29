package com.sdp.enterprise.buyer;

/**
 * 购买主体：上游的计费和可见范围都按它算。
 *
 * @param buyerId               购买主体标识
 * @param type                  单一企业还是关联集团
 * @param name                  名称，取本部企业的名称
 * @param principalEnterpriseId 本部企业
 * @param status                状态
 * @param mergedIntoBuyerId     归并进了哪个购买主体；没有被归并时为 null
 * @param version               版本号，更新时带着它做条件
 */
public record Buyer(long buyerId, BuyerType type, String name, long principalEnterpriseId, BuyerStatus status,
        Long mergedIntoBuyerId, long version) {

    /** 名称不进日志。 */
    @Override
    public String toString() {
        return "Buyer[buyerId=" + buyerId + ", type=" + type + ", principalEnterpriseId=" + principalEnterpriseId
                + ", status=" + status + ", version=" + version + "]";
    }
}
