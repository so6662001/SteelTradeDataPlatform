package com.sdp.ports.storage;

import java.net.URI;
import java.time.Instant;

/**
 * 限时下载地址。
 *
 * @param url      地址。里面带着访问凭据，不进日志
 * @param expireAt 地址失效的时间
 */
public record DownloadLink(URI url, Instant expireAt) {

    /** 地址带访问凭据，不进日志。 */
    @Override
    public String toString() {
        return "DownloadLink[expireAt=" + expireAt + "]";
    }
}
