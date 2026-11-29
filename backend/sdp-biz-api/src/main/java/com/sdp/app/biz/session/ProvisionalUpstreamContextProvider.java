package com.sdp.app.biz.session;

import com.sdp.ports.identity.ProvisionalUpstreamProfileSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 【临时】厂家资格和价格闸口的表建出来之前的实现：身份端口的本地替身按种子企业给出固定的值，
 * 让前端能把上游各种资格状态的页面走通。
 *
 * <p>拿不到值的时候（接的不是替身，或者替身不认识这家企业）给最保守的：未申请、没有钢材、闸口关闭。
 * 这里的值只决定页面显示什么，不是权限和披露的依据。T-M1-08、T-M4-08 做完以后删掉这个类。
 */
@Component
public class ProvisionalUpstreamContextProvider implements UpstreamContextProvider {

    private final ObjectProvider<ProvisionalUpstreamProfileSource> source;

    public ProvisionalUpstreamContextProvider(ObjectProvider<ProvisionalUpstreamProfileSource> source) {
        this.source = source;
    }

    @Override
    public UpstreamContextView resolve(long enterpriseId) {
        ProvisionalUpstreamProfileSource available = source.getIfAvailable();
        if (available == null) {
            return UpstreamContextView.mostRestrictive();
        }
        return available.findUpstreamProfile(enterpriseId)
                .map(profile -> new UpstreamContextView(QualStatus.fromCode(profile.qualStatus()),
                        profile.hasSteelQual(), profile.priceGateOpen()))
                .orElseGet(UpstreamContextView::mostRestrictive);
    }
}
