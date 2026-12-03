package com.sdp.params;

import com.sdp.common.params.ChangeDirection;
import java.time.LocalDateTime;

/**
 * 一条变更，对应 param_change 表的一行。不可变；状态变了以后重新从库里读。
 */
public final class ParamChange {

    private final long changeId;
    private final String changeNo;
    private final String paramType;
    private final String objectKey;
    private final String objectName;
    private final String beforeValue;
    private final String afterValue;
    private final String beforeLabel;
    private final String afterLabel;
    private final ChangeDirection direction;
    private final String reason;
    private final EffectiveMode effectiveMode;
    private final LocalDateTime effectiveAt;
    private final int announceDays;
    private final boolean reviewRequired;
    private final ParamChangeStatus status;
    private final Integer versionNo;
    private final Actor submitter;
    private final LocalDateTime submittedAt;
    private final Actor reviewer;
    private final LocalDateTime reviewedAt;
    private final String reviewComment;
    private final Actor withdrawnBy;
    private final LocalDateTime withdrawnAt;
    private final String withdrawReason;
    private final LocalDateTime activatedAt;
    private final LocalDateTime supersededAt;
    private final Long supersededBy;
    private final Long pairId;
    private final String announceOffReason;
    private final LocalDateTime announceAt;
    private final LocalDateTime announceStartedAt;
    private final LocalDateTime announcedAt;
    private final ParamCancelRequest cancelRequest;
    private final String impact;

    private ParamChange(Builder builder) {
        this.changeId = builder.changeId;
        this.changeNo = builder.changeNo;
        this.paramType = builder.paramType;
        this.objectKey = builder.objectKey;
        this.objectName = builder.objectName;
        this.beforeValue = builder.beforeValue;
        this.afterValue = builder.afterValue;
        this.beforeLabel = builder.beforeLabel;
        this.afterLabel = builder.afterLabel;
        this.direction = builder.direction;
        this.reason = builder.reason;
        this.effectiveMode = builder.effectiveMode;
        this.effectiveAt = builder.effectiveAt;
        this.announceDays = builder.announceDays;
        this.reviewRequired = builder.reviewRequired;
        this.status = builder.status;
        this.versionNo = builder.versionNo;
        this.submitter = builder.submitter;
        this.submittedAt = builder.submittedAt;
        this.reviewer = builder.reviewer;
        this.reviewedAt = builder.reviewedAt;
        this.reviewComment = builder.reviewComment;
        this.withdrawnBy = builder.withdrawnBy;
        this.withdrawnAt = builder.withdrawnAt;
        this.withdrawReason = builder.withdrawReason;
        this.activatedAt = builder.activatedAt;
        this.supersededAt = builder.supersededAt;
        this.supersededBy = builder.supersededBy;
        this.pairId = builder.pairId;
        this.announceOffReason = builder.announceOffReason;
        this.announceAt = builder.announceAt;
        this.announceStartedAt = builder.announceStartedAt;
        this.announcedAt = builder.announcedAt;
        this.cancelRequest = builder.cancelRequest;
        this.impact = builder.impact;
    }

    public static Builder builder() {
        return new Builder();
    }

    public Builder toBuilder() {
        Builder builder = new Builder();
        builder.changeId = changeId;
        builder.changeNo = changeNo;
        builder.paramType = paramType;
        builder.objectKey = objectKey;
        builder.objectName = objectName;
        builder.beforeValue = beforeValue;
        builder.afterValue = afterValue;
        builder.beforeLabel = beforeLabel;
        builder.afterLabel = afterLabel;
        builder.direction = direction;
        builder.reason = reason;
        builder.effectiveMode = effectiveMode;
        builder.effectiveAt = effectiveAt;
        builder.announceDays = announceDays;
        builder.reviewRequired = reviewRequired;
        builder.status = status;
        builder.versionNo = versionNo;
        builder.submitter = submitter;
        builder.submittedAt = submittedAt;
        builder.reviewer = reviewer;
        builder.reviewedAt = reviewedAt;
        builder.reviewComment = reviewComment;
        builder.withdrawnBy = withdrawnBy;
        builder.withdrawnAt = withdrawnAt;
        builder.withdrawReason = withdrawReason;
        builder.activatedAt = activatedAt;
        builder.supersededAt = supersededAt;
        builder.supersededBy = supersededBy;
        builder.pairId = pairId;
        builder.announceOffReason = announceOffReason;
        builder.announceAt = announceAt;
        builder.announceStartedAt = announceStartedAt;
        builder.announcedAt = announcedAt;
        builder.cancelRequest = cancelRequest;
        builder.impact = impact;
        return builder;
    }

    public long changeId() {
        return changeId;
    }

    /** 申请编号，给人看的。 */
    public String changeNo() {
        return changeNo;
    }

    public String paramType() {
        return paramType;
    }

    public String objectKey() {
        return objectKey;
    }

    public String objectName() {
        return objectName;
    }

    /** 提交时现行的内容；之前没有内容的为 null。 */
    public String beforeValue() {
        return beforeValue;
    }

    public String afterValue() {
        return afterValue;
    }

    public String beforeLabel() {
        return beforeLabel;
    }

    public String afterLabel() {
        return afterLabel;
    }

    public ChangeDirection direction() {
        return direction;
    }

    public String reason() {
        return reason;
    }

    public EffectiveMode effectiveMode() {
        return effectiveMode;
    }

    /** 生效时间；复核通过后即生效的在复核之前为 null。 */
    public LocalDateTime effectiveAt() {
        return effectiveAt;
    }

    public int announceDays() {
        return announceDays;
    }

    public boolean reviewRequired() {
        return reviewRequired;
    }

    public ParamChangeStatus status() {
        return status;
    }

    /** 生效时得到的版本号；没有生效过的为 null。 */
    public Integer versionNo() {
        return versionNo;
    }

    public Actor submitter() {
        return submitter;
    }

    public LocalDateTime submittedAt() {
        return submittedAt;
    }

    public Actor reviewer() {
        return reviewer;
    }

    public LocalDateTime reviewedAt() {
        return reviewedAt;
    }

    public String reviewComment() {
        return reviewComment;
    }

    public Actor withdrawnBy() {
        return withdrawnBy;
    }

    public LocalDateTime withdrawnAt() {
        return withdrawnAt;
    }

    public String withdrawReason() {
        return withdrawReason;
    }

    public LocalDateTime activatedAt() {
        return activatedAt;
    }

    public LocalDateTime supersededAt() {
        return supersededAt;
    }

    public Long supersededBy() {
        return supersededBy;
    }

    /**
     * “一起改”的变更单标识：一张变更单是两条或三条变更（格子阈值 k 一条，k_价、最小回补批量各一条里的一条或两条），
     * 每一条都填主的那一条（k）的变更标识，申请编号也都是同一个。单项变更为 null。
     */
    public Long pairId() {
        return pairId;
    }

    /** 是不是“一起改”的变更单里的一条。 */
    public boolean paired() {
        return pairId != null;
    }

    /** 是不是“一起改”的变更单里主的那一条（k）：待发的通知、公告发没发都记在它上面。 */
    public boolean pairLead() {
        return pairId != null && pairId == changeId;
    }

    /** 关闭提前公告的原因。只有收紧类的变更关闭了公告才有；没有关闭、或者这条变更本来就不用公告的为 null。 */
    public String announceOffReason() {
        return announceOffReason;
    }

    /** 提前公告是不是关闭了：关闭了的在生效以前不公告，生效时通知全部下游。 */
    public boolean announceOff() {
        return announceOffReason != null;
    }

    /** 提前公告是不是开着：到 {@link #announceAt()} 那一天发出。 */
    public boolean announceOn() {
        return announceDays > 0;
    }

    /** 公告的发出日：生效时间减去提前的天数。到这一刻才发出，之前算没发过。不提前公告的为 null。 */
    public LocalDateTime announceAt() {
        return announceAt;
    }

    /**
     * 公告开始往外发的时刻。从这一刻起就算“发过公告”：之后撤销的要通知下游公告作废。
     * 一起改的变更单只记在主的一条上。
     */
    public LocalDateTime announceStartedAt() {
        return announceStartedAt;
    }

    /** 公告发完的时刻；还没发完为 null。一起改的变更单只记在主的一条上。 */
    public LocalDateTime announcedAt() {
        return announcedAt;
    }

    /** 最近一次的生效前撤销申请；没有申请过为 null。 */
    public ParamCancelRequest cancelRequest() {
        return cancelRequest;
    }

    /**
     * 提交时算出的影响说明（{@link ParamChangeImpact#toJson} 的写法）：这条变更生效时会跟着改的别的对象。
     * 只有登记了 {@link ParamChangeFollowUp} 的对象的变更才有；有而没有受影响的对象时是一份空清单，不是 null。
     */
    public String impact() {
        return impact;
    }

    /** 在途键：变更类型:对象键。 */
    public static String inFlightKey(String paramType, String objectKey) {
        return paramType + ":" + objectKey;
    }

    /** 不带内容和原因：免得随手打日志把它们带出去。 */
    @Override
    public String toString() {
        return "ParamChange[" + changeNo + ", " + paramType + ":" + objectKey + ", " + status + "]";
    }

    public static final class Builder {

        private long changeId;
        private String changeNo;
        private String paramType;
        private String objectKey;
        private String objectName;
        private String beforeValue;
        private String afterValue;
        private String beforeLabel;
        private String afterLabel;
        private ChangeDirection direction;
        private String reason;
        private EffectiveMode effectiveMode;
        private LocalDateTime effectiveAt;
        private int announceDays;
        private boolean reviewRequired;
        private ParamChangeStatus status;
        private Integer versionNo;
        private Actor submitter;
        private LocalDateTime submittedAt;
        private Actor reviewer;
        private LocalDateTime reviewedAt;
        private String reviewComment;
        private Actor withdrawnBy;
        private LocalDateTime withdrawnAt;
        private String withdrawReason;
        private LocalDateTime activatedAt;
        private LocalDateTime supersededAt;
        private Long supersededBy;
        private Long pairId;
        private String announceOffReason;
        private LocalDateTime announceAt;
        private LocalDateTime announceStartedAt;
        private LocalDateTime announcedAt;
        private ParamCancelRequest cancelRequest;
        private String impact;

        private Builder() {
        }

        public Builder changeId(long value) {
            this.changeId = value;
            return this;
        }

        public Builder changeNo(String value) {
            this.changeNo = value;
            return this;
        }

        public Builder paramType(String value) {
            this.paramType = value;
            return this;
        }

        public Builder objectKey(String value) {
            this.objectKey = value;
            return this;
        }

        public Builder objectName(String value) {
            this.objectName = value;
            return this;
        }

        public Builder beforeValue(String value) {
            this.beforeValue = value;
            return this;
        }

        public Builder afterValue(String value) {
            this.afterValue = value;
            return this;
        }

        public Builder beforeLabel(String value) {
            this.beforeLabel = value;
            return this;
        }

        public Builder afterLabel(String value) {
            this.afterLabel = value;
            return this;
        }

        public Builder direction(ChangeDirection value) {
            this.direction = value;
            return this;
        }

        public Builder reason(String value) {
            this.reason = value;
            return this;
        }

        public Builder effectiveMode(EffectiveMode value) {
            this.effectiveMode = value;
            return this;
        }

        public Builder effectiveAt(LocalDateTime value) {
            this.effectiveAt = value;
            return this;
        }

        public Builder announceDays(int value) {
            this.announceDays = value;
            return this;
        }

        public Builder reviewRequired(boolean value) {
            this.reviewRequired = value;
            return this;
        }

        public Builder status(ParamChangeStatus value) {
            this.status = value;
            return this;
        }

        public Builder versionNo(Integer value) {
            this.versionNo = value;
            return this;
        }

        public Builder submitter(Actor value) {
            this.submitter = value;
            return this;
        }

        public Builder submittedAt(LocalDateTime value) {
            this.submittedAt = value;
            return this;
        }

        public Builder reviewer(Actor value) {
            this.reviewer = value;
            return this;
        }

        public Builder reviewedAt(LocalDateTime value) {
            this.reviewedAt = value;
            return this;
        }

        public Builder reviewComment(String value) {
            this.reviewComment = value;
            return this;
        }

        public Builder withdrawnBy(Actor value) {
            this.withdrawnBy = value;
            return this;
        }

        public Builder withdrawnAt(LocalDateTime value) {
            this.withdrawnAt = value;
            return this;
        }

        public Builder withdrawReason(String value) {
            this.withdrawReason = value;
            return this;
        }

        public Builder activatedAt(LocalDateTime value) {
            this.activatedAt = value;
            return this;
        }

        public Builder supersededAt(LocalDateTime value) {
            this.supersededAt = value;
            return this;
        }

        public Builder supersededBy(Long value) {
            this.supersededBy = value;
            return this;
        }

        public Builder pairId(Long value) {
            this.pairId = value;
            return this;
        }

        public Builder announceOffReason(String value) {
            this.announceOffReason = value;
            return this;
        }

        public Builder announceAt(LocalDateTime value) {
            this.announceAt = value;
            return this;
        }

        public Builder announceStartedAt(LocalDateTime value) {
            this.announceStartedAt = value;
            return this;
        }

        public Builder announcedAt(LocalDateTime value) {
            this.announcedAt = value;
            return this;
        }

        public Builder cancelRequest(ParamCancelRequest value) {
            this.cancelRequest = value;
            return this;
        }

        public Builder impact(String value) {
            this.impact = value;
            return this;
        }

        public ParamChange build() {
            return new ParamChange(this);
        }
    }
}
