package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.audit.AuditAction;
import com.sdp.common.audit.AuditOutcome;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.error.ErrorCode;
import com.sdp.common.notify.NotifyErrorCode;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.persistence.biz.NotifyItDb.TestClock;
import com.sdp.notify.template.ChannelSetting;
import com.sdp.notify.template.NotifyTemplateService;
import com.sdp.notify.template.NotifyTemplateService.EventSettings;
import com.sdp.testsupport.audit.InMemoryAuditLogger;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 后台配置通知模板，在真的 TiDB 上：谁能配、能配什么、内容规则、版本冲突、恢复默认、审计。
 *
 * <p>表是照迁移脚本建的临时表（it_notify_tmpl_ 开头），读写用业务后台服务的真实账号；审计用内存里的记录器看写了什么。
 */
@SdpIntegrationTest
class NotifyTemplateServiceIT {

    private static final String EVENT = "UP_QUALIFICATION_REVIEW_RESULT";

    private static NotifyTables tables;
    private static JdbcTemplate app;
    private static JdbcTemplate admin;

    private InMemoryAuditLogger audit;
    private JdbcNotifyTemplateStore store;
    private NotifyTemplateService service;
    private LoginSession operator;

    @BeforeAll
    static void createTables() {
        tables = NotifyItDb.create("tmpl");
        app = NotifyItDb.as(SdpApp.BIZ_API);
        admin = NotifyItDb.admin();
    }

    @AfterAll
    static void dropTables() {
        NotifyItDb.drop(tables);
    }

    @BeforeEach
    void setUp() {
        admin.update("DELETE FROM " + tables.template() + " WHERE version > 0");
        audit = new InMemoryAuditLogger();
        store = new JdbcNotifyTemplateStore(app, tables.template());
        service = new NotifyTemplateService(store, () -> audit, new TestClock());
        operator = platform(501, Role.OP_OPERATOR);
    }

    private static LoginSession platform(long userId, Role... roles) {
        String[] codes = new String[roles.length];
        for (int i = 0; i < roles.length; i++) {
            codes[i] = roles[i].code();
        }
        return NotifyItDb.session(NotifyItDb.platformAccount(userId, codes), PortalSide.PLATFORM);
    }

    private static void assertRejected(ErrorCode expected, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BizException.class,
                e -> assertThat(e.errorCode()).isEqualTo(expected));
    }

    private ChannelSetting inbox(String eventCode) {
        return service.list(operator).stream().filter(item -> item.event().code().equals(eventCode)).findFirst()
                .orElseThrow().channels().stream().filter(c -> c.channel() == NotifyChannel.INBOX).findFirst()
                .orElseThrow();
    }

    // ---------------------------------------------------------------- 看

    @Test
    void 没改过时_列出全部事件_各通道是代码里登记的默认值() {
        List<EventSettings> all = service.list(operator);

        assertThat(all).extracting(EventSettings::event).containsExactly(NotifyEvent.values());
        EventSettings review = all.get(0);
        assertThat(review.channels()).extracting(ChannelSetting::channel).containsExactly(NotifyChannel.INBOX,
                NotifyChannel.SMS, NotifyChannel.EMAIL, NotifyChannel.WECHAT);
        ChannelSetting inbox = review.channels().get(0);
        assertThat(inbox.enabled()).isTrue();
        assertThat(inbox.customized()).isFalse();
        assertThat(inbox.version()).isZero();
        assertThat(inbox.title()).isEqualTo(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT.defaultTitle());
        assertThat(inbox.body()).isEqualTo(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT.defaultBody());
        assertThat(review.channels().subList(1, 4)).allSatisfy(channel -> {
            assertThat(channel.enabled()).as("外部通道默认不发").isFalse();
            assertThat(channel.channelTemplateCode()).isEmpty();
        });

        EventSettings invite = all.stream().filter(item -> item.event() == NotifyEvent.DN_INVITE_SMS).findFirst()
                .orElseThrow();
        assertThat(invite.channels()).as("发给联系人的事件只有短信").hasSize(1);
        assertThat(invite.channels().get(0).channel()).isEqualTo(NotifyChannel.SMS);
        assertThat(invite.channels().get(0).enabled()).isTrue();
        assertThat(invite.channels().get(0).channelTemplateCode()).isEqualTo("SDP_INVITE");
    }

    // ---------------------------------------------------------------- 改

    @Test
    void 改站内信模板_落库_版本号加一_审计里有修改前后的内容() {
        ChannelSetting saved = service.save(operator, EVENT, "INBOX", true, "资格审核：{result}",
                "审核结果是{result}。", null, 0);

        assertThat(saved.customized()).isTrue();
        assertThat(saved.version()).isEqualTo(1);
        assertThat(saved.title()).isEqualTo("资格审核：{result}");
        assertThat(saved.updatedBy()).isEqualTo(501);
        assertThat(saved.updatedAt()).isNotNull();
        assertThat(inbox(EVENT).body()).isEqualTo("审核结果是{result}。");
        assertThat(store.find(EVENT, "INBOX")).isPresent();

        ChannelSetting again = service.save(operator, EVENT, "INBOX", true, "资格审核结果（{result}）",
                "审核结果是{result}。", "", 1);
        assertThat(again.version()).isEqualTo(2);

        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(AuditOutcome.STARTED,
                AuditOutcome.SUCCESS, AuditOutcome.STARTED, AuditOutcome.SUCCESS);
        InMemoryAuditLogger.Row first = rows.get(0);
        assertThat(first.event().objectType()).isEqualTo("NOTIFY_TEMPLATE");
        assertThat(first.event().objectId()).isEqualTo(EVENT + "/INBOX");
        assertThat(first.event().summary()).isEqualTo("修改通知模板：资格审核结果（站内信）");
        assertThat(first.event().before().asMap()).containsEntry("标题", "厂家资格审核结果：{result}")
                .containsEntry("是否改过", "否").containsEntry("版本", "0");
        assertThat(first.event().after().asMap()).containsEntry("标题", "资格审核：{result}")
                .containsEntry("正文1", "审核结果是{result}。").containsEntry("版本", "1");
        assertThat(rows.get(2).event().before().asMap()).containsEntry("标题", "资格审核：{result}")
                .containsEntry("是否改过", "是");
    }

    @Test
    void 很长的正文_审计里分段记全() {
        String body = "审核结果是{result}。" + "请尽快查看。".repeat(80);
        assertThat(body.length()).isGreaterThan(400).isLessThanOrEqualTo(1000);

        service.save(operator, EVENT, "INBOX", true, "资格审核：{result}", body, null, 0);

        var after = audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE).get(0).event().after().asMap();
        assertThat(after.get("正文1") + after.get("正文2") + after.get("正文3")).isEqualTo(body);
    }

    @Test
    void 打开短信通道要填报备的模板编码_外部通道不收自由文本() {
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "SMS", true, null, null, "", 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "SMS", true, null, null, "有 空格", 0));
        assertRejected(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE,
                () -> service.save(operator, EVENT, "SMS", true, "标题", "正文", "SDP_QUAL", 0));

        ChannelSetting sms = service.save(operator, EVENT, "SMS", true, null, null, "SDP_QUAL_RESULT", 0);
        assertThat(sms.enabled()).isTrue();
        assertThat(sms.channelTemplateCode()).isEqualTo("SDP_QUAL_RESULT");

        ChannelSetting off = service.save(operator, EVENT, "SMS", false, null, null, "SDP_QUAL_RESULT", 1);
        assertThat(off.enabled()).isFalse();
        assertThat(off.version()).isEqualTo(2);
    }

    @Test
    void 站内信不能关_发给联系人的事件只能配短信_不认识的事件和通道报找不到() {
        assertRejected(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE,
                () -> service.save(operator, EVENT, "INBOX", false, "标题{result}", "正文{result}", null, 0));
        assertRejected(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE,
                () -> service.save(operator, EVENT, "INBOX", true, "标题{result}", "正文{result}", "SDP_X", 0));
        assertRejected(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE,
                () -> service.save(operator, "DN_INVITE_SMS", "INBOX", true, "标题", "正文", null, 0));
        assertRejected(NotifyErrorCode.CHANNEL_NOT_CONFIGURABLE,
                () -> service.save(operator, "DN_INVITE_SMS", "EMAIL", true, null, null, "SDP_X", 0));
        assertRejected(NotifyErrorCode.EVENT_NOT_FOUND,
                () -> service.save(operator, "NO_SUCH_EVENT", "INBOX", true, "标题", "正文", null, 0));
        assertRejected(NotifyErrorCode.EVENT_NOT_FOUND,
                () -> service.save(operator, EVENT, "FAX", true, "标题", "正文", null, 0));
        assertRejected(NotifyErrorCode.EVENT_NOT_FOUND, () -> service.reset(operator, EVENT, "FAX", 0));

        ChannelSetting inviteSms = service.save(operator, "DN_INVITE_SMS", "SMS", true, null, null,
                "SDP_INVITE_V2", 0);
        assertThat(inviteSms.channelTemplateCode()).isEqualTo("SDP_INVITE_V2");
    }

    @Test
    void 模板内容不合规_不落库_也不写审计() {
        assertRejected(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE,
                () -> service.save(operator, EVENT, "INBOX", true, "结果：{reason}", "正文{result}", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_UNKNOWN_VARIABLE,
                () -> service.save(operator, EVENT, "INBOX", true, "结果：{result", "正文{result}", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "结果：{result}", "本月销量 5000 吨", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "结果：{result}", "单价 3850.50", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "结果：{result}", "货款 ¥12000", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "结果：{result}", "共 {result}吨", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "", "正文{result}", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "标题", null, null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "标".repeat(121), "正文", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "两行\n标题", "正文", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_CONTENT_REJECTED,
                () -> service.save(operator, EVENT, "INBOX", true, "标题", "文".repeat(1001), null, 0));

        assertThat(store.findAll()).isEmpty();
        assertThat(audit.rows()).isEmpty();
    }

    @Test
    void 版本号对不上_别人已经改过_拒绝保存也拒绝恢复默认() {
        service.save(operator, EVENT, "INBOX", true, "第一版{result}", "正文{result}", null, 0);
        audit.clear();

        assertRejected(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT,
                () -> service.save(operator, EVENT, "INBOX", true, "又一个第一版{result}", "正文{result}", null, 0));
        assertRejected(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT,
                () -> service.save(operator, EVENT, "INBOX", true, "跳着改{result}", "正文{result}", null, 5));
        assertRejected(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT, () -> service.reset(operator, EVENT, "INBOX", 0));
        assertRejected(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT,
                () -> service.save(operator, EVENT, "SMS", true, null, null, "SDP_X", 1));

        assertThat(inbox(EVENT).title()).isEqualTo("第一版{result}");
        assertThat(audit.rows()).as("没有动手的不留“开始”").isEmpty();
    }

    @Test
    void 两个人同时第一次保存同一个模板_只有一个成功_另一个被告知冲突() throws Exception {
        List<NotifyEvent> targets = List.of(NotifyEvent.UP_ORDER_EFFECTIVE, NotifyEvent.UP_RENEWAL_REMINDER,
                NotifyEvent.UP_POOL_CHANGE_RESULT, NotifyEvent.DN_UPLOAD_ALERT, NotifyEvent.OP_PENDING_REVIEW);
        JdbcTemplate second = NotifyItDb.as(SdpApp.BIZ_API);
        NotifyTemplateService other = new NotifyTemplateService(
                new JdbcNotifyTemplateStore(second, tables.template()), () -> audit, new TestClock());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (NotifyEvent target : targets) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Boolean>> results = new ArrayList<>();
                for (NotifyTemplateService each : List.of(service, other)) {
                    results.add(pool.submit(() -> {
                        start.await();
                        try {
                            each.save(operator, target.code(), "WECHAT", true, null, null, "SDP_RACE", 0);
                            return true;
                        } catch (BizException e) {
                            assertThat(e.errorCode()).isEqualTo(NotifyErrorCode.TEMPLATE_VERSION_CONFLICT);
                            return false;
                        }
                    }));
                }
                start.countDown();
                List<Boolean> outcomes = new ArrayList<>();
                for (Future<Boolean> result : results) {
                    outcomes.add(result.get(30, TimeUnit.SECONDS));
                }
                assertThat(outcomes).as(target.code()).containsExactlyInAnyOrder(true, false);
                assertThat(store.find(target.code(), "WECHAT").orElseThrow().version()).isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void 恢复默认_删掉改过的行_审计里记一笔_没改过的恢复默认什么都不做() {
        service.save(operator, EVENT, "INBOX", true, "改过的{result}", "改过的正文{result}", null, 0);
        audit.clear();

        ChannelSetting restored = service.reset(operator, EVENT, "INBOX", 1);

        assertThat(restored.customized()).isFalse();
        assertThat(restored.version()).isZero();
        assertThat(restored.title()).isEqualTo(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT.defaultTitle());
        assertThat(store.find(EVENT, "INBOX")).isEmpty();
        List<InMemoryAuditLogger.Row> rows = audit.of(AuditAction.NOTIFY_TEMPLATE_CHANGE);
        assertThat(rows).extracting(InMemoryAuditLogger.Row::outcome).containsExactly(AuditOutcome.STARTED,
                AuditOutcome.SUCCESS);
        assertThat(rows.get(0).event().summary()).isEqualTo("通知模板恢复默认：资格审核结果（站内信）");
        assertThat(rows.get(0).event().before().asMap()).containsEntry("标题", "改过的{result}");
        assertThat(rows.get(0).event().after().asMap()).containsEntry("是否改过", "否");

        audit.clear();
        assertThat(service.reset(operator, EVENT, "INBOX", 0).customized()).isFalse();
        assertThat(audit.rows()).isEmpty();
    }

    @Test
    void 审计写不进去_模板不改() {
        audit.failWrites(true);

        assertThatThrownBy(() -> service.save(operator, EVENT, "INBOX", true, "标题{result}", "正文{result}", null,
                0)).isInstanceOf(BizException.class);

        assertThat(store.find(EVENT, "INBOX")).isEmpty();
    }

    // ---------------------------------------------------------------- 谁能用

    @Test
    void 只有运营和超级管理员能看能改_其余平台角色_企业用户_互斥角色被压掉的人都不行() {
        LoginSession superAdmin = platform(502, Role.OP_SUPER);
        assertThat(service.list(superAdmin)).hasSize(NotifyEvent.values().length);
        assertThat(service.save(superAdmin, EVENT, "INBOX", true, "超管改的{result}", "正文{result}", null, 0)
                .updatedBy()).isEqualTo(502);
        audit.clear();

        List<LoginSession> denied = List.of(platform(503, Role.OP_MASTER), platform(504, Role.OP_QUALITY),
                platform(505, Role.OP_FINANCE), platform(506, Role.OP_AUDITOR),
                // 运营和安全审计员同时带着：登录时两个角色都被压掉，会话里一个角色也没有
                new LoginSession(NotifyItDb.platformAccount(507, Role.OP_OPERATOR.code(), Role.OP_AUDITOR.code()),
                        PortalSide.PLATFORM, Set.of(), Set.of(Role.OP_OPERATOR, Role.OP_AUDITOR)),
                NotifyItDb.session(NotifyItDb.enterpriseAccount(508, NotifyItDb.newEnterprise(),
                        PortalSide.UPSTREAM, Role.UP_ADMIN.code()), PortalSide.UPSTREAM),
                NotifyItDb.session(NotifyItDb.enterpriseAccount(509, NotifyItDb.newEnterprise(),
                        PortalSide.DOWNSTREAM, Role.DN_ADMIN.code()), PortalSide.DOWNSTREAM));
        for (LoginSession session : denied) {
            String who = session.account().account();
            assertThatThrownBy(() -> service.list(session)).as(who).isInstanceOfSatisfying(BizException.class,
                    e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> service.save(session, EVENT, "INBOX", true, "越权{result}", "正文{result}",
                    null, 1)).as(who).isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
            assertThatThrownBy(() -> service.reset(session, EVENT, "INBOX", 1)).as(who)
                    .isInstanceOfSatisfying(BizException.class,
                            e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));
        }
        assertRejected(CommonErrorCode.UNAUTHENTICATED, () -> service.list(null));

        assertThat(inbox(EVENT).title()).as("越权的人什么都没改到").isEqualTo("超管改的{result}");
        assertThat(audit.rows()).isEmpty();
    }
}
