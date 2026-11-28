package com.sdp.engine.persistence.fact;

/**
 * 一次导入的结果。
 *
 * @param label          标签
 * @param alreadyLoaded  这个标签以前已经导入成功过，这次没有重复导入
 * @param loadedRows     这次导入的行数；alreadyLoaded 时是 0
 * @param publishPending 数据已经提交，但分析库说还要过一会儿才能查到
 */
public record StreamLoadResult(String label, boolean alreadyLoaded, long loadedRows, boolean publishPending) {
}
