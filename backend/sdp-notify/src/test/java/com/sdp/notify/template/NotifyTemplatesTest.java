package com.sdp.notify.template;

import static org.assertj.core.api.Assertions.assertThat;

import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.notify.NotifyRecipientKind;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.persistence.biz.JdbcNotifyTemplateStore;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class NotifyTemplatesTest {

    private static final NotifyEvent REVIEW = NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT;
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 29, 10, 0);

    private static JdbcNotifyTemplateStore.Row row(NotifyEvent event, NotifyChannel channel, boolean enabled,
            String title, String body, String code) {
        return new JdbcNotifyTemplateStore.Row(event.code(), channel.name(), enabled, title, body, code, 3, 77L, AT);
    }

    @Test
    void 没有改过_发给用户的事件_站内信开着用默认模板_外部通道都关着() {
        for (NotifyEvent event : NotifyEvent.values()) {
            if (event.recipientKind() == NotifyRecipientKind.CONTACT) {
                continue;
            }
            ChannelSetting inbox = NotifyTemplates.effective(event, NotifyChannel.INBOX, null);
            assertThat(inbox.enabled()).as(event.name()).isTrue();
            assertThat(inbox.title()).isEqualTo(event.defaultTitle());
            assertThat(inbox.body()).isEqualTo(event.defaultBody());
            assertThat(inbox.customized()).isFalse();
            assertThat(inbox.version()).isZero();
            for (NotifyChannel channel : NotifyChannel.values()) {
                assertThat(NotifyTemplates.applicable(event, channel)).isTrue();
                if (channel.external()) {
                    ChannelSetting setting = NotifyTemplates.effective(event, channel, null);
                    assertThat(setting.enabled()).as(event + "/" + channel).isFalse();
                    assertThat(setting.channelTemplateCode()).isEmpty();
                }
            }
        }
    }

    @Test
    void 发给联系人的事件_只有短信_默认开着_用登记的模板编码() {
        for (NotifyEvent event : new NotifyEvent[] {NotifyEvent.DN_INVITE_SMS,
                NotifyEvent.DN_ACCEPTANCE_SCOPE_OPENED}) {
            assertThat(NotifyTemplates.applicable(event, NotifyChannel.SMS)).isTrue();
            assertThat(NotifyTemplates.applicable(event, NotifyChannel.INBOX)).isFalse();
            assertThat(NotifyTemplates.applicable(event, NotifyChannel.EMAIL)).isFalse();
            assertThat(NotifyTemplates.applicable(event, NotifyChannel.WECHAT)).isFalse();

            ChannelSetting sms = NotifyTemplates.effective(event, NotifyChannel.SMS, null);
            assertThat(sms.enabled()).isTrue();
            assertThat(sms.channelTemplateCode()).isEqualTo(event.defaultSmsTemplateCode());
            assertThat(NotifyTemplates.effective(event, NotifyChannel.INBOX, null).enabled()).isFalse();
            assertThat(NotifyTemplates.effective(event, NotifyChannel.INBOX,
                    row(event, NotifyChannel.INBOX, true, "标题", "正文", "")).enabled())
                    .as("库里就算有一行，不能配的通道也不发").isFalse();
        }
    }

    @Test
    void 后台改过的_按改过的算() {
        ChannelSetting inbox = NotifyTemplates.effective(REVIEW, NotifyChannel.INBOX,
                row(REVIEW, NotifyChannel.INBOX, true, "审核有结果了", "结果是{result}", ""));
        assertThat(inbox.title()).isEqualTo("审核有结果了");
        assertThat(inbox.body()).isEqualTo("结果是{result}");
        assertThat(inbox.customized()).isTrue();
        assertThat(inbox.version()).isEqualTo(3);
        assertThat(inbox.updatedBy()).isEqualTo(77L);
        assertThat(inbox.updatedAt()).isEqualTo(AT);

        ChannelSetting sms = NotifyTemplates.effective(REVIEW, NotifyChannel.SMS,
                row(REVIEW, NotifyChannel.SMS, true, "", "", "SDP_REVIEW_RESULT"));
        assertThat(sms.enabled()).isTrue();
        assertThat(sms.channelTemplateCode()).isEqualTo("SDP_REVIEW_RESULT");

        ChannelSetting closed = NotifyTemplates.effective(NotifyEvent.DN_INVITE_SMS, NotifyChannel.SMS,
                row(NotifyEvent.DN_INVITE_SMS, NotifyChannel.SMS, false, "", "", "SDP_INVITE"));
        assertThat(closed.enabled()).as("邀请短信可以在后台关掉").isFalse();
    }

    @Test
    void 库里的内容现在用不了_退回默认内容_版本号照旧() {
        ChannelSetting renamed = NotifyTemplates.effective(REVIEW, NotifyChannel.INBOX,
                row(REVIEW, NotifyChannel.INBOX, true, "审核结果", "结果是{oldName}", ""));
        assertThat(renamed.title()).isEqualTo(REVIEW.defaultTitle());
        assertThat(renamed.body()).isEqualTo(REVIEW.defaultBody());
        assertThat(renamed.enabled()).isTrue();
        assertThat(renamed.customized()).isTrue();
        assertThat(renamed.version()).isEqualTo(3);

        ChannelSetting inboxOff = NotifyTemplates.effective(REVIEW, NotifyChannel.INBOX,
                row(REVIEW, NotifyChannel.INBOX, false, "审核结果", "结果是{result}", ""));
        assertThat(inboxOff.enabled()).as("站内信不能关：库里被改成关的也照发").isTrue();

        ChannelSetting figure = NotifyTemplates.effective(REVIEW, NotifyChannel.INBOX,
                row(REVIEW, NotifyChannel.INBOX, true, "审核结果", "本月销量 5000 吨", ""));
        assertThat(figure.body()).as("带数量的模板不用").isEqualTo(REVIEW.defaultBody());

        ChannelSetting noCode = NotifyTemplates.effective(REVIEW, NotifyChannel.SMS,
                row(REVIEW, NotifyChannel.SMS, true, "", "", ""));
        assertThat(noCode.enabled()).as("打开了却没有模板编码的外部通道不发").isFalse();
        ChannelSetting badCode = NotifyTemplates.effective(REVIEW, NotifyChannel.SMS,
                row(REVIEW, NotifyChannel.SMS, true, "", "", "有 空格"));
        assertThat(badCode.enabled()).isFalse();
    }

    @Test
    void 通道模板编码的写法() {
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("SDP_INVITE").matches()).isTrue();
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("sms.tpl-01").matches()).isTrue();
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("A".repeat(64)).matches()).isTrue();
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("A".repeat(65)).matches()).isFalse();
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("_SDP").matches()).isFalse();
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("").matches()).isFalse();
        assertThat(NotifyTemplates.CHANNEL_TEMPLATE_CODE.matcher("UNKNOWN 模板").matches()).isFalse();
        assertThat(NotifyTemplates.key("UP_X", "SMS")).isEqualTo("UP_X/SMS");
    }
}
