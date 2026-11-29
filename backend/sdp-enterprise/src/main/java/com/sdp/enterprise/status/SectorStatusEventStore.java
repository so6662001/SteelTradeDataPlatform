package com.sdp.enterprise.status;

import java.time.Duration;
import java.util.List;

/**
 * 状态变更事件的发件箱。事件和状态的更新在同一个业务库事务里写进来；发出去以后在这里标记。
 */
public interface SectorStatusEventStore {

    /**
     * 写一个待发出的事件。必须在改状态的那个事务里调用。
     *
     * @param actorUserId 触发人的用户标识；系统任务为 null。只留在库里，不随事件发出去
     * @param reason      依据；没有为 null。只留在库里，不随事件发出去
     */
    void append(SectorStatusChangedEvent event, Long actorUserId, String reason);

    /** 一家企业还没发出的事件，按版本号从小到大，最多 limit 个。 */
    List<SectorStatusChangedEvent> pendingOf(long enterpriseId, int limit);

    /** 有待发出事件的企业：企业标识大于 afterEnterpriseId 的，从小到大，最多 limit 家。 */
    List<Long> enterprisesWithPending(long afterEnterpriseId, int limit);

    /**
     * 占用一个待发出的事件，占用期内别的实例不会再发它。
     *
     * @return 占到了返回 true；已经发出、或者别人正占着，返回 false
     */
    boolean claim(long enterpriseId, long statusVersion, Duration hold);

    /** 全部订阅方处理完了，标成已发出。 */
    void markDispatched(long enterpriseId, long statusVersion);

    /** 没发成，放开占用，等下一次补发。 */
    void release(long enterpriseId, long statusVersion);
}
