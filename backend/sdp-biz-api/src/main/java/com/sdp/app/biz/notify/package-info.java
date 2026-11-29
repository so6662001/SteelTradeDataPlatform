/**
 * 通知组件的页面接口（契约 contracts/openapi/sdp-biz-api.yaml 里 notify 标签下的操作）：
 * 平台运营后台配置通知模板和通道；三个端的人看自己的站内信。
 *
 * <p>规则都在通知组件（com.sdp.notify）的两个服务里，这里只做接口和结构的转换。谁能配模板、站内信是谁的，
 * 由服务按登录会话判断，不看请求里的任何东西。
 */
package com.sdp.app.biz.notify;
