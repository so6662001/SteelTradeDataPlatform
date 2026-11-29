package com.sdp.app.biz.session;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Schema.RequiredMode;
import java.util.List;

/**
 * 当前会话（契约的 Session）。可以没有的字段取不到时不返回。契约里必有的字段标了 REQUIRED，
 * 这样应用输出的接口文档才和契约对得上。
 *
 * @param userName     显示用的姓名
 * @param account      登录账号
 * @param orgName      企业全称；平台运营人员是所在部门的名称
 * @param orgShortName 企业简称，可以没有
 * @param portal       当前所在的端
 * @param portals      这个账号有哪几种身份
 * @param roles        在当前端里生效的角色编码
 * @param roleName     显示用的角色名称，多个用顿号连接；没有生效的角色时不返回
 * @param upstream     上游身份才有
 * @param unreadCount  未读消息数。消息中心是货袋子的功能，现在取不到，不返回
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SessionView(
        @Schema(requiredMode = RequiredMode.REQUIRED) String userName,
        @Schema(requiredMode = RequiredMode.REQUIRED) String account,
        @Schema(requiredMode = RequiredMode.REQUIRED) String orgName,
        String orgShortName,
        @Schema(requiredMode = RequiredMode.REQUIRED) PortalCode portal,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<PortalCode> portals,
        @Schema(requiredMode = RequiredMode.REQUIRED) List<String> roles,
        String roleName,
        UpstreamContextView upstream,
        Integer unreadCount) {
}
