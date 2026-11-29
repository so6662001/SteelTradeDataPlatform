package com.sdp.app.biz.notify;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 保存模板的请求（契约的 NotifySaveTemplateRequest）。是哪个事件、哪个通道在地址里；谁在改从登录态来。
 *
 * @param enabled             这个通道发不发
 * @param title               站内信的标题模板；外部通道不传
 * @param body                站内信的正文模板；外部通道不传
 * @param channelTemplateCode 外部通道的模板编码；站内信不传
 * @param expectedVersion     页面上看到的版本号
 */
public record NotifySaveTemplateRequest(@NotNull Boolean enabled, String title, String body,
                                        String channelTemplateCode, @NotNull @Min(0) Integer expectedVersion) {
}
