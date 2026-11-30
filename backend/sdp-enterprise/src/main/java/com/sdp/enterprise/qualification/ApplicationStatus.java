package com.sdp.enterprise.qualification;

/**
 * 一份资格申请走到哪一步。名字和 SM-01 里对应的资格状态相同：首次申请的申请状态和资格状态一起变；
 * 到期复核的申请只走这里的步骤，资格的状态到复核通过时才变。
 */
public enum ApplicationStatus {

    PENDING_FIRST(QualificationStatus.PENDING_FIRST),
    SUPPLEMENT(QualificationStatus.SUPPLEMENT),
    PENDING_SECOND(QualificationStatus.PENDING_SECOND),
    APPROVED(QualificationStatus.APPROVED),
    REJECTED(QualificationStatus.REJECTED);

    private final QualificationStatus sameAs;

    ApplicationStatus(QualificationStatus sameAs) {
        this.sameAs = sameAs;
    }

    /** 对应 SM-01 里的哪个资格状态。 */
    public QualificationStatus sameAs() {
        return sameAs;
    }

    /** PRD 里的叫法。 */
    public String label() {
        return sameAs.label();
    }

    /** 还在审核过程里（没有最终结论）。 */
    public boolean open() {
        return this == PENDING_FIRST || this == SUPPLEMENT || this == PENDING_SECOND;
    }

    /** 资格状态对应的申请状态；资格状态不是审核过程里的状态时为 null。 */
    public static ApplicationStatus of(QualificationStatus status) {
        for (ApplicationStatus value : values()) {
            if (value.sameAs == status) {
                return value;
            }
        }
        return null;
    }
}
