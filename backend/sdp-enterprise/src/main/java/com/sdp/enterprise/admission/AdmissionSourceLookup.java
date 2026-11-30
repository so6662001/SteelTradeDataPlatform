package com.sdp.enterprise.admission;

import com.sdp.enterprise.EnterpriseSource;
import java.util.Optional;

/**
 * 企业提交准入申请时问一下：这家企业是怎么来的。邀请流程（厂家邀请、一级代理邀请、平台运营邀请）接进来以后由它回答；
 * 没有接的时候都当自主注册。
 */
@FunctionalInterface
public interface AdmissionSourceLookup {

    /** 这家企业的入驻来源；不知道回空，按自主注册记。 */
    Optional<EnterpriseSource> sourceOf(long enterpriseId);
}
