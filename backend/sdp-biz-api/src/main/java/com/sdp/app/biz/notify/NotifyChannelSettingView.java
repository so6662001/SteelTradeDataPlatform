package com.sdp.app.biz.notify;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.sdp.notify.NotifyChannel;
import com.sdp.notify.NotifyTime;
import com.sdp.notify.template.ChannelSetting;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.time.OffsetDateTime;

/**
 * 一个通知事件在一个通道上现在的设置（契约的 NotifyChannelSetting）。
 *
 * @param channel             通道
 * @param channelName         通道的名称
 * @param enabled             发不发
 * @param switchable          能不能在后台开关；站内信不能关
 * @param title               站内信的标题模板；外部通道不返回
 * @param body                站内信的正文模板；外部通道不返回
 * @param channelTemplateCode 外部通道在货袋子那边报备的模板编码；站内信、还没有填的不返回
 * @param customized          后台改过没有
 * @param version             版本号；没改过的是 0
 * @param updatedAt           上一次是什么时候改的；没改过时不返回
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotifyChannelSettingView(
        @Schema(requiredMode = RequiredMode.REQUIRED) NotifyChannel channel,
        @Schema(requiredMode = RequiredMode.REQUIRED) String channelName,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean enabled,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean switchable,
        String title,
        String body,
        String channelTemplateCode,
        @Schema(requiredMode = RequiredMode.REQUIRED) boolean customized,
        @Schema(requiredMode = RequiredMode.REQUIRED) int version,
        OffsetDateTime updatedAt) {

    static NotifyChannelSettingView of(ChannelSetting setting) {
        boolean inbox = setting.channel() == NotifyChannel.INBOX;
        return new NotifyChannelSettingView(setting.channel(), setting.channel().label(), setting.enabled(), !inbox,
                inbox ? setting.title() : null, inbox ? setting.body() : null,
                inbox || setting.channelTemplateCode().isEmpty() ? null : setting.channelTemplateCode(),
                setting.customized(), setting.version(),
                setting.updatedAt() == null ? null : setting.updatedAt().atZone(NotifyTime.ZONE).toOffsetDateTime());
    }
}
