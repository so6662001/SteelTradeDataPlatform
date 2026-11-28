package com.sdp.ports.invite.stub;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortAvailability;
import com.sdp.ports.PortErrorCode;
import com.sdp.ports.invite.InviteEntry;
import com.sdp.ports.invite.InviteEntryStatus;
import com.sdp.ports.invite.InviteKind;
import com.sdp.ports.invite.InviteRegistration;
import com.sdp.ports.invite.InviteRegistrationPort;
import com.sdp.ports.invite.RegisterInviteCommand;
import com.sdp.ports.support.InboundNotification;
import com.sdp.ports.support.LocalStub;
import com.sdp.ports.support.Masking;
import com.sdp.ports.support.PortArgs;
import com.sdp.ports.support.StubCallbackCodec;
import com.sdp.ports.support.StubFaults;
import com.sdp.ports.support.StubIdempotency;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 邀请注册端口的本地替身。状态放在内存里，<b>不向任何人发送任何东西</b>，也不连货袋子的注册系统。
 *
 * <p>替身扮演货袋子的注册流程和被邀请的企业：
 * <ul>
 *   <li>登记邀请凭据后给出的注册入口地址是 {@code 前缀?invite=凭据}，前缀默认是不可解析的
 *       {@code https://stub.invalid/register}，可以用配置
 *       {@code sdp.ports.invite-registration.stub.registration-base-url} 指到本地的页面。</li>
 *   <li>测试代码调 {@link #simulateRegistration} 模拟“一家企业凭这个凭据完成了注册认证”，返回货袋子会推来的回调通知。
 *       凭据已过期、已作废、专属链接已使用时，这个方法报对应的错误，和真的注册流程拒绝注册一样。</li>
 *   <li>到了有效期的凭据，查询时变成已过期；把时钟拨过有效期即可模拟。</li>
 * </ul>
 */
public class StubInviteRegistrationPort implements InviteRegistrationPort, LocalStub {

    private static final Logger log = LoggerFactory.getLogger(StubInviteRegistrationPort.class);

    private static final class Entry {
        RegisterInviteCommand command;
        InviteEntryStatus status = InviteEntryStatus.ACTIVE;
        Instant expireAt;
        Instant createdAt;
        final List<InviteRegistration> registrations = new ArrayList<>();
    }

    private final Clock clock;
    private final String registrationBaseUrl;
    private final StubFaults faults = new StubFaults();
    private final StubCallbackCodec codec = new StubCallbackCodec("invite-registration");
    private final StubIdempotency registerKeys = new StubIdempotency();
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, InviteRegistration> registrationsById = new LinkedHashMap<>();
    private long sequence;

    public StubInviteRegistrationPort(Clock clock) {
        this(clock, "https://stub.invalid/register");
    }

    public StubInviteRegistrationPort(Clock clock, String registrationBaseUrl) {
        this.clock = clock;
        this.registrationBaseUrl = registrationBaseUrl;
    }

    @Override
    public PortAvailability availability() {
        return PortAvailability.PROVIDED;
    }

    @Override
    public synchronized InviteEntry registerInvite(RegisterInviteCommand command) {
        faults.check();
        PortArgs.requireNonNull(command, "command");
        String inviteRef = registerKeys.execute(command.idempotencyKey(), command, () -> {
            Entry existing = entries.get(command.inviteRef());
            if (existing != null) {
                boolean same = existing.command.kind() == command.kind()
                        && existing.command.expireAt().equals(command.expireAt());
                if (!same) {
                    throw new BizException(PortErrorCode.IDEMPOTENCY_KEY_CONFLICT,
                            "同一个邀请凭据已经用不同的内容登记过");
                }
                return command.inviteRef();
            }
            Instant now = clock.instant();
            if (!command.expireAt().isAfter(now)) {
                throw PortArgs.invalid("expireAt");
            }
            Entry entry = new Entry();
            entry.command = command;
            entry.expireAt = command.expireAt();
            entry.createdAt = now;
            entries.put(command.inviteRef(), entry);
            log.info("替身邀请注册：登记邀请凭据 {}，种类 {}", Masking.secret(command.inviteRef()), command.kind());
            return command.inviteRef();
        });
        return snapshot(refreshExpiry(entries.get(inviteRef)));
    }

    @Override
    public synchronized InviteEntry queryInvite(String inviteRef) {
        faults.check();
        return snapshot(refreshExpiry(requireEntry(inviteRef)));
    }

    @Override
    public synchronized InviteEntry extendValidity(String inviteRef, Instant newExpireAt) {
        faults.check();
        PortArgs.requireNonNull(newExpireAt, "newExpireAt");
        Entry entry = refreshExpiry(requireEntry(inviteRef));
        if (entry.status == InviteEntryStatus.REVOKED) {
            throw new BizException(PortErrorCode.INVITE_REVOKED);
        }
        if (entry.status == InviteEntryStatus.USED) {
            throw new BizException(PortErrorCode.INVITE_ALREADY_USED);
        }
        if (!newExpireAt.isAfter(clock.instant())) {
            throw PortArgs.invalid("newExpireAt");
        }
        entry.expireAt = newExpireAt;
        entry.status = InviteEntryStatus.ACTIVE;
        return snapshot(entry);
    }

    @Override
    public synchronized InviteEntry revokeInvite(String inviteRef) {
        faults.check();
        Entry entry = refreshExpiry(requireEntry(inviteRef));
        if (entry.status == InviteEntryStatus.USED) {
            throw new BizException(PortErrorCode.INVITE_ALREADY_USED);
        }
        if (entry.status != InviteEntryStatus.REVOKED) {
            entry.status = InviteEntryStatus.REVOKED;
            log.info("替身邀请注册：邀请凭据 {} 已作废", Masking.secret(entry.command.inviteRef()));
        }
        return snapshot(entry);
    }

    @Override
    public synchronized List<InviteRegistration> listRegistrations(String inviteRef) {
        faults.check();
        return List.copyOf(requireEntry(inviteRef).registrations);
    }

    @Override
    public synchronized InviteRegistration handleRegistrationNotification(InboundNotification notification) {
        faults.check();
        Map<String, String> fields = codec.decode(notification);
        InviteRegistration registration = registrationsById.get(fields.get("registrationId"));
        if (registration == null) {
            throw new BizException(PortErrorCode.CALLBACK_VERIFICATION_FAILED);
        }
        return registration;
    }

    @Override
    public StubFaults faults() {
        return faults;
    }

    // ---------- 以下是替身专有的方法：扮演货袋子的注册流程和被邀请的企业 ----------

    /**
     * 模拟一家企业凭这个邀请凭据完成了货袋子的注册和企业认证。返回货袋子会推来的回调通知。
     * 同一家企业凭同一个凭据重复注册，返回第一次的通知内容，不重复记。
     *
     * @throws BizException 凭据已过期报 {@link PortErrorCode#INVITE_EXPIRED}，已作废报
     *                      {@link PortErrorCode#INVITE_REVOKED}，专属链接已被别的企业使用报
     *                      {@link PortErrorCode#INVITE_ALREADY_USED}
     */
    public synchronized InboundNotification simulateRegistration(String inviteRef, long enterpriseId) {
        PortArgs.requirePositiveId(enterpriseId, "enterpriseId");
        Entry entry = refreshExpiry(requireEntry(inviteRef));
        for (InviteRegistration existing : entry.registrations) {
            if (existing.enterpriseId() == enterpriseId) {
                return notificationOf(existing);
            }
        }
        switch (entry.status) {
            case EXPIRED -> throw new BizException(PortErrorCode.INVITE_EXPIRED);
            case REVOKED -> throw new BizException(PortErrorCode.INVITE_REVOKED);
            case USED -> throw new BizException(PortErrorCode.INVITE_ALREADY_USED);
            default -> {
            }
        }
        InviteRegistration registration = new InviteRegistration("STUBREG-" + (++sequence),
                entry.command.inviteRef(), enterpriseId, clock.instant());
        entry.registrations.add(registration);
        registrationsById.put(registration.registrationId(), registration);
        if (entry.command.kind() == InviteKind.EXCLUSIVE_LINK) {
            entry.status = InviteEntryStatus.USED;
        }
        log.info("替身邀请注册：企业 {} 凭邀请凭据 {} 完成注册认证", enterpriseId,
                Masking.secret(entry.command.inviteRef()));
        return notificationOf(registration);
    }

    public synchronized void clear() {
        entries.clear();
        registrationsById.clear();
        registerKeys.clear();
        faults.clear();
    }

    private InboundNotification notificationOf(InviteRegistration registration) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("registrationId", registration.registrationId());
        fields.put("enterpriseId", Long.toString(registration.enterpriseId()));
        return codec.encode(fields);
    }

    private Entry refreshExpiry(Entry entry) {
        if (entry.status == InviteEntryStatus.ACTIVE && !clock.instant().isBefore(entry.expireAt)) {
            entry.status = InviteEntryStatus.EXPIRED;
        }
        return entry;
    }

    private Entry requireEntry(String inviteRef) {
        Entry entry = entries.get(RegisterInviteCommand.requireInviteRef(inviteRef));
        if (entry == null) {
            throw new BizException(PortErrorCode.INVITE_NOT_FOUND);
        }
        return entry;
    }

    private InviteEntry snapshot(Entry entry) {
        String ref = entry.command.inviteRef();
        return new InviteEntry(ref, entry.command.kind(), entry.status,
                URI.create(registrationBaseUrl + "?invite=" + ref), entry.expireAt, entry.createdAt);
    }
}
