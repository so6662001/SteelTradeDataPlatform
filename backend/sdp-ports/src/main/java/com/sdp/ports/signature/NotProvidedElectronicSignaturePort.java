package com.sdp.ports.signature;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.support.InboundNotification;

/**
 * 货袋子没有电子签约能力时用的实现（配置 {@code sdp.ports.signature.provider=none}）。
 *
 * <p>这不是替身，可以用在生产环境：它只表达“这项能力没有”，让业务代码走“在线勾选确认 + 记录协议版本、
 * 确认人、时间，合同线下盖章”的兜底流程（PRD 09 第 3 节）。除 {@link #availability()} 以外的方法都报
 * {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}。
 */
public class NotProvidedElectronicSignaturePort implements ElectronicSignaturePort {

    @Override
    public PortAvailability availability() {
        return PortAvailability.NOT_PROVIDED;
    }

    @Override
    public SigningTask createSigningTask(CreateSigningTaskCommand command) {
        throw notProvided();
    }

    @Override
    public SigningTask query(String signingId) {
        throw notProvided();
    }

    @Override
    public SigningTask cancel(String signingId) {
        throw notProvided();
    }

    @Override
    public SignedDocument downloadSignedDocument(String signingId) {
        throw notProvided();
    }

    @Override
    public SigningTask handleSigningNotification(InboundNotification notification) {
        throw notProvided();
    }

    private static BizException notProvided() {
        return new BizException(PortErrorCode.CAPABILITY_NOT_PROVIDED);
    }
}
