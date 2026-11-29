package com.sdp.notify.persistence.biz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.app.SdpApp;
import com.sdp.common.auth.LoginAccount;
import com.sdp.common.auth.LoginSession;
import com.sdp.common.auth.Role;
import com.sdp.common.context.PortalSide;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.paging.KeysetPage;
import com.sdp.notify.NotifyProperties;
import com.sdp.notify.NotifyTables;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.inbox.InboxMessage;
import com.sdp.notify.inbox.NotifyInboxService;
import com.sdp.notify.persistence.biz.NotifyItDb.TestClock;
import com.sdp.testsupport.env.SdpIntegrationTest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 站内信的列表、未读数、标已读，在真的 TiDB 上：一个人只能看、只能标自己在当前这一端的消息。
 *
 * <p>表是照迁移脚本建的临时表（it_notify_inbx_ 开头），读写用业务后台服务的真实账号。
 */
@SdpIntegrationTest
class NotifyInboxServiceIT {

    private static NotifyTables tables;
    private static JdbcTemplate app;

    private TestClock clock;
    private NotifyProperties properties;
    private JdbcNotifyInboxStore store;
    private NotifyInboxService service;
    private long enterprise;
    private long otherEnterprise;
    private LoginSession me;
    private LoginSession colleague;
    private LoginSession stranger;

    @BeforeAll
    static void createTables() {
        tables = NotifyItDb.create("inbx");
        app = NotifyItDb.as(SdpApp.BIZ_API);
    }

    @AfterAll
    static void dropTables() {
        NotifyItDb.drop(tables);
    }

    @BeforeEach
    void setUp() {
        clock = new TestClock();
        properties = new NotifyProperties();
        store = new JdbcNotifyInboxStore(app, tables.inbox());
        service = new NotifyInboxService(store, clock, properties);
        enterprise = NotifyItDb.newEnterprise();
        otherEnterprise = NotifyItDb.newEnterprise();
        me = NotifyItDb.session(NotifyItDb.enterpriseAccount(101, enterprise, PortalSide.DOWNSTREAM,
                Role.DN_ADMIN.code()), PortalSide.DOWNSTREAM);
        colleague = NotifyItDb.session(NotifyItDb.enterpriseAccount(102, enterprise, PortalSide.DOWNSTREAM,
                Role.DN_DATA.code()), PortalSide.DOWNSTREAM);
        // 别的企业里用户标识恰好相同的人
        stranger = NotifyItDb.session(NotifyItDb.enterpriseAccount(101, otherEnterprise, PortalSide.DOWNSTREAM,
                Role.DN_ADMIN.code()), PortalSide.DOWNSTREAM);
    }

    private long put(long enterpriseId, long userId, PortalSide side, LocalDate day, String title) {
        long id = NotifyItDb.ids().nextId();
        LocalDateTime at = day.atTime(9, 0);
        store.insertAll(List.of(new JdbcNotifyInboxStore.Row(enterpriseId, day, id, userId, side.name(),
                "DN_UPLOAD_ALERT", 1L, "WARN", title, "正文：" + title, "PG-D03", false, null, at)));
        return id;
    }

    private LocalDate today() {
        return NotifyTime.today(clock);
    }

    private static String externalId(LocalDate day, long id) {
        return day.toString().replace("-", "") + "-" + id;
    }

    @Test
    void 列表_新的在前_键集翻页不重不漏_只要未读的() {
        List<String> expected = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = today().minusDays(i / 2);
            long id = put(enterprise, 101, PortalSide.DOWNSTREAM, day, "消息" + i);
            expected.add(externalId(day, id));
        }
        // 同一天里后写入的标识大、排在前：按（日期，标识）倒序
        expected.sort((a, b) -> {
            int byDay = b.substring(0, 8).compareTo(a.substring(0, 8));
            return byDay != 0 ? byDay : Long.compare(Long.parseLong(b.substring(9)), Long.parseLong(a.substring(9)));
        });

        List<String> seen = new ArrayList<>();
        String cursor = null;
        int pages = 0;
        do {
            KeysetPage<InboxMessage> page = service.list(me, cursor, 3, false);
            page.items().forEach(message -> seen.add(message.messageId()));
            cursor = page.nextCursor();
            pages++;
        } while (cursor != null);

        assertThat(pages).isEqualTo(3);
        assertThat(seen).containsExactlyElementsOf(expected);

        InboxMessage first = service.list(me, null, 1, false).items().get(0);
        assertThat(first.title()).startsWith("消息");
        assertThat(first.level()).isEqualTo("WARN");
        assertThat(first.linkPage()).isEqualTo("PG-D03");
        assertThat(first.read()).isFalse();
        assertThat(first.readAt()).isNull();

        service.markRead(me, seen.subList(0, 5));
        assertThat(service.list(me, null, 20, true).items()).extracting(InboxMessage::messageId)
                .containsExactlyElementsOf(seen.subList(5, 7));
        assertThat(service.list(me, null, null, false).items()).as("不给条数用默认的一页").hasSize(7);
    }

    @Test
    void 只看得到自己在这一端的_同事的_别的企业同号用户的_自己在另一端的都看不到() {
        long mine = put(enterprise, 101, PortalSide.DOWNSTREAM, today(), "给我的");
        put(enterprise, 102, PortalSide.DOWNSTREAM, today(), "给同事的");
        put(otherEnterprise, 101, PortalSide.DOWNSTREAM, today(), "给别的企业同号用户的");
        put(enterprise, 101, PortalSide.UPSTREAM, today(), "给我在上游端的");

        assertThat(service.list(me, null, 20, false).items()).extracting(InboxMessage::messageId)
                .containsExactly(externalId(today(), mine));
        assertThat(service.unreadCount(me).count()).isEqualTo(1);
        assertThat(service.list(colleague, null, 20, false).items()).extracting(InboxMessage::title)
                .containsExactly("给同事的");
        assertThat(service.list(stranger, null, 20, false).items()).extracting(InboxMessage::title)
                .containsExactly("给别的企业同号用户的");

        // 同一个账号切到上游端以后，看到的是上游端的那一条
        LoginAccount dual = new LoginAccount(101, "it_dual", "双身份用户", enterprise, "测试企业", "测试企业",
                Map.of(PortalSide.UPSTREAM, Set.of(Role.UP_ADMIN.code()), PortalSide.DOWNSTREAM,
                        Set.of(Role.DN_ADMIN.code())));
        assertThat(service.list(NotifyItDb.session(dual, PortalSide.UPSTREAM), null, 20, false).items())
                .extracting(InboxMessage::title).containsExactly("给我在上游端的");
    }

    @Test
    void 平台人员的消息记在企业0下面_企业用户看不到() {
        LoginSession operator = NotifyItDb.session(NotifyItDb.platformAccount(900_000 + enterprise % 1000,
                Role.OP_OPERATOR.code()), PortalSide.PLATFORM);
        long userId = operator.account().userId();
        long id = put(0, userId, PortalSide.PLATFORM, today(), "给运营的");

        assertThat(service.list(operator, null, 20, false).items()).extracting(InboxMessage::messageId)
                .contains(externalId(today(), id));
        assertThat(service.markRead(operator, List.of(externalId(today(), id)))).isEqualTo(1);
        assertThat(service.list(me, null, 20, false).items()).isEmpty();
    }

    @Test
    void 标已读_只能标自己的_别人的消息标不了也不报错_再标一次不重复计() {
        long mine = put(enterprise, 101, PortalSide.DOWNSTREAM, today(), "给我的");
        long colleagues = put(enterprise, 102, PortalSide.DOWNSTREAM, today(), "给同事的");
        long strangers = put(otherEnterprise, 101, PortalSide.DOWNSTREAM, today(), "给别的企业的");
        long upstream = put(enterprise, 101, PortalSide.UPSTREAM, today(), "给我在上游端的");

        int marked = service.markRead(me, List.of(externalId(today(), mine), externalId(today(), colleagues),
                externalId(today(), strangers), externalId(today(), upstream), externalId(today(), 424242L)));

        assertThat(marked).isEqualTo(1);
        InboxMessage read = service.list(me, null, 20, false).items().get(0);
        assertThat(read.read()).isTrue();
        assertThat(read.readAt()).isEqualTo(NotifyTime.now(clock));
        assertThat(service.unreadCount(me).count()).isZero();
        assertThat(service.unreadCount(colleague).count()).as("同事的还是未读").isEqualTo(1);
        assertThat(service.unreadCount(stranger).count()).as("别的企业的还是未读").isEqualTo(1);
        assertThat(app.queryForObject("SELECT read_flag FROM " + tables.inbox()
                + " WHERE enterprise_id = ? AND msg_date = ? AND message_id = ?", Integer.class, enterprise,
                today(), upstream)).as("自己在另一端的也没有被标").isZero();

        assertThat(service.markRead(me, List.of(externalId(today(), mine)))).as("已经读过").isZero();
    }

    @Test
    void 全部标已读_只标自己在这一端的() {
        for (int i = 0; i < 5; i++) {
            put(enterprise, 101, PortalSide.DOWNSTREAM, today().minusDays(i), "给我的" + i);
        }
        put(enterprise, 102, PortalSide.DOWNSTREAM, today(), "给同事的");
        put(enterprise, 101, PortalSide.UPSTREAM, today(), "给我在上游端的");

        assertThat(service.markAllRead(me)).isEqualTo(5);

        assertThat(service.unreadCount(me).count()).isZero();
        assertThat(service.unreadCount(colleague).count()).isEqualTo(1);
        assertThat(app.queryForObject("SELECT COUNT(*) FROM " + tables.inbox()
                + " WHERE enterprise_id = ? AND read_flag = 0", Integer.class, enterprise)).isEqualTo(2);
        assertThat(service.markAllRead(me)).isZero();
    }

    @Test
    void 未读数最多数到上限_超过了告诉页面还有更多() {
        properties.getInbox().setUnreadCap(5);
        for (int i = 0; i < 4; i++) {
            put(enterprise, 101, PortalSide.DOWNSTREAM, today(), "消息" + i);
        }
        assertThat(service.unreadCount(me)).isEqualTo(new NotifyInboxService.UnreadCount(4, false));

        put(enterprise, 101, PortalSide.DOWNSTREAM, today(), "第五条");
        assertThat(service.unreadCount(me)).isEqualTo(new NotifyInboxService.UnreadCount(5, false));

        put(enterprise, 101, PortalSide.DOWNSTREAM, today(), "第六条");
        put(enterprise, 101, PortalSide.DOWNSTREAM, today(), "第七条");
        assertThat(service.unreadCount(me)).isEqualTo(new NotifyInboxService.UnreadCount(5, true));
    }

    @Test
    void 只看最近若干天的_更早的不在列表里_不计未读_也标不了() {
        properties.getInbox().setVisibleDays(7);
        LocalDate old = today().minusDays(7);
        long oldId = put(enterprise, 101, PortalSide.DOWNSTREAM, old, "八天前的");
        long edge = put(enterprise, 101, PortalSide.DOWNSTREAM, today().minusDays(6), "第七天的");

        assertThat(service.list(me, null, 20, false).items()).extracting(InboxMessage::messageId)
                .containsExactly(externalId(today().minusDays(6), edge));
        assertThat(service.unreadCount(me).count()).isEqualTo(1);
        assertThat(service.markRead(me, List.of(externalId(old, oldId)))).isZero();
        assertThat(service.markAllRead(me)).isEqualTo(1);
    }

    @Test
    void 参数不对_直接拒绝() {
        assertThatThrownBy(() -> service.list(me, null, 0, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.list(me, null, 101, false)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.list(me, "not-a-cursor", 20, false))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.INVALID_FIELD_FORMAT));
        assertThatThrownBy(() -> service.markRead(me, List.of())).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.markRead(me, List.of("1 OR 1=1"))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.markRead(me, List.of("20261129-0"))).isInstanceOf(BizException.class);
        List<String> tooMany = new ArrayList<>();
        for (int i = 1; i <= 101; i++) {
            tooMany.add("20261129-" + i);
        }
        assertThatThrownBy(() -> service.markRead(me, tooMany)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> service.unreadCount(null))
                .isInstanceOfSatisfying(BizException.class,
                        e -> assertThat(e.errorCode()).isEqualTo(CommonErrorCode.UNAUTHENTICATED));
    }
}
