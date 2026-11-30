package com.sdp.access;

import com.sdp.common.audit.AuditActor;
import com.sdp.common.audit.AuditActors;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 并行期到了让旧密钥失效（SM-06：轮换中 → 启用）。到时间执行的入口：{@link AccessRotationScheduler} 定时调它，
 * 也可以由别的调度直接调 {@link #finishDue}。
 *
 * <p>几个实例同时跑也没事：改状态是带条件的更新，同一个应用只有一个实例改得成，别的在留痕里记一条失败。
 * 旧密钥能不能验签不等这个任务：网关读到的每把密钥都带着“到什么时候失效”，过了那一刻就不认，
 * 任务晚跑几分钟只是状态晚一点从轮换中回到启用。
 */
public class AccessRotationFinisher {

    /** 留痕里系统任务的名字。 */
    public static final String TASK = "access-rotation-finish";

    private static final Logger log = LoggerFactory.getLogger(AccessRotationFinisher.class);

    private final AccessAppSupport support;

    public AccessRotationFinisher(AccessAppSupport support) {
        this.support = support;
    }

    /**
     * 把并行期已经到了的应用放回启用，旧密钥失效。
     *
     * @param limit 这一次最多处理多少个
     * @return 处理成了多少个
     */
    public int finishDue(int limit) {
        List<AccessApp> due = support.apps().dueRotations(support.now(), limit);
        int finished = 0;
        for (AccessApp app : due) {
            try {
                AuditActors.runAs(AuditActor.systemOnBehalfOf(app.enterpriseId(), TASK),
                        () -> support.finishRotation(app));
                finished++;
            } catch (RuntimeException e) {
                // 不带异常的消息：只说哪个应用、什么类型的错
                log.warn("并行期结束的处理没有做成，下一轮再试。appId={} 原因={}", app.appId(), e.getClass().getSimpleName());
            }
        }
        return finished;
    }
}
