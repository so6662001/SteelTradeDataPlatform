package com.sdp.audit;

/**
 * 一行内容加上它在摘要链里的位置和摘要，就是写进审计库的完整一行。
 */
public record Stamped<T>(T row, ChainStamp stamp) {
}
