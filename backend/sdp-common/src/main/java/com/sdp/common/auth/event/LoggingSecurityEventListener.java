package com.sdp.common.auth.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把事件写进应用日志（日志名 sdp.security），方便排查。正式的留痕在审计库里，由 {@link AuditingSecurityEventListener} 写。
 * 写进审计库的被拒绝类事件是限频的，这里不限：每一次都有一行日志。
 */
public class LoggingSecurityEventListener implements SecurityEventListener {

    private static final Logger log = LoggerFactory.getLogger("sdp.security");

    @Override
    public void onEvent(SecurityEvent event) {
        if (event.type().abnormal()) {
            log.warn("安全事件 type={} userId={} account={} enterpriseId={} side={} roles={} detail={}",
                    event.type(), event.userId(), event.account(), event.enterpriseId(), event.side(),
                    event.roles(), event.detail());
        } else {
            log.info("安全事件 type={} userId={} account={} enterpriseId={} side={} roles={} detail={}",
                    event.type(), event.userId(), event.account(), event.enterpriseId(), event.side(),
                    event.roles(), event.detail());
        }
    }
}
