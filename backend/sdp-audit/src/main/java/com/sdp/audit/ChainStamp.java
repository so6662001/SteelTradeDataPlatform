package com.sdp.audit;

/**
 * 一行在摘要链里的位置和摘要：对应两张审计表的 chain_id、chain_seq、prev_digest、row_digest、digest_version。
 */
public record ChainStamp(long chainId, long chainSeq, String prevDigest, String rowDigest, int digestVersion) {
}
