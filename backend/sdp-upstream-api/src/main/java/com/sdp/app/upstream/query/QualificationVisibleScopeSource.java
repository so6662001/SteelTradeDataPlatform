package com.sdp.app.upstream.query;

import com.sdp.engine.admission.QuerySubject;
import com.sdp.engine.admission.VisibleScopeSource;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;

/**
 * 查询准入的可见范围来源：问厂家资格的只读入口（T-M1-08）。范围 = 主体所在购买主体各成员企业现在有效的资格大类的并集
 * （AUTH-13，集团取并集已确认 N-80）；资格到期、被撤销、大类被去掉以后，从那一刻起就不在范围里。
 *
 * <p>引擎和企业模块互相不依赖，所以这个适配器放在应用里。企业标识只用 {@link QuerySubject} 里的——它取自登录态。
 *
 * <p>没有做的：企业管理员按成员企业或账号把范围收窄（AUTH-13，推断 N-80）。现在没有存这种设置的地方；
 * 以后有了，在这里和资格大类取交集。
 */
final class QualificationVisibleScopeSource implements VisibleScopeSource {

    private final ObjectProvider<QualificationScopeQueries> qualifications;

    QualificationVisibleScopeSource(ObjectProvider<QualificationScopeQueries> qualifications) {
        this.qualifications = qualifications;
    }

    @Override
    public Set<String> visibleCategoryCodes(QuerySubject subject) {
        // 没有资格模块的组件时这里抛异常，查询失败；不退回“都能看”
        return Set.copyOf(qualifications.getObject().categoryCodesOfEnterprise(subject.enterpriseId()));
    }
}
