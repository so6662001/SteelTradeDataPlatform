package com.sdp.common.audit;

/**
 * 要记的一件事：谁、做了什么、对哪个对象、依据是什么、变更前后是什么。
 *
 * <p>时间、请求追踪号、来源地址、由哪个应用写入，由审计组件自己取，这里不用给。
 * 文字各项超过长度会被截断，末尾带省略号：操作内容和事由最长 {@value #MAX_TEXT} 个字符，
 * 对象标识和关联单号最长 {@value #MAX_ID} 个字符，对象类型最长 {@value #MAX_OBJECT_TYPE} 个字符。
 *
 * <p>操作内容、事由是给人看的文字，组件不知道里面写了什么，所以规则靠写的人遵守：
 * 不写密钥和口令，不写价格、金额、单家企业的数量、客户名称（见 backend/README.md 的“审计留痕”）。
 */
public final class AuditEvent {

    public static final int MAX_TEXT = 512;
    public static final int MAX_ID = 128;
    public static final int MAX_OBJECT_TYPE = 48;

    private final AuditAction action;
    private final AuditActor actor;
    private final String objectType;
    private final String objectId;
    private final Long targetEnterpriseId;
    private final String summary;
    private final String reason;
    private final String refNo;
    private final AuditValues before;
    private final AuditValues after;

    private AuditEvent(Builder builder) {
        this.action = builder.action;
        this.actor = builder.actor;
        this.objectType = AuditText.limit(builder.objectType, MAX_OBJECT_TYPE);
        this.objectId = AuditText.limit(builder.objectId, MAX_ID);
        this.targetEnterpriseId = builder.targetEnterpriseId;
        this.summary = AuditText.limit(builder.summary, MAX_TEXT);
        this.reason = AuditText.limit(builder.reason, MAX_TEXT);
        this.refNo = AuditText.limit(builder.refNo, MAX_ID);
        this.before = builder.before == null ? AuditValues.none() : builder.before;
        this.after = builder.after == null ? AuditValues.none() : builder.after;
    }

    public static Builder of(AuditAction action) {
        if (action == null) {
            throw new IllegalArgumentException("动作不能为空");
        }
        return new Builder(action);
    }

    public AuditAction action() {
        return action;
    }

    /** 明确指定的操作主体；没有指定时为 null，审计组件取现在的操作主体（{@link AuditActors#current()}）。 */
    public AuditActor actor() {
        return actor;
    }

    public String objectType() {
        return objectType;
    }

    public String objectId() {
        return objectId;
    }

    /** 被操作的数据属于哪家企业；没有指定时为 null，审计组件按操作主体自己的企业记。 */
    public Long targetEnterpriseId() {
        return targetEnterpriseId;
    }

    public String summary() {
        return summary;
    }

    public String reason() {
        return reason;
    }

    public String refNo() {
        return refNo;
    }

    public AuditValues before() {
        return before;
    }

    public AuditValues after() {
        return after;
    }

    /** 不带操作内容、事由和前后值：免得随手打日志把它们带出去。 */
    @Override
    public String toString() {
        return "AuditEvent[" + action + ", " + objectType + "]";
    }

    public static final class Builder {

        private final AuditAction action;
        private AuditActor actor;
        private String objectType;
        private String objectId;
        private Long targetEnterpriseId;
        private String summary;
        private String reason;
        private String refNo;
        private AuditValues before;
        private AuditValues after;

        private Builder(AuditAction action) {
            this.action = action;
        }

        /** 明确指定操作主体：系统任务，或者登录失败时的“没有登录”。登录的人不用指定。 */
        public Builder actor(AuditActor actor) {
            this.actor = actor;
            return this;
        }

        /** 对象类型和对象标识。密钥操作的对象标识只能是密钥的编号。 */
        public Builder object(String type, String id) {
            this.objectType = type;
            this.objectId = id;
            return this;
        }

        public Builder object(String type, long id) {
            return object(type, Long.toString(id));
        }

        /** 被操作的数据属于哪家企业。平台人员、系统任务动某一家企业的数据时必须指定，这家企业以后靠它查到这一条。 */
        public Builder targetEnterprise(long enterpriseId) {
            this.targetEnterpriseId = enterpriseId;
            return this;
        }

        /** 操作内容，给人看的一句话。 */
        public Builder summary(String summary) {
            this.summary = summary;
            return this;
        }

        /** 依据或事由。 */
        public Builder reason(String reason) {
            this.reason = reason;
            return this;
        }

        /** 关联单号：工单号、申请单号、导出编号。 */
        public Builder refNo(String refNo) {
            this.refNo = refNo;
            return this;
        }

        public Builder before(AuditValues before) {
            this.before = before;
            return this;
        }

        public Builder after(AuditValues after) {
            this.after = after;
            return this;
        }

        public AuditEvent build() {
            return new AuditEvent(this);
        }
    }
}
