package com.sdp.enterprise.scope;

import com.sdp.common.notify.NotificationPublisher;
import com.sdp.common.notify.NotificationRequest;
import com.sdp.common.notify.NotifyEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 可见范围变更要发的通知（PRD 08 第 8 节）：
 * 进入待复核 → 给运营“待审核：范围变更复核”；复核通过、到生效日执行 → 给厂家的企业管理员“范围变更已复核、已生效”；
 * 有账号请求了范围外的品类 → 给安全审计员“范围外品类的请求”。
 *
 * <p>都在业务事务里发布：通知和业务变更一起提交、一起回滚。应用里没有通知组件时只写日志。
 * 增加的变更单进入待资格审核时给运营的“资格初审”、资格审核的结论给厂家的通知，由厂家资格认证那边发，这里不重复。
 * 复核驳回、撤回在 PRD 08 第 8 节里没有对应的通知事件，不发。
 */
public class ScopeChangeNotifier {

    static final String ITEM_REVIEW = "范围变更复核";
    static final String ITEM_OUT_OF_SCOPE = "范围外品类的请求";
    static final String STATUS_REVIEWED = "已复核";
    static final String STATUS_EFFECTIVE = "已生效";

    private static final Logger log = LoggerFactory.getLogger(ScopeChangeNotifier.class);

    private final NotificationPublisher publisher;

    /** @param publisher 通知组件的发布入口；应用里没有就传 null */
    public ScopeChangeNotifier(NotificationPublisher publisher) {
        this.publisher = publisher;
    }

    /** 变更单进入了待复核。change 是变更以后的样子。 */
    public void pendingReview(ScopeChange change) {
        publish(NotificationRequest.of(NotifyEvent.OP_PENDING_REVIEW).dedupKey(key(change, "review"))
                .variable("item", ITEM_REVIEW).build());
    }

    /** 复核通过了。change 是变更以后的样子。 */
    public void reviewed(ScopeChange change) {
        publish(NotificationRequest.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS).enterprise(change.enterpriseId())
                .dedupKey(key(change, "reviewed")).variable("status", STATUS_REVIEWED).build());
    }

    /** 到生效日执行了。change 是变更以后的样子。 */
    public void effective(ScopeChange change) {
        publish(NotificationRequest.of(NotifyEvent.UP_SCOPE_CHANGE_PROGRESS).enterprise(change.enterpriseId())
                .dedupKey(key(change, "effective")).variable("status", STATUS_EFFECTIVE).build());
    }

    /** 一个账号在这一天第一次从这个入口请求了这个范围外的大类。同一天同一个键只算一次。 */
    public void outOfScope(LocalDate day, long enterpriseId, String accountKey, String categoryCode, String entry) {
        publish(NotificationRequest.of(NotifyEvent.OP_SECURITY_REVIEW_PENDING)
                .dedupKey(outOfScopeKey(day, enterpriseId, accountKey, categoryCode, entry))
                .variable("item", ITEM_OUT_OF_SCOPE).build());
    }

    /**
     * 幂等键最长 64 个字符、只收字母数字和几个符号，账号标识和大类编码放不进去：把（账号、大类、入口）摘要成 16 个十六进制字符。
     * 分隔用的是这三项里都不该出现的换行。
     */
    static String outOfScopeKey(LocalDate day, long enterpriseId, String accountKey, String categoryCode,
            String entry) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((accountKey + "\n" + categoryCode + "\n" + entry).getBytes(StandardCharsets.UTF_8));
            return "scope-out-" + day + "-" + enterpriseId + "-" + HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("这台机器上没有 SHA-256", e);
        }
    }

    /** 幂等键带状态版本号：同一次变更重复发布只算一次。 */
    private static String key(ScopeChange change, String what) {
        return "scope-change-" + change.changeId() + "-" + what + "-" + change.statusVersion();
    }

    private void publish(NotificationRequest request) {
        if (publisher == null) {
            log.info("应用里没有通知组件，这条通知没有发出。{}", request);
            return;
        }
        publisher.publish(request);
    }
}
