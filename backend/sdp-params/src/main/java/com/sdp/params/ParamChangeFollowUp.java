package com.sdp.params;

import java.time.LocalDateTime;

/**
 * 某些对象的变更生效时要跟着改别的内容的，登记一个这样的组件。参数中心在两处调用它：
 * <ul>
 *   <li>提交时（{@link #impactAtSubmit}）：只算不写，算出来的影响说明随变更单存下，复核的人、看历史的人都看得到；</li>
 *   <li>生效时（{@link #onActivated}）：在让变更生效的同一个事务里，按那一刻的实际情况把该跟着改的改掉。
 *       和变更生效一起成、一起不成，读的一方不会读到“变更生效了、跟着改的还没改”的半截。</li>
 * </ul>
 *
 * <p>现在只有一处用：“品名以下查询的整周期”的全平台默认值改粗时，已单独设、比新默认值更细的大类随新默认值一起变粗
 * （T-M4-25，业务方 2026-12-03 确认）。
 */
public interface ParamChangeFollowUp {

    /** 这个对象的变更归不归这个组件管。 */
    boolean appliesTo(String paramType, String objectKey);

    /**
     * 提交时算影响说明。不许写任何东西。
     *
     * @param beforeValue 提交时现行的内容；之前没有内容为 null
     * @param afterValue  变更后的内容（已经整理过）
     * @return 这种变更没有影响说明时为 null；有而没有受影响的对象时是 {@link ParamChangeImpact#none()}
     */
    default ParamChangeImpact impactAtSubmit(String objectKey, String beforeValue, String afterValue) {
        return null;
    }

    /**
     * 变更生效的事务里调用，这时变更的新内容已经写进“此刻生效的内容”。抛异常则整条变更这一次不生效，下一轮再试。
     *
     * @param versionNo 这条变更生效得到的版本号
     * @return 实际跟着改了什么，记进这条变更生效的审计；没有要跟着改的为 null
     */
    default ParamChangeImpact onActivated(ParamChange change, int versionNo, LocalDateTime now) {
        return null;
    }
}
