package com.sdp.notify.template;

import com.sdp.common.notify.NotifyEvent;
import com.sdp.notify.NotifyChannel;
import java.time.LocalDateTime;

/**
 * 一个事件在一个通道上现在怎么发：后台改过就是改过的值，没改过就是代码里登记的默认值。
 *
 * @param event               通知事件
 * @param channel             通道
 * @param enabled             这个事件走不走这个通道
 * @param title               站内信的标题模板；外部通道为空串
 * @param body                站内信的正文模板；外部通道为空串
 * @param channelTemplateCode 外部通道在货袋子那边报备的模板编码；站内信、没有填的为空串
 * @param customized          后台改过没有
 * @param version             版本号；没改过是 0。保存、恢复默认时要带上，对不上就是别人已经改过
 * @param updatedBy           谁改的；没改过是 0
 * @param updatedAt           什么时候改的；没改过为 null
 */
public record ChannelSetting(NotifyEvent event, NotifyChannel channel, boolean enabled, String title, String body,
                             String channelTemplateCode, boolean customized, int version, long updatedBy,
                             LocalDateTime updatedAt) {
}
