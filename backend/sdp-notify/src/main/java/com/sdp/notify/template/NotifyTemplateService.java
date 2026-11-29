package com.sdp.notify.template;

import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditActors;
import com.sdp.common.audit.AuditEvent;
import com.sdp.common.audit.AuditLogger;
import com.sdp.common.audit.AuditValues;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.notify.NotifyContentRules;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.persistence.biz.JdbcNotifyTemplateStore;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;

/**
 * 后台配置通知模板和通道（OP-12 运营工作台的后台配置）。
 *
 * <p><b>谁能用：</b>只有平台运营后台的运营和超级管理员，看和改都是。接口上的权限点是“运营工作台”那一行
 * （PRD 01 第 3.4 节的矩阵里没有单独的“通知模板”一行），那一行六个角色都能进，所以这里再收紧到不带数据范围限制的两个角色。
 * 这个检查在服务里做，不依赖调用它的控制器。
 *
 * <p><b>能改什么：</b>站内信的标题和正文；短信、邮件、微信的开关和货袋子那边报备的模板编码。
 * 事件有哪些、发给哪些角色、有哪些变量是代码里登记的，后台改不了。规则见 {@link NotifyTemplates}。
 *
 * <p><b>内容：</b>模板里只能用这个事件登记了的变量，不能写数量、价格、金额（{@link NotifyContentRules}）。
 *
 * <p><b>审计：</b>保存和恢复默认都先留痕再动手，记修改前后的内容；操作人就是通过了上面权限检查的那个登录会话。
 */
public final class NotifyTemplateService {

    static final String AUDIT_OBJECT_TYPE = "NOTIFY_TEMPLATE";

    /** 审计里一个值最长 200 个字符，正文最长 1000，所以拆成几段记。 */
    private static final int AUDIT_CHUNK = 200;

    private final JdbcNotifyTemplateStore store;
    private final Supplier<AuditLogger> audit;
    private final Clock clock;

    public NotifyTemplateService(JdbcNotifyTemplateStore store, Supplier<AuditLogger> audit, Clock clock) {
        this.store = store;
        this.audit = audit;
        this.clock = clock;
    }

    /** 全部通知事件，以及每个事件在每个能配的通道上现在的设置。按 PRD 08 第 8 节的先后。 */
    public List<EventSettings> list(LoginSession session) {
        requireConfigurer(session);
        Map<String, JdbcNotifyTemplateStore.Row> customized = NotifyTemplates.index(store.findAll());
        List<EventSettings> all = new ArrayList<>();
        for (NotifyEvent event : NotifyEvent.values()) {
            List<ChannelSetting> channels = new ArrayList<>();
            for (NotifyChannel channel : NotifyChannel.values()) {
                if (NotifyTemplates.applicable(event, channel)) {
                    channels.add(NotifyTemplates.effective(event, channel,
                            customized.get(NotifyTemplates.key(event.code(), channel.name()))));
                }
            }
            all.add(new EventSettings(event, channels));
        }
        return all;
    }

    /**
     * 保存一个事件在一个通道上的设置。
     *
     * @param expectedVersion 页面上看到的版本号；没改过的是 0。对不上报 {@link NotifyErrorCode#TEMPLATE_VERSION_CONFLICT}
     */
    public ChannelSetting save(LoginSession session, String eventCode, String channelCode, boolean enabled,
            String title, String body, String channelTemplateCode, int expectedVersion) {
        requireConfigurer(session);
        NotifyEvent event = eventOf(eventCode);
        NotifyChannel channel = channelOf(event, channelCode);
        String newTitle = title == null ? "" : title;
        String newBody = body == null ? "" : body;
        String newCode = channelTemplateCode == null ? "" : channelTemplateCode;
        validate(event, channel, enabled, newTitle, newBody, newCode);

        Optional<JdbcNotifyTemplateStore.Row> existing = store.find(event.code(), channel.name());
        requireVersion(existing, expectedVersion);
        ChannelSetting before = NotifyTemplates.effective(event, channel, existing.orElse(null));
        long userId = session.account().userId();

        audit.get().run(AuditEvent.of(AuditAction.NOTIFY_TEMPLATE_CHANGE)
                .actor(AuditActors.of(session.toCurrentUser()))
                .object(AUDIT_OBJECT_TYPE, NotifyTemplates.key(event.code(), channel.name()))
                .summary("修改通知模板：" + event.prdName() + "（" + channel.label() + "）")
                .before(auditValues(before.enabled(), before.title(), before.body(), before.channelTemplateCode(),
                        before.version(), before.customized()))
                .after(auditValues(enabled, newTitle, newBody, newCode, expectedVersion + 1, true))
                .build(), operation -> {
                    boolean saved;
                    if (existing.isEmpty()) {
                        try {
                            store.insert(event.code(), channel.name(), enabled, newTitle, newBody, newCode, userId,
                                    NotifyTime.now(clock));
                            saved = true;
                        } catch (DuplicateKeyException e) {
                            saved = false;
                        }
                    } else {
                        saved = store.update(event.code(), channel.name(), expectedVersion, enabled, newTitle,
                                newBody, newCode, userId, NotifyTime.now(clock));
                    }
                    if (!saved) {
                        throw new BizException(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT);
                    }
                });
        return NotifyTemplates.effective(event, channel, store.find(event.code(), channel.name()).orElse(null));
    }

    /**
     * 恢复默认：删掉后台改过的那一行。本来就没改过的（版本号 0）什么都不做。
     */
    public ChannelSetting reset(LoginSession session, String eventCode, String channelCode, int expectedVersion) {
        requireConfigurer(session);
        NotifyEvent event = eventOf(eventCode);
        NotifyChannel channel = channelOf(event, channelCode);
        Optional<JdbcNotifyTemplateStore.Row> existing = store.find(event.code(), channel.name());
        requireVersion(existing, expectedVersion);
        if (existing.isEmpty()) {
            return NotifyTemplates.defaults(event, channel);
        }
        ChannelSetting before = NotifyTemplates.effective(event, channel, existing.get());
        ChannelSetting defaults = NotifyTemplates.defaults(event, channel);

        audit.get().run(AuditEvent.of(AuditAction.NOTIFY_TEMPLATE_CHANGE)
                .actor(AuditActors.of(session.toCurrentUser()))
                .object(AUDIT_OBJECT_TYPE, NotifyTemplates.key(event.code(), channel.name()))
                .summary("通知模板恢复默认：" + event.prdName() + "（" + channel.label() + "）")
                .before(auditValues(before.enabled(), before.title(), before.body(), before.channelTemplateCode(),
                        before.version(), true))
                .after(auditValues(defaults.enabled(), defaults.title(), defaults.body(),
                        defaults.channelTemplateCode(), 0, false))
                .build(), operation -> {
                    if (!store.delete(event.code(), channel.name(), expectedVersion)) {
                        throw new BizException(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT);
                    }
                });
        return defaults;
    }

    /** 只有运营和超级管理员。互斥角色被压掉的账号（运营和安全审计员同时带着）这里的角色集合里已经没有运营了。 */
    private static void requireConfigurer(LoginSession session) {
        if (session == null) {
            throw new BizException(CommonErrorCode.UNAUTHENTICATED);
        }
        boolean allowed = session.side() == PortalSide.PLATFORM
                && (session.roles().contains(Role.OP_OPERATOR) || session.roles().contains(Role.OP_SUPER));
        if (!allowed) {
            throw new BizException(CommonErrorCode.FORBIDDEN);
        }
    }

    private static NotifyEvent eventOf(String eventCode) {
        return NotifyEvent.fromCode(eventCode).orElseThrow(() -> new BizException(NotifyErrorCode.EVENT_NOT_FOUND));
    }

    private static NotifyChannel channelOf(NotifyEvent event, String channelCode) {
        NotifyChannel channel = NotifyChannel.fromCode(channelCode)
                .orElseThrow(() -> new BizException(NotifyErrorCode.EVENT_NOT_FOUND));
        if (!NotifyTemplates.applicable(event, channel)) {
            throw new BizException(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE);
        }
        return channel;
    }

    private static void requireVersion(Optional<JdbcNotifyTemplateStore.Row> existing, int expectedVersion) {
        int current = existing.map(JdbcNotifyTemplateStore.Row::version).orElse(0);
        if (expectedVersion != current) {
            throw new BizException(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT);
        }
    }

    private static void validate(NotifyEvent event, NotifyChannel channel, boolean enabled, String title,
            String body, String channelTemplateCode) {
        if (channel == NotifyChannel.INBOX) {
            if (!enabled || !channelTemplateCode.isEmpty()) {
                // 站内信是每个事件都有的默认通道，不能关；也没有外部的模板编码
                throw new BizException(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE);
            }
            Optional<NotifyErrorCode> problem = NotifyContentRules.checkTemplateText(event, title,
                    NotifyContentRules.MAX_TITLE_LENGTH);
            if (problem.isEmpty() && title.indexOf('\n') >= 0) {
                problem = Optional.of(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
            }
            if (problem.isEmpty()) {
                problem = NotifyContentRules.checkTemplateText(event, body, NotifyContentRules.MAX_BODY_LENGTH);
            }
            if (problem.isPresent()) {
                throw new BizException(problem.get());
            }
            return;
        }
        if (!title.isEmpty() || !body.isEmpty()) {
            // 外部通道的文字在货袋子那边报备的模板里，这里不收自由文本
            throw new BizException(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE);
        }
        boolean codeOk = NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher(channelTemplateCode).matches();
        if (enabled ? !codeOk : !(channelTemplateCode.isEmpty() || codeOk)) {
            throw new BizException(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED);
        }
    }

    /**
     * 审计里的前后值。模板是平台自己定的配置，照原样记（模板里本来就不许有数量、价格、金额）。
     */
    private static AuditValues auditValues(boolean enabled, String title, String body, String channelTemplateCode,
            int version, boolean customized) {
        AuditValues.Builder values = AuditValues.builder()
                .platformParam("是否启用", enabled ? "是" : "否")
                .platformParam("是否改过", customized ? "是" : "否")
                .platformParam("版本", Integer.toString(version));
        if (!title.isEmpty()) {
            values.platformParam("标题", title);
        }
        for (int start = 0, part = 1; start < body.length(); start += AUDIT_CHUNK, part++) {
            values.platformParam("正文" + part, body.substring(start, Math.min(body.length(), start + AUDIT_CHUNK)));
        }
        if (!channelTemplateCode.isEmpty()) {
            values.platformParam("通道模板编码", channelTemplateCode);
        }
        return values.build();
    }

    /**
     * 一个通知事件和它在各个通道上的设置。
     *
     * @param event    通知事件
     * @param channels 能配的通道，各一项
     */
    public record EventSettings(NotifyEvent event, List<ChannelSetting> channels) {

        public EventSettings {
            channels = List.copyOf(channels);
        }
    }
}
