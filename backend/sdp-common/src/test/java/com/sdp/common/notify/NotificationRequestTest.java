package com.sdp.common.notify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sdp.common.error.BizException;
import java.time.LocalDate;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class NotificationRequestTest {

    private static void assertRejected(ThrowingCallable build) {
        assertThatThrownBy(build).isInstanceOfSatisfying(BizException.class, e -> {
            assertThat(e.errorCode()).isEqualTo(NotifyErrorCode.PUBLISH_REJECTED);
            assertThat(e.getMessage()).as("对外的提示是固定的，不带内容").isEqualTo(NotifyErrorCode.PUBLISH_REJECTED.message());
        });
    }

    private static NotificationRequest.Builder review() {
        return NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).enterprise(9_500_001L)
                .dedupKey("qual-1").variable("result", "通过");
    }

    @Test
    void 按角色找接收人的事件_给企业_幂等键_变量就够了() {
        NotificationRequest request = review().occurredOn(LocalDate.of(2026, 11, 29)).build();

        assertThat(request.event()).isEqualTo(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT);
        assertThat(request.enterpriseId()).isEqualTo(9_500_001L);
        assertThat(request.enterpriseKey()).isEqualTo(9_500_001L);
        assertThat(request.dedupKey()).isEqualTo("qual-1");
        assertThat(request.occurredOn()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(request.variables()).containsEntry("result", "通过");
        assertThat(request.recipientUserIds()).isEmpty();
        assertThat(request.externalMobile()).isNull();
        assertThat(review().build().occurredOn()).as("不给日期，由发布器按当天算").isNull();
    }

    @Test
    void 给平台人员的事件_没有接收企业_库里记0() {
        NotificationRequest request = NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey("review-1")
                .variable("item", "准入").build();

        assertThat(request.enterpriseId()).isNull();
        assertThat(request.enterpriseKey()).isZero();
        assertRejected(() -> NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).enterprise(9_500_001L)
                .dedupKey("review-1").variable("item", "准入").build());
    }

    @Test
    void 给企业的事件_必须写明企业() {
        assertRejected(() -> NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT).dedupKey("qual-1")
                .variable("result", "通过").build());
        assertRejected(() -> review().enterprise(0).build());
        assertRejected(() -> review().enterprise(-5).build());
    }

    @Test
    void 幂等键_有长度和字符的限制() {
        assertThat(review().dedupKey("order:2026-11-29_A.b").build().dedupKey()).isEqualTo("order:2026-11-29_A.b");
        assertThat(review().dedupKey("k".repeat(64)).build().dedupKey()).hasSize(64);
        assertRejected(() -> review().dedupKey(null).build());
        assertRejected(() -> review().dedupKey("").build());
        assertRejected(() -> review().dedupKey("k".repeat(65)).build());
        assertRejected(() -> review().dedupKey("有 空格").build());
        assertRejected(() -> review().dedupKey("a/b").build());
    }

    @Test
    void 变量不对_带了数量金额_拒绝() {
        assertRejected(() -> review().variable("result", "销量 5000 吨").build());
        assertRejected(() -> review().variable("extra", "x").build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
                .enterprise(9_500_001L).dedupKey("qual-1").build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.DN_INVITE_SMS).enterprise(9_500_001L)
                .dedupKey("invite-1").variable("inviterName", "螺纹钢 5000 吨").variable("inviteCode", "A1")
                .toMobile("13800005555").build());
    }

    @Test
    void 按角色找的事件不能指定接收人_发布方指定用户的事件必须指定() {
        assertRejected(() -> review().toUser(11).build());
        assertRejected(() -> review().toMobile("13800005555").build());

        NotificationRequest export = NotificationRequest.of(NotifyEvent.UP_EXPORT_READY).enterprise(9_500_001L)
                .dedupKey("export-1").variable("exportNo", "EX-1").toUser(11).toUser(12).toUser(11).build();
        assertThat(export.recipientUserIds()).containsExactly(11L, 12L);
        assertRejected(() -> NotificationRequest.of(NotifyEvent.UP_EXPORT_READY).enterprise(9_500_001L)
                .dedupKey("export-1").variable("exportNo", "EX-1").build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.UP_EXPORT_READY).enterprise(9_500_001L)
                .dedupKey("export-1").variable("exportNo", "EX-1").toUser(0).build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.UP_EXPORT_READY).enterprise(9_500_001L)
                .dedupKey("export-1").variable("exportNo", "EX-1").toUser(11).toMobile("13800005555").build());
        NotificationRequest.Builder tooMany = NotificationRequest.of(NotifyEvent.UP_EXPORT_READY)
                .enterprise(9_500_001L).dedupKey("export-1").variable("exportNo", "EX-1");
        for (int i = 1; i <= 101; i++) {
            tooMany.toUser(i);
        }
        assertRejected(tooMany::build);
    }

    @Test
    void 发给联系人的事件_手机号和已注册用户二选一_平台发起的可以没有企业() {
        NotificationRequest byMobile = NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED)
                .dedupKey("scope-1").toMobile("13800005555").build();
        assertThat(byMobile.enterpriseKey()).isZero();
        assertThat(byMobile.externalMobile()).isEqualTo("13800005555");

        NotificationRequest byUser = NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED)
                .enterprise(9_500_001L).dedupKey("scope-2").toUser(11).build();
        assertThat(byUser.recipientUserIds()).containsExactly(11L);

        assertRejected(() -> NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).dedupKey("scope-3")
                .build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).enterprise(9_500_001L)
                .dedupKey("scope-3").toUser(11).toMobile("13800005555").build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).dedupKey("scope-3")
                .toUser(11).build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).dedupKey("scope-3")
                .toMobile("1380000555").build());
        assertRejected(() -> NotificationRequest.of(NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED).dedupKey("scope-3")
                .toMobile("+8613800005555").build());
    }

    @Test
    void 写进日志的样子_不带变量和手机号() {
        NotificationRequest request = NotificationRequest.of(NotifyEvent.DN_INVITE_SMS).enterprise(9_500_001L)
                .dedupKey("invite-1").variable("inviterName", "测试钢厂").variable("inviteCode", "INV-8K2M")
                .toMobile("13800005555").build();

        assertThat(request.toString()).contains("DN_INVITE_SMS").contains("invite-1").doesNotContain("13800005555")
                .doesNotContain("测试钢厂").doesNotContain("INV-8K2M");
    }

    @Test
    void 没有写是哪个事件_拒绝() {
        assertRejected(() -> NotificationRequest.of(null).dedupKey("x").build());
    }
}
