package com.sdp.app.gateway.pipeline;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * 网关的计数：每种结果各多少次、调用日志丢了多少条。有监控的指标登记表时同时记进去
 * （指标名 sdp.gateway.calls，标签 code；sdp.gateway.calllog.dropped），没有时只在内存里计。
 *
 * <p>US-S01 说“异常调用有告警”。这里做到的是：鉴权类的拒绝打一行警告日志（见过滤器）、按错误码计数；
 * 告警发给谁、用什么渠道还没有定，没有接。
 */
public final class GatewayMeter {

    private final MeterRegistry registry;
    private final Map<Integer, LongAdder> calls = new ConcurrentHashMap<>();
    private final LongAdder callLogDropped = new LongAdder();
    private final LongAdder callLogSent = new LongAdder();

    public GatewayMeter(MeterRegistry registry) {
        this.registry = registry;
    }

    /** 记一次调用的结果。code 是响应里的错误码，成功是 0。 */
    public void call(int code) {
        calls.computeIfAbsent(code, key -> new LongAdder()).increment();
        if (registry != null) {
            registry.counter("sdp.gateway.calls", "code", String.valueOf(code)).increment();
        }
    }

    public void callLogDropped(int records) {
        callLogDropped.add(records);
        if (registry != null) {
            registry.counter("sdp.gateway.calllog.dropped").increment(records);
        }
    }

    public void callLogSent(int records) {
        callLogSent.add(records);
    }

    /** 各错误码到现在各多少次。 */
    public Map<Integer, Long> calls() {
        Map<Integer, Long> snapshot = new TreeMap<>();
        calls.forEach((code, count) -> snapshot.put(code, count.sum()));
        return snapshot;
    }

    public long callLogDropped() {
        return callLogDropped.sum();
    }

    public long callLogSent() {
        return callLogSent.sum();
    }
}
