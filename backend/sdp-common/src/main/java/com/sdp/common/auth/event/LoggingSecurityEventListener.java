package com.sdp.common.auth.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 把事件写进应用日志。审计组件接入之前，这是唯一的留痕；接入之后仍然保留，方便排查。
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
