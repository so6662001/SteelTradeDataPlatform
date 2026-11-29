package com.sdp.notify;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 通知组件的配置项，前缀 sdp.notify。PRD 08 第 7 节的后台参数里没有通知重试这一类，这里的值都是开发设计定的默认值；
 * 以后参数中心接进来，哪几项要搬过去由参数中心的任务定。
 */
@ConfigurationProperties(prefix = "sdp.notify")
public class NotifyProperties {

    private final Dispatcher dispatcher = new Dispatcher();
    private final Send send = new Send();
    private final Retry retry = new Retry();
    private final Receipt receipt = new Receipt();
    private final Inbox inbox = new Inbox();

    public Dispatcher getDispatcher() {
        return dispatcher;
    }

    public Send getSend() {
        return send;
    }

    public Retry getRetry() {
        return retry;
    }

    public Receipt getReceipt() {
        return receipt;
    }

    public Inbox getInbox() {
        return inbox;
    }

    /** 启动时检查一遍，配置写错了不让应用起来。 */
    public void validate() {
        requirePositive(dispatcher.pollInterval, "sdp.notify.dispatcher.poll-interval");
        requirePositive(dispatcher.retryBackoff, "sdp.notify.dispatcher.retry-backoff");
        requireRange(dispatcher.batchSize, 1, 500, "sdp.notify.dispatcher.batch-size");
        requireRange(dispatcher.maxAttempts, 1, 100, "sdp.notify.dispatcher.max-attempts");
        requireRange(dispatcher.maxRecipients, 1, 200, "sdp.notify.dispatcher.max-recipients");
        requireRange(send.batchSize, 1, 500, "sdp.notify.send.batch-size");
        requirePositive(send.lease, "sdp.notify.send.lease");
        requireRange(retry.maxAttempts, 1, 20, "sdp.notify.retry.max-attempts");
        if (retry.backoff == null || retry.backoff.isEmpty()) {
            throw new IllegalArgumentException("sdp.notify.retry.backoff 至少要有一个间隔");
        }
        retry.backoff.forEach(step -> requirePositive(step, "sdp.notify.retry.backoff"));
        requirePositive(receipt.pollInterval, "sdp.notify.receipt.poll-interval");
        requirePositive(receipt.timeout, "sdp.notify.receipt.timeout");
        requireRange(inbox.visibleDays, 1, 366, "sdp.notify.inbox.visible-days");
        requireRange(inbox.unreadCap, 1, 999, "sdp.notify.inbox.unread-cap");
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " 必须是正的时间长度");
        }
    }

    private static void requireRange(int value, int min, int max, String name) {
        if (value < min || value > max) {
            throw new IllegalArgumentException(name + " 要在 " + min + " 到 " + max + " 之间");
        }
    }

    /** 投递：把发件箱里的事件分给接收人。 */
    public static class Dispatcher {

        /** 这个应用跑不跑投递和发送。只有业务后台开；别的应用只发布。 */
        private boolean enabled;
        /** 多久看一次发件箱和发送队列。 */
        private Duration pollInterval = Duration.ofSeconds(5);
        /** 一次最多处理多少行。 */
        private int batchSize = 50;
        /** 一个事件投递不了，最多试几次；超过就不再自动重试，留着等人看。 */
        private int maxAttempts = 10;
        /** 投递失败以后等多久再试：第 n 次失败等 n 个这么长，最长 30 分钟。 */
        private Duration retryBackoff = Duration.ofSeconds(30);
        /** 一个事件最多多少个接收人。超过了不投递（一个事务里写的行数要有上限）。 */
        private int maxRecipients = 200;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getPollInterval() {
            return pollInterval;
        }

        public void setPollInterval(Duration pollInterval) {
            this.pollInterval = pollInterval;
        }

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public Duration getRetryBackoff() {
            return retryBackoff;
        }

        public void setRetryBackoff(Duration retryBackoff) {
            this.retryBackoff = retryBackoff;
        }

        public int getMaxRecipients() {
            return maxRecipients;
        }

        public void setMaxRecipients(int maxRecipients) {
            this.maxRecipients = maxRecipients;
        }
    }

    /** 外部通道的发送。 */
    public static class Send {

        /** 一次最多处理发送队列里的多少行。 */
        private int batchSize = 50;
        /** 抢到一行以后占多久。要比调一次通知端口的最长时间长；实例死掉的，过了这么久别的实例接手。 */
        private Duration lease = Duration.ofMinutes(2);

        public int getBatchSize() {
            return batchSize;
        }

        public void setBatchSize(int batchSize) {
            this.batchSize = batchSize;
        }

        public Duration getLease() {
            return lease;
        }

        public void setLease(Duration lease) {
            this.lease = lease;
        }
    }

    /** 外部通道发送失败以后的重试。 */
    public static class Retry {

        /** 一条发送记录最多发几次（含第一次）。超过了标成发送失败。 */
        private int maxAttempts = 5;
        /** 第 1、2、3……次失败以后各等多久再发；次数比这里的项数多时用最后一项。 */
        private List<Duration> backoff = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
                Duration.ofMinutes(30), Duration.ofHours(2));

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public List<Duration> getBackoff() {
            return backoff;
        }

        public void setBackoff(List<Duration> backoff) {
            this.backoff = backoff;
        }

        /** 第 attempts 次失败以后等多久。 */
        public Duration backoffAfter(int attempts) {
            int index = Math.min(Math.max(attempts, 1), backoff.size()) - 1;
            return backoff.get(index);
        }
    }

    /** 通道受理以后等回执。 */
    public static class Receipt {

        /** 多久查一次回执。 */
        private Duration pollInterval = Duration.ofMinutes(1);
        /** 受理以后最多等多久；等不到就标成发送失败（原因是回执超时），不重发：通道已经受理，再发可能发出两条。 */
        private Duration timeout = Duration.ofHours(24);

        public Duration getPollInterval() {
            return pollInterval;
        }

        public void setPollInterval(Duration pollInterval) {
            this.pollInterval = pollInterval;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }

    /** 站内信。 */
    public static class Inbox {

        /** 列表、未读数只看最近多少天的消息。 */
        private int visibleDays = 90;
        /** 未读数最多数到多少；更多的页面显示成“999+”。 */
        private int unreadCap = 999;

        public int getVisibleDays() {
            return visibleDays;
        }

        public void setVisibleDays(int visibleDays) {
            this.visibleDays = visibleDays;
        }

        public int getUnreadCap() {
            return unreadCap;
        }

        public void setUnreadCap(int unreadCap) {
            this.unreadCap = unreadCap;
        }
    }
}
