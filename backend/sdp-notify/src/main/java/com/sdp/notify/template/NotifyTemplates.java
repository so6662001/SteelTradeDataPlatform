package com.sdp.notify.template;

import com.sdp.common.notify.NotifyContentRules;
import com.sdp.common.notify.NotifyEvent;
import com.sdp.common.notify.NotifyRecipientKind;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.persistence.biz.JdbcNotifyTemplateStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 通道和模板的规则：哪个事件能配哪个通道，没有改过时默认是什么。投递和后台配置都按这里的算，免得两边不一致。
 *
 * <ul>
 *   <li>发给本板块用户的事件（按角色找、发布方指定用户）：站内信一定发，不能关（PRD 08 第 8 节“默认通道是站内信”），
 *       标题和正文可以改；短信、邮件、微信默认不发，后台填了货袋子那边报备的模板编码并打开以后才发。</li>
 *   <li>发给联系人的事件（邀请短信、受理范围扩大的通知）：只有短信，默认打开，用代码里登记的模板编码；
 *       接收人可能还没有注册，没有站内信。</li>
 *   <li>外部通道的文字在货袋子那边报备的模板里，本板块只传模板编码和变量，所以外部通道没有标题和正文。</li>
 * </ul>
 */
public final class NotifyTemplates {

    /** 外部通道模板编码的写法。 */
    public static final Pattern CHANNEL_TEMPLATE_CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.\\-]{0,63}");

    private static final Logger log = LoggerFactory.getLogger(NotifyTemplates.class);

    private NotifyTemplates() {
    }

    /** 这个事件能不能配这个通道。 */
    public static boolean applicable(NotifyEvent event, NotifyChannel channel) {
        if (event.recipientKind() == NotifyRecipientKind.CONTACT) {
            return channel == NotifyChannel.SMS;
        }
        return true;
    }

    /** 没有改过时的默认值。 */
    public static ChannelSetting defaults(NotifyEvent event, NotifyChannel channel) {
        if (channel == NotifyChannel.INBOX) {
            return new ChannelSetting(event, channel, applicable(event, channel), event.defaultTitle(),
                    event.defaultBody(), "", false, 0, 0, null);
        }
        boolean contactSms = event.recipientKind() == NotifyRecipientKind.CONTACT && channel == NotifyChannel.SMS;
        return new ChannelSetting(event, channel, contactSms, "", "",
                contactSms ? event.defaultSmsTemplateCode() : "", false, 0, 0, null);
    }

    /**
     * 现在生效的设置。
     *
     * @param row 后台改过的那一行；没有改过为 null
     */
    public static ChannelSetting effective(NotifyEvent event, NotifyChannel channel,
            JdbcNotifyTemplateStore.Row row) {
        if (row == null || !applicable(event, channel)) {
            return defaults(event, channel);
        }
        ChannelSetting saved = new ChannelSetting(event, channel, row.enabled(), row.titleTemplate(),
                row.bodyTemplate(), row.channelTemplateCode(), true, row.version(), row.updatedBy(),
                row.updatedAt());
        return usable(saved) ? saved : withDefaultContent(saved);
    }

    /** 把查出来的行按“事件编码/通道”做成索引。 */
    public static Map<String, JdbcNotifyTemplateStore.Row> index(List<JdbcNotifyTemplateStore.Row> rows) {
        Map<String, JdbcNotifyTemplateStore.Row> index = new HashMap<>();
        for (JdbcNotifyTemplateStore.Row row : rows) {
            index.put(key(row.eventCode(), row.channel()), row);
        }
        return index;
    }

    public static String key(String eventCode, String channel) {
        return eventCode + "/" + channel;
    }

    /**
     * 库里的行现在还能不能用。保存时都检查过，但事件的变量以后可能在代码里改名、删掉，旧模板就会引用不存在的变量；
     * 外部通道打开了却没有模板编码也发不了。
     */
    private static boolean usable(ChannelSetting saved) {
        if (saved.channel() == NotifyChannel.INBOX) {
            return saved.enabled()
                    && NotifyContentRules.checkTemplateText(saved.event(), saved.title(),
                            NotifyContentRules.MAX_TITLE_LENGTH).isEmpty()
                    && NotifyContentRules.checkTemplateText(saved.event(), saved.body(),
                            NotifyContentRules.MAX_BODY_LENGTH).isEmpty();
        }
        return !saved.enabled() || CHANNEL_TEMPLATE_CODE.matcher(saved.channelTemplateCode()).matches();
    }

    /** 库里的行用不了时退回默认内容，版本号等照旧（后台还要能看到这一行、把它改好）。 */
    private static ChannelSetting withDefaultContent(ChannelSetting saved) {
        log.warn("通知模板 {}/{} 在库里的内容现在用不了（多半是事件的变量在代码里改过），按默认的发",
                saved.event().code(), saved.channel());
        ChannelSetting fallback = defaults(saved.event(), saved.channel());
        return new ChannelSetting(saved.event(), saved.channel(), fallback.enabled(), fallback.title(),
                fallback.body(), fallback.channelTemplateCode(), true, saved.version(), saved.updatedBy(),
                saved.updatedAt());
    }
}
