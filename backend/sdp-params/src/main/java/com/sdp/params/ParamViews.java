package com.sdp.params;

import com.sdp.common.params.EffectiveParam;
import com.sdp.common.params.ParamDefinition;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 服务层交给页面接口的结果。里面“能不能”的几个字段都是按当前登录的人算好的，页面只管显示；
 * 真正执行时服务端还会再判一遍。
 */
public final class ParamViews {

    private ParamViews() {
    }

    /**
     * 一个变更类型。
     *
     * @param keyValue  是不是键值型（平台参数）；不是的就是整份规则型
     * @param canSubmit 这个类型里有没有当前的人能提交变更的对象
     * @param canReview 这个类型里有没有当前的人能复核的对象
     */
    public record TypeView(String code, String label, boolean keyValue, boolean canSubmit, boolean canReview) {
    }

    /**
     * 一条变更，连同当前的人能对它做什么。
     *
     * @param canApprove      能复核（通过或驳回）：待复核、不是自己提交的、有复核的权限
     * @param canWithdraw     能撤回：待复核、是自己提交的
     * @param canCancel       能申请生效前撤销：待生效，对这个对象（一起改是每一项）有提交变更的权限。不限原提交人
     * @param pair            这条变更是“一起改”的变更单里的一条时，这张变更单和别的各条变更；单项变更为 null
     * @param canReviewCancel 能复核（通过或驳回）撤销申请：撤销待复核、不是自己申请撤销的、有复核的权限
     * @param announceAt      公告的发出日：生效时间减提前天数。不提前公告的为 null
     * @param announcedAt     公告实际开始发出的时刻；还没发出为 null。一起改的各条都取主的一条上记的
     */
    public record ChangeView(ParamChange change, String typeLabel, boolean submittedByMe, boolean canApprove,
            boolean canWithdraw, boolean canCancel, PairView pair, boolean canReviewCancel,
            LocalDateTime announceAt, LocalDateTime announcedAt) {

        /** 公告是不是已经发出。按实际发没发记，不按日期算。 */
        public boolean announced() {
            return announcedAt != null;
        }
    }

    /**
     * 一条变更所属的“一起改”的变更单：一张变更单是两条或三条变更，一个申请编号，
     * 复核、驳回、撤回、申请撤销、复核撤销、生效都是整张单一起。
     *
     * @param pairId   变更单标识，就是主的一条（格子阈值 k）的变更标识
     * @param pairNo   变更单编号，就是那一个申请编号
     * @param lead     这一条是不是主的一条
     * @param partners 同一张变更单里别的各条变更：主的一条在前，其余按 k_价、最小回补批量的顺序
     */
    public record PairView(long pairId, String pairNo, boolean lead, List<ParamChange> partners) {

        /** 别的各条里的第一条。只有两条的变更单（原来的“两项一起改”）就是另一条。 */
        public ParamChange partner() {
            return partners.get(0);
        }
    }

    /**
     * 一个平台参数：定义、此刻生效的取值、在途的变更。
     *
     * @param value      此刻生效的取值（库里的写法）
     * @param valueLabel 给人看的写法
     * @param readable   库里的取值按现在的定义读不读得懂；读不懂时 value 是库里的原样
     * @param inFlight   在途的变更；没有时为 null
     */
    public record ParamItemView(ParamDefinition definition, String value, String valueLabel, int versionNo,
            LocalDateTime effectiveFrom, boolean usingDefault, boolean readable, ChangeView inFlight,
            boolean canSubmit) {

        static ParamItemView of(EffectiveParam effective, ChangeView inFlight, boolean canSubmit) {
            ParamDefinition definition = effective.definition();
            return new ParamItemView(definition, effective.value(), definition.label(effective.value()),
                    effective.versionNo(), effective.effectiveFrom(), effective.usingDefault(), true, inFlight,
                    canSubmit);
        }
    }

    /**
     * 平台参数的列表。
     *
     * @param revision 这一套参数的修订号：各参数版本号之和，任何一个参数有新版本生效它就变大
     */
    public record ParamListView(int revision, List<ParamItemView> items) {
    }

    /**
     * 一个对象此刻生效的内容。
     *
     * @param value     此刻生效的内容；从来没有生效过又没有默认内容时为 null
     * @param versionNo 版本号；没有生效过时是 0
     */
    public record ObjectView(String paramType, String objectKey, String objectName, String value, String valueLabel,
            int versionNo, LocalDateTime effectiveFrom, ChangeView inFlight) {
    }

    /**
     * 一个生效过的版本。
     *
     * @param pair 这个版本来自“一起改”的变更单时，这张变更单和同时生效的别的各条变更；否则为 null
     */
    public record VersionView(ParamChange change, String valueLabel, PairView pair) {
    }
}
