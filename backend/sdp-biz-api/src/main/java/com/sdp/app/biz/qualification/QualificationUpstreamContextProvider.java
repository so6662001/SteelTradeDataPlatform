package com.sdp.app.biz.qualification;

import com.sdp.app.biz.session.QualStatus;
import com.sdp.app.biz.session.UpstreamContextProvider;
import com.sdp.app.biz.session.UpstreamContextView;
import com.sdp.enterprise.qualification.QualificationScopeQueries;
import com.sdp.enterprise.qualification.QualificationStatus;
import com.sdp.enterprise.qualification.QualifiedCategory;

/**
 * 会话里上游的资格状态和“有没有钢材资格”读厂家资格的表（SM-01）。价格闸口不归资格管，还是问原来的实现。
 *
 * <p>“有没有钢材资格”只看现在有效的资格大类：资格不是已通过或者过了有效期的，一个大类也不算。
 */
final class QualificationUpstreamContextProvider implements UpstreamContextProvider {

    private final QualificationScopeQueries qualifications;
    private final UpstreamContextProvider priceGate;

    QualificationUpstreamContextProvider(QualificationScopeQueries qualifications, UpstreamContextProvider priceGate) {
        this.qualifications = qualifications;
        this.priceGate = priceGate;
    }

    @Override
    public UpstreamContextView resolve(long enterpriseId) {
        QualificationStatus status = qualifications.statusOf(enterpriseId);
        boolean steel = qualifications.ownCategoriesOf(enterpriseId).stream().anyMatch(QualifiedCategory::steel);
        return new UpstreamContextView(codeOf(status), steel, priceGate.resolve(enterpriseId).priceGateOpen());
    }

    static QualStatus codeOf(QualificationStatus status) {
        return switch (status) {
            case NONE -> QualStatus.NONE;
            case PENDING_FIRST -> QualStatus.WAIT1;
            case SUPPLEMENT -> QualStatus.MORE;
            case PENDING_SECOND -> QualStatus.WAIT2;
            case REJECTED -> QualStatus.REJECTED;
            case APPROVED -> QualStatus.OK;
            case SUSPENDED -> QualStatus.PAUSED;
            case EXPIRED -> QualStatus.EXPIRED;
            case REVOKED -> QualStatus.REVOKED;
        };
    }
}
