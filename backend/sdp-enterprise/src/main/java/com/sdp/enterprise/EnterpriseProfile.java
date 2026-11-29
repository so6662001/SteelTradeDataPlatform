package com.sdp.enterprise;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.Set;

/**
 * 一家企业在本板块的档案。
 *
 * @param enterpriseId   企业标识，就是货袋子的企业标识
 * @param name           企业名称，建档时从货袋子的企业认证带过来
 * @param creditCode     统一社会信用代码，同上
 * @param upstream       有没有上游身份
 * @param downstream     有没有下游身份
 * @param enterpriseType 企业类型
 * @param source         入驻来源；没有记录时为 null
 * @param joinedAt       入驻时间：第一次在本板块取得身份的时间
 * @param certifiedAt    货袋子企业认证通过的时间
 * @param certSyncedAt   名称和信用代码最近一次从货袋子取回的时间
 * @param profileVersion 档案版本号，更新时带着它做条件
 */
public record EnterpriseProfile(long enterpriseId, String name, String creditCode, boolean upstream,
        boolean downstream, EnterpriseType enterpriseType, EnterpriseSource source, LocalDateTime joinedAt,
        LocalDateTime certifiedAt, LocalDateTime certSyncedAt, long profileVersion) {

    public Set<IdentityType> identities() {
        Set<IdentityType> identities = EnumSet.noneOf(IdentityType.class);
        if (upstream) {
            identities.add(IdentityType.UPSTREAM);
        }
        if (downstream) {
            identities.add(IdentityType.DOWNSTREAM);
        }
        return identities;
    }

    public boolean has(IdentityType identity) {
        return identity == IdentityType.UPSTREAM ? upstream : downstream;
    }

    /** 企业名称和信用代码不进日志。 */
    @Override
    public String toString() {
        return "EnterpriseProfile[enterpriseId=" + enterpriseId + ", identities=" + identities()
                + ", enterpriseType=" + enterpriseType + ", profileVersion=" + profileVersion + "]";
    }
}
