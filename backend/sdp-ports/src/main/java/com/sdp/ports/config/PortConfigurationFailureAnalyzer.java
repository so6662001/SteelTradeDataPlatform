package com.sdp.ports.config;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/**
 * 端口配置有问题导致启动失败时，在启动日志里给出明白的说明和改法。
 */
public class PortConfigurationFailureAnalyzer extends AbstractFailureAnalyzer<PortConfigurationException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, PortConfigurationException cause) {
        return new FailureAnalysis(cause.getMessage(), cause.action(), cause);
    }
}
