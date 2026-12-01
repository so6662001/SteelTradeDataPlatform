package com.sdp.enterprise.scope;

import com.sdp.enterprise.EnterpriseTime;
import com.sdp.enterprise.scope.persistence.biz.JdbcScopeOutRequestStore;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import org.springframework.transaction.support.TransactionOperations;

/**
 * 记“厂家账号请求了资格大类之外的品类”（PV-116、OP-26）。请求在哪里被拒绝，就在哪里调这里记一笔；
 * 这里只记数、告警，不负责拒绝。按（天、企业、账号、大类、入口）累加，不记明细。
 *
 * <p>一个键一天里第一次出现时给安全审计员发一条“范围外品类的请求”，后面的只加次数：同一个账号反复试不会刷屏。
 * 记数和通知在一个业务库事务里。
 *
 * <p>统计引擎、导出、数据拉取在后面的任务里做，现在还没有调用方。
 */
public class ScopeOutOfScopeRecorder {

    static final int MAX_KEY = 64;
    static final int MAX_CODE = 32;

    private final JdbcScopeOutRequestStore requests;
    private final ScopeChangeNotifier notifier;
    private final TransactionOperations bizTransaction;
    private final Clock clock;

    public ScopeOutOfScopeRecorder(JdbcScopeOutRequestStore requests, ScopeChangeNotifier notifier,
            TransactionOperations bizTransaction, Clock clock) {
        this.requests = requests;
        this.notifier = notifier;
        this.bizTransaction = bizTransaction;
        this.clock = clock;
    }

    /**
     * 记一次。
     *
     * @param enterpriseId   发起请求的账号所在的厂家
     * @param enterpriseName 厂家名称（监控列表里显示）
     * @param accountKey     账号的标识：人是 U: 加用户标识，接口应用是 A: 加应用标识；最长 64 个字符
     * @param accountLabel   账号给人看的名字
     * @param categoryCode   请求的大类
     * @return 是不是这个键今天的第一次
     */
    public boolean record(long enterpriseId, String enterpriseName, String accountKey, String accountLabel,
            String categoryCode, ScopeRequestEntry entry) {
        Objects.requireNonNull(entry, "entry");
        if (accountKey == null || accountKey.isBlank() || accountKey.length() > MAX_KEY || categoryCode == null
                || categoryCode.isBlank() || categoryCode.length() > MAX_CODE) {
            throw new IllegalArgumentException("账号标识和大类编码要有，账号标识最长 " + MAX_KEY + " 个字符，大类编码最长 "
                    + MAX_CODE + " 个");
        }
        Boolean first = bizTransaction.execute(tx -> {
            LocalDateTime now = EnterpriseTime.now(clock);
            boolean firstToday = requests.add(now.toLocalDate(), enterpriseId, accountKey, categoryCode,
                    entry.name(), cut(enterpriseName, 200), cut(accountLabel, 100), now);
            if (firstToday) {
                notifier.outOfScope(now.toLocalDate(), enterpriseId, accountKey, categoryCode, entry.name());
            }
            return firstToday;
        });
        return Boolean.TRUE.equals(first);
    }

    private static String cut(String text, int max) {
        String value = text == null ? "" : text.trim();
        return value.length() > max ? value.substring(0, max) : value;
    }
}
