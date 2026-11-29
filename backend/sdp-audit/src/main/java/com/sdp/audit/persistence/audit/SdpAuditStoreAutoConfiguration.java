package com.sdp.audit.persistence.audit;

import com.sdp.audit.AuditRow;
import com.sdp.audit.AuditStore;
import com.sdp.audit.QueryAuditRow;
import com.sdp.common.datasource.SdpDataSourceAutoConfiguration;
import com.sdp.common.datasource.SdpDataSources;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 配置了审计库的应用自动有两张审计表的存储：操作审计 audit_log、查询审计 query_audit。
 * 写入用审计库自己的连接和事务，和业务库的事务没有关系。
 */
@AutoConfiguration(after = SdpDataSourceAutoConfiguration.class)
@ConditionalOnBean(name = SdpDataSources.AUDIT_JDBC)
public class SdpAuditStoreAutoConfiguration {

    public static final String AUDIT_LOG_STORE = "sdpAuditLogStore";
    public static final String QUERY_AUDIT_STORE = "sdpQueryAuditStore";

    @Bean(AUDIT_LOG_STORE)
    @ConditionalOnMissingBean(name = AUDIT_LOG_STORE)
    public AuditStore<AuditRow> sdpAuditLogStore(@Qualifier(SdpDataSources.AUDIT_JDBC) JdbcTemplate auditJdbcTemplate,
            @Qualifier(SdpDataSources.AUDIT_TX_TEMPLATE) TransactionTemplate auditTransactionTemplate) {
        return new JdbcAuditLogStore(auditJdbcTemplate, auditTransactionTemplate);
    }

    @Bean(QUERY_AUDIT_STORE)
    @ConditionalOnMissingBean(name = QUERY_AUDIT_STORE)
    public AuditStore<QueryAuditRow> sdpQueryAuditStore(
            @Qualifier(SdpDataSources.AUDIT_JDBC) JdbcTemplate auditJdbcTemplate,
            @Qualifier(SdpDataSources.AUDIT_TX_TEMPLATE) TransactionTemplate auditTransactionTemplate) {
        return new JdbcQueryAuditStore(auditJdbcTemplate, auditTransactionTemplate);
    }
}
