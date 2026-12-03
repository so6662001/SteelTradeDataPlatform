package com.sdp.access.price;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 清除已上传价格的一次请求（表 price_purge_request 的一行；US-D15 第 2 条、DN-74）。
 *
 * <p>清除只清价格和金额及其口径，销量保留；已披露的历史价格聚合不回溯（PV-58）。清的是平台在 requestedAt 之前收到的数据。
 * 执行在数据处理服务那一头，这里只有请求和它走到了哪一步。
 *
 * @param beforeDate      范围是 {@link Range#BEFORE_DATE} 时有：清业务日期早于这一天的；{@link Range#ALL} 时为 null
 * @param requestedByName 提交的人当时的姓名；没有登记姓名时为 null
 * @param dispatchedAt    消息交出去的时间；还没有交出去为 null
 * @param completedAt     清除完成的时间；还没有清完为 null
 */
public record PricePurgeRequest(long requestId, long enterpriseId, Range range, LocalDate beforeDate, Status status,
                                long requestedBy, String requestedByName, LocalDateTime requestedAt,
                                LocalDateTime dispatchedAt, LocalDateTime completedAt) {

    /** 清除范围（原型 downstream/upload-settings.html 的清除弹窗）。 */
    public enum Range {

        /** 全部已上传的。 */
        ALL("全部已上传的价格与金额"),

        /** 指定业务日期之前的。 */
        BEFORE_DATE("指定业务日期之前的价格与金额");

        private final String label;

        Range(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** 请求走到了哪一步。只往前走。 */
    public enum Status {

        /** 已登记，消息还没有交出去。 */
        REQUESTED,

        /** 消息已经交给数据处理服务。 */
        DISPATCHED,

        /** 已清除完。 */
        COMPLETED
    }
}
