package com.sdp.engine.admission;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 范围外请求的默认去处：只写一行日志。应用没有接 {@link OutOfScopeRequestSink} 的实现时用它。
 * 日志里是企业标识、账号标识、出口和被请求的大类编码，没有名称和数量。
 */
public final class LoggingOutOfScopeRequestSink implements OutOfScopeRequestSink {

    private static final Logger log = LoggerFactory.getLogger(LoggingOutOfScopeRequestSink.class);

    @Override
    public void record(QuerySubject subject, QueryExit exit, String categoryCode) {
        log.warn("范围外品类的请求 enterpriseId={} accountKey={} exit={} categoryCode={}", subject.enterpriseId(),
                subject.accountKey(), exit, categoryCode);
    }
}
