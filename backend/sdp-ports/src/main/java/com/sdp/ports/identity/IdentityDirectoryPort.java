package com.sdp.ports.identity;

import com.sdp.common.auth.LoginAccount;
import java.util.List;

/**
 * 账号目录的端口：一家企业里有哪些账号开通了本板块的身份、各带什么角色；平台运营人员有哪些。
 *
 * <p>通知组件（T-M0-11）用它按“企业加角色”“平台角色”找通知的接收人。账号和角色在货袋子那边，
 * 本板块不存、不改，所以要问货袋子；和 {@link IdentityPort} 分成两个接口，是因为登录解析每个请求都要调，
 * 目录查询只有后台任务调，货袋子那边很可能也是两个接口。
 *
 * <p>返回的是账号的原样内容，和登录解析出来的一样：角色编码没有核对过，“安全审计员与运营互斥”这类规则
 * 由调用方自己套（和登录时的规则一致）。已经停用的账号不返回。
 *
 * <p>货袋子连不上、超时的时候抛 {@code PortErrorCode.UPSTREAM_UNAVAILABLE} 或 {@code UPSTREAM_TIMEOUT}，
 * 调用方稍后重试；<b>不能</b>当成“这家企业没有人”。
 */
public interface IdentityDirectoryPort {

    /**
     * 一家企业里开通了本板块身份（上游或下游）的全部账号。不认识这家企业、或者这家企业没有人开通时为空。
     *
     * @param enterpriseId 企业标识，正数
     */
    List<LoginAccount> listEnterpriseAccounts(long enterpriseId);

    /** 全部平台运营人员的账号。 */
    List<LoginAccount> listPlatformAccounts();
}
