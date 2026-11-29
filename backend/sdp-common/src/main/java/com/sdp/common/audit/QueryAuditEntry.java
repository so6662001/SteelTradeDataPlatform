package com.sdp.common.audit;

import com.sdp.common.error.ErrorCode;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * 一次查询的留痕：谁、从哪个出口、查了什么条件、命中多少单元格、其中屏蔽了多少。
 *
 * <p><b>不记返回的数值</b>（PV-40、SEC-04）。这个类没有任何能放结果的字段：只有编码、标识、整数的个数、是与否。
 * 以后也不许加小数、任意对象、自由文字的字段，有测试守着。
 */
public final class QueryAuditEntry {

    public static final int MAX_VERSION_LENGTH = 64;
    public static final int MAX_BREAKDOWN_ENTRIES = 20;
    public static final int MAX_REASON_CODE_LENGTH = 48;

    private final AuditActor actor;
    private final QueryChannel channel;
    private final boolean includesPrice;
    private final Long buyerId;
    private final String memberVersion;
    private final Integer paramVersion;
    private final QueryConditions conditions;
    private final int hitCells;
    private final int maskedCells;
    private final Map<String, Integer> maskedBreakdown;
    private final Integer exportRows;
    private final String exportNo;
    private final Integer errorCode;

    private QueryAuditEntry(Builder builder) {
        if (builder.channel == null || builder.conditions == null) {
            throw new IllegalArgumentException("查询审计必须有出口类型和查询条件");
        }
        if (builder.hitCells < 0 || builder.maskedCells < 0 || builder.maskedCells > builder.hitCells) {
            throw new IllegalArgumentException("单元格数不对：命中的不能是负数，屏蔽的不能比命中的多");
        }
        if (builder.exportRows != null && builder.exportRows < 0) {
            throw new IllegalArgumentException("导出的行数不能是负数");
        }
        if (builder.maskedBreakdown.size() > MAX_BREAKDOWN_ENTRIES) {
            throw new IllegalArgumentException("屏蔽原因最多 " + MAX_BREAKDOWN_ENTRIES + " 种");
        }
        builder.maskedBreakdown.forEach((reason, cells) -> {
            if (reason == null || reason.isBlank() || reason.length() > MAX_REASON_CODE_LENGTH
                    || cells == null || cells < 0) {
                throw new IllegalArgumentException("屏蔽原因要用编码，个数不能是负数");
            }
        });
        this.actor = builder.actor;
        this.channel = builder.channel;
        this.includesPrice = builder.includesPrice;
        this.buyerId = builder.buyerId;
        this.memberVersion = versionText(builder.memberVersion);
        this.paramVersion = builder.paramVersion;
        this.conditions = builder.conditions;
        this.hitCells = builder.hitCells;
        this.maskedCells = builder.maskedCells;
        this.maskedBreakdown = Collections.unmodifiableMap(new TreeMap<>(builder.maskedBreakdown));
        this.exportRows = builder.exportRows;
        this.exportNo = versionText(builder.exportNo);
        this.errorCode = builder.errorCode;
    }

    public static Builder builder(QueryChannel channel, QueryConditions conditions) {
        return new Builder(channel, conditions);
    }

    /** 明确指定的操作主体；没有指定时为 null，取现在的操作主体。 */
    public AuditActor actor() {
        return actor;
    }

    public QueryChannel channel() {
        return channel;
    }

    /** 查询的内容是不是含价格、金额（SEC-11：价格的查询和导出要单独留痕）。 */
    public boolean includesPrice() {
        return includesPrice;
    }

    public Long buyerId() {
        return buyerId;
    }

    public String memberVersion() {
        return memberVersion;
    }

    public Integer paramVersion() {
        return paramVersion;
    }

    public QueryConditions conditions() {
        return conditions;
    }

    public int hitCells() {
        return hitCells;
    }

    public int maskedCells() {
        return maskedCells;
    }

    /** 屏蔽原因的编码到单元格数，按编码排序。 */
    public Map<String, Integer> maskedBreakdown() {
        return maskedBreakdown;
    }

    public Integer exportRows() {
        return exportRows;
    }

    public String exportNo() {
        return exportNo;
    }

    /** 被拒绝或出错时的错误码；正常返回结果的为 null。 */
    public Integer errorCode() {
        return errorCode;
    }

    @Override
    public String toString() {
        return "QueryAuditEntry[" + channel + ", " + conditions.viewCode() + "]";
    }

    private static String versionText(String value) {
        String text = value == null ? "" : value.strip();
        if (text.length() > MAX_VERSION_LENGTH) {
            throw new IllegalArgumentException("版本号、导出编号最长 " + MAX_VERSION_LENGTH + " 个字符");
        }
        return text;
    }

    public static final class Builder {

        private final QueryChannel channel;
        private final QueryConditions conditions;
        private AuditActor actor;
        private boolean includesPrice;
        private Long buyerId;
        private String memberVersion;
        private Integer paramVersion;
        private int hitCells;
        private int maskedCells;
        private Map<String, Integer> maskedBreakdown = Map.of();
        private Integer exportRows;
        private String exportNo;
        private Integer errorCode;

        private Builder(QueryChannel channel, QueryConditions conditions) {
            this.channel = channel;
            this.conditions = conditions;
        }

        /** 明确指定操作主体：定时发送这类系统任务，用 {@link AuditActor#systemOnBehalfOf} 记在订阅的企业名下。 */
        public Builder actor(AuditActor actor) {
            this.actor = actor;
            return this;
        }

        public Builder includesPrice(boolean includesPrice) {
            this.includesPrice = includesPrice;
            return this;
        }

        public Builder buyer(long buyerId) {
            this.buyerId = buyerId;
            return this;
        }

        /** 查询用的数据池成员版本。 */
        public Builder memberVersion(String memberVersion) {
            this.memberVersion = memberVersion;
            return this;
        }

        /** 判定用的披露参数版本。 */
        public Builder paramVersion(int paramVersion) {
            this.paramVersion = paramVersion;
            return this;
        }

        /** 命中的单元格数，和其中被屏蔽的单元格数。 */
        public Builder cells(int hitCells, int maskedCells) {
            this.hitCells = hitCells;
            this.maskedCells = maskedCells;
            return this;
        }

        /** 按屏蔽原因分的单元格数：原因的编码到个数。 */
        public Builder maskedBreakdown(Map<String, Integer> cellsByReasonCode) {
            this.maskedBreakdown = Map.copyOf(cellsByReasonCode);
            return this;
        }

        /** 导出：导出编号和导出的行数。 */
        public Builder export(String exportNo, int rows) {
            this.exportNo = exportNo;
            this.exportRows = rows;
            return this;
        }

        /** 这次查询被拒绝或出了错，没有给结果。 */
        public Builder rejected(ErrorCode errorCode) {
            this.errorCode = errorCode.code();
            return this;
        }

        public QueryAuditEntry build() {
            return new QueryAuditEntry(this);
        }
    }
}
