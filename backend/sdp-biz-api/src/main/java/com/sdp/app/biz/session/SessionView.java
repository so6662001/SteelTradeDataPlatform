package com.sdp.app.biz.session;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * 当前会话（契约的 Session）。可以没有的字段取不到时不返回。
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
public record SessionView(String userName, String account, String orgName, String orgShortName, PortalCode portal,
                          List<PortalCode> portals, List<String> roles, String roleName,
                          UpstreamContextView upstream, Integer unreadCount) {
}
