package com.sdp.common.mq;

import java.util.Map;

/**
 * remoting 协议的一次应答。
 *
 * @param code   应答码，0 是成功
 * @param remark 消息服务附的说明
 * @param fields 应答头里的字段
 * @param body   应答体
 */
public record RemotingReply(int code, String remark, Map<String, String> fields, byte[] body) {

    public boolean ok() {
        return code == 0;
    }

    public String field(String name) {
        return fields.get(name);
    }
}
