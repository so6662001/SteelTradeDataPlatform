package com.sdp.ports.signature.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.signature.CreateSigningTaskCommand;
import com.sdp.ports.signature.ElectronicSignaturePort;
import com.sdp.ports.signature.SignedDocument;
import com.sdp.ports.signature.SigningStatus;
import com.sdp.ports.signature.SigningTask;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubCallbackCodec;
import com.sdp.ports.support.StubFaults;
import com.sdp.ports.support.StubIdempotency;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 电子签约端口的本地替身。状态放在内存里，不连任何签章服务，“签署后的文件”就是原文件，没有真的电子签章。
 *
 * <p>替身扮演签章服务和签署人。签署任务发起后停在待签署：
 * <ul>
 *   <li>测试代码调 {@link #simulateSigned}、{@link #simulateRejected}（返回一条回调通知），
 *       或者把时钟拨过截止时间让它过期（也可以调 {@link #simulateExpired}）。</li>
 *   <li>按业务编号的后缀规则 {@link #simulateSignerActs}：业务编号以 {@code -REJECT} 结尾的拒签，
 *       以 {@code -EXPIRE} 结尾的一直不签（到截止时间过期），其余的签署。</li>
 *   <li>配置 {@code sdp.ports.signature.stub.auto-sign=true} 时，查询待签署的任务会自动按上面的后缀规则处理。默认关闭。</li>
 * </ul>
 */
public class StubElectronicSignaturePort implements ElectronicSignaturePort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubElectronicSignaturePort.class);

    private static final class Task {
        String signingId;
        CreateSigningTaskCommand command;
        SigningStatus status = SigningStatus.PENDING;
        Instant createdAt;
        Instant signedAt;
    }

    private final Clock clock;
    private final boolean autoSign;
    private final String signBaseUrl;
    private final StubFaults faults = new StubFaults();
    private final StubCallbackCodec codec = new StubCallbackCodec("signing");
    private final StubIdempotency createKeys = new StubIdempotency();
    private final Map<String, Task> tasks = new LinkedHashMap<>();
    private long sequence;

    public StubElectronicSignaturePort(Clock clock) {
        this(clock, false, "https://stub.invalid/sign");
    }

    /**
     * @param autoSign    查询时是否自动按业务编号后缀规则处理
     * @param signBaseUrl 签署页地址的前缀。替身没有签署页，默认用不可解析的 .invalid 域名
     */
    public StubElectronicSignaturePort(Clock clock, boolean autoSign, String signBaseUrl) {
        this.clock = clock;
        this.autoSign = autoSign;
        this.signBaseUrl = signBaseUrl;
    }

    @Override
    public PortAvailability availability() {
        return PortAvailability.PROVIDED;
    }

    @Override
    public synchronized SigningTask createSigningTask(CreateSigningTaskCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String signingId = createKeys.execute(command.idempotencyKey(), command, () -> {
            Instant now = clock.instant();
            if (!command.expireAt().isAfter(now)) {
                throw PortArgs.invalid("expireAt");
            }
            Task task = new Task();
            task.signingId = "STUBSIGN-" + (++sequence);
            task.command = command;
            task.createdAt = now;
            tasks.put(task.signingId, task);
            log.info("替身签约：发起签署任务 {}，业务编号 {}", task.signingId, command.businessRef());
            return task.signingId;
        });
        return snapshot(refreshExpiry(tasks.get(signingId)));
    }

    @Override
    public synchronized SigningTask query(String signingId) {
        faults.check();
        Task task = refreshExpiry(requireTask(signingId));
        if (autoSign && task.status == SigningStatus.PENDING) {
            actBySuffixRule(task);
        }
        return snapshot(task);
    }

    @Override
    public synchronized SigningTask cancel(String signingId) {
        faults.check();
        Task task = refreshExpiry(requireTask(signingId));
        if (task.status == SigningStatus.SIGNED) {
            throw new BizException(PortErrorCode.SIGNING_ALREADY_SIGNED);
        }
        if (task.status == SigningStatus.PENDING) {
            task.status = SigningStatus.CANCELLED;
            log.info("替身签约：签署任务 {} 已撤销", task.signingId);
        } else if (task.status != SigningStatus.CANCELLED) {
            throw new BizException(PortErrorCode.SIGNING_STATE_NOT_ALLOWED);
        }
        return snapshot(task);
    }

    @Override
    public synchronized SignedDocument downloadSignedDocument(String signingId) {
        faults.check();
        Task task = refreshExpiry(requireTask(signingId));
        if (task.status != SigningStatus.SIGNED) {
            throw new BizException(PortErrorCode.SIGNING_NOT_SIGNED);
        }
        return new SignedDocument(task.command.document().fileName(), task.command.document().content());
    }

    @Override
    public synchronized SigningTask handleSigningNotification(InboundNotification notification) {
        faults.check();
        Map<String, String> fields = codec.decode(notification);
        return snapshot(refreshExpiry(requireTask(fields.get("signingId"))));
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法：扮演签署人和签章服务 ----------

    /** 模拟签署人签署。返回货袋子会推来的回调通知。 */
    public synchronized InboundNotification simulateSigned(String signingId) {
        Task task = requirePending(signingId);
        return markSigned(task);
    }

    /** 模拟签署人拒签。返回货袋子会推来的回调通知。 */
    public synchronized InboundNotification simulateRejected(String signingId) {
        Task task = requirePending(signingId);
        task.status = SigningStatus.REJECTED;
        return notificationOf(task);
    }

    /** 模拟到了截止时间还没签。也可以直接把时钟拨过截止时间。 */
    public synchronized void simulateExpired(String signingId) {
        requirePending(signingId).status = SigningStatus.EXPIRED;
    }

    /**
     * 模拟签署人处理，结果按业务编号后缀规则定：{@code -REJECT} 拒签，{@code -EXPIRE} 不处理，其余签署。
     *
     * @return 货袋子会推来的回调通知；签署人没处理时为空
     */
    public synchronized Optional<InboundNotification> simulateSignerActs(String signingId) {
        return actBySuffixRule(requirePending(signingId));
    }

    public synchronized void clear() {
        tasks.clear();
        createKeys.clear();
        faults.clear();
    }

    private Optional<InboundNotification> actBySuffixRule(Task task) {
        String ref = task.command.businessRef();
        if (ref.endsWith("-EXPIRE")) {
            return Optional.empty();
        }
        if (ref.endsWith("-REJECT")) {
            task.status = SigningStatus.REJECTED;
            return Optional.of(notificationOf(task));
        }
        return Optional.of(markSigned(task));
    }

    private InboundNotification markSigned(Task task) {
        task.status = SigningStatus.SIGNED;
        task.signedAt = clock.instant();
        log.info("替身签约：签署任务 {} 已签署", task.signingId);
        return notificationOf(task);
    }

    /** 已签署的不能再签；拒签、过期、撤销的不能再变。 */
    private Task requirePending(String signingId) {
        Task task = refreshExpiry(requireTask(signingId));
        if (task.status == SigningStatus.SIGNED) {
            throw new BizException(PortErrorCode.SIGNING_ALREADY_SIGNED);
        }
        if (task.status != SigningStatus.PENDING) {
            throw new BizException(PortErrorCode.SIGNING_STATE_NOT_ALLOWED);
        }
        return task;
    }

    private InboundNotification notificationOf(Task task) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("signingId", task.signingId);
        fields.put("status", task.status.name());
        return codec.encode(fields);
    }

    private Task refreshExpiry(Task task) {
        if (task.status == SigningStatus.PENDING && !clock.instant().isBefore(task.command.expireAt())) {
            task.status = SigningStatus.EXPIRED;
        }
        return task;
    }

    private Task requireTask(String signingId) {
        Task task = tasks.get(PortArgs.requireText(signingId, "signingId"));
        if (task == null) {
            throw new BizException(PortErrorCode.SIGNING_NOT_FOUND);
        }
        return task;
    }

    private SigningTask snapshot(Task task) {
        CreateSigningTaskCommand command = task.command;
        return new SigningTask(task.signingId, command.businessRef(), command.documentType(),
                command.documentVersion(), command.document().digest(), command.signerEnterpriseId(),
                command.signerUserId(), task.status, URI.create(signBaseUrl + "/" + task.signingId),
                command.expireAt(), task.createdAt, task.signedAt);
    }
}
