package com.sdp.audit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 审计组件的配置项，前缀 sdp.audit。都有默认值，一般不用配。
 */
@ConfigurationProperties(prefix = "sdp.audit")
public class AuditProperties {

    /** 等审计写入的锁最多等多久。同一个实例对同一张审计表的写入是一行接一行的；等得比这久按写入失败处理。 */
    private Duration lockWait = Duration.ofSeconds(3);

    private final Query query = new Query();

    public Duration getLockWait() {
        return lockWait;
    }

    public void setLockWait(Duration lockWait) {
        this.lockWait = lockWait;
    }

    public Query getQuery() {
        return query;
    }

    /** 查询审计的缓冲。 */
    public static class Query {

        /** 缓冲里最多放多少条。满了以后查询不放行。 */
        private int bufferCapacity = 10000;

        /** 攒够多少条写一批，一批一个事务。最多 1000。 */
        private int batchSize = 500;

        /** 没攒够一批时，隔多久也写一次。进程被强行杀掉时，丢的是这段时间里的记录。 */
        private Duration flushInterval = Duration.ofSeconds(1);

        public int getBufferCapacity() {
            return bufferCapacity;
        }

        public void setBufferCapacity(int bufferCapacity) {
            this.bufferCapacity = bufferCapacity;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public Duration getFlushInterval() {
            return flushInterval;
        }

        public void setFlushInterval(Duration flushInterval) {
            this.flushInterval = flushInterval;
        }
    }
}
