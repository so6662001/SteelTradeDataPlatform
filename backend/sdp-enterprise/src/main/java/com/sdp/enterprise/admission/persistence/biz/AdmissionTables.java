package com.sdp.enterprise.admission.persistence.biz;

/**
 * 下游准入与入驻的五张表的名字。正式运行用 {@link #DEFAULT}；表名可以换只是为了集成测试用临时表（it_adm_ 开头），
 * 不动正式的表。
 *
 * @param admission        下游准入申请
 * @param category         申请里申报的经营大类
 * @param agreementVersion 协议版本
 * @param agreementSigning 协议签署记录
 * @param onboardingStep   入驻步骤的进度
 */
public record AdmissionTables(String admission, String category, String agreementVersion, String agreementSigning,
        String onboardingStep) {

    public static final AdmissionTables DEFAULT = new AdmissionTables(JdbcAdmissionStore.DEFAULT_ADMISSION,
            JdbcAdmissionStore.DEFAULT_CATEGORY, JdbcAgreementStore.DEFAULT_VERSION,
            JdbcAgreementStore.DEFAULT_SIGNING, JdbcOnboardingStore.DEFAULT_STEP);

    public AdmissionTables {
        for (String table : new String[] {admission, category, agreementVersion, agreementSigning, onboardingStep}) {
            if (table == null || !table.matches("[a-z][a-z0-9_]*")) {
                throw new IllegalArgumentException("表名不合法");
            }
        }
    }

    /** 给每张表的名字前面加一段，例如 it_adm_x_。 */
    public static AdmissionTables withPrefix(String prefix) {
        return new AdmissionTables(prefix + DEFAULT.admission, prefix + DEFAULT.category,
                prefix + DEFAULT.agreementVersion, prefix + DEFAULT.agreementSigning,
                prefix + DEFAULT.onboardingStep);
    }
}
