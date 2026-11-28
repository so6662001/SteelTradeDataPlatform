package com.sdp.ports;

/**
 * 货袋子有没有提供某项能力。
 *
 * <p>PRD 09 第 3 节的“兜底”表：对公转账核销、电子签约这些能力，货袋子可能没有。
 * 业务代码调用这类端口之前先看这个值，是 {@link #NOT_PROVIDED} 就走本板块自己的兜底流程。
 */
public enum PortAvailability {

    /** 货袋子提供这项能力，端口的操作可以调用。 */
    PROVIDED,

    /** 货袋子不提供这项能力。端口的操作一律报 {@link PortErrorCode#CAPABILITY_NOT_PROVIDED}，业务走兜底流程。 */
    NOT_PROVIDED;

    public boolean isProvided() {
        return this == PROVIDED;
    }
}
