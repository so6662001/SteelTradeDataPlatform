package com.sdp.enterprise.admission;

import java.util.EnumSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 下游准入的配置项，前缀 sdp.enterprise.admission。
 */
@ConfigurationProperties(prefix = "sdp.enterprise.admission")
public class AdmissionProperties {

    /**
     * 已经纳入下游接入范围的企业类型。本版只有贸易、经销企业（AUTH-14）；加工企业、终端用户等业务方确定纳入
     * （待确认 N-82）以后在这里加上 PROCESSOR、END_USER，暂缓的申请才能放回待审核、才能通过。
     */
    private Set<BusinessForm> admittedForms = EnumSet.of(BusinessForm.TRADER);

    public Set<BusinessForm> getAdmittedForms() {
        return admittedForms;
    }

    public void setAdmittedForms(Set<BusinessForm> admittedForms) {
        this.admittedForms = admittedForms == null || admittedForms.isEmpty()
                ? EnumSet.of(BusinessForm.TRADER) : EnumSet.copyOf(admittedForms);
    }
}
