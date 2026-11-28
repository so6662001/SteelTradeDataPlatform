package com.sdp.ports.support;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 货袋子推给本板块的一条回调通知的原样内容（支付结果、开票结果、签署结果、发送回执、邀请注册完成）。
 *
 * <p>回调的 HTTP 入口由用到它的业务任务写：入口把收到的请求头和请求体原样装进这个对象，交给端口的
 * “处理回调”方法。端口负责验证来源、解析，并翻译成本板块自己的数据结构；业务代码不解析货袋子的报文。
 *
 * @param headers 请求头，名字不分大小写
 * @param body    请求体的原始字节。验签要用原始字节，所以不先转成对象
 */
public record InboundNotification(Map<String, String> headers, byte[] body) {

    public InboundNotification {
        Map<String, String> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            headers.forEach((name, value) -> copy.put(name.toLowerCase(Locale.ROOT), value));
        }
        headers = java.util.Collections.unmodifiableMap(copy);
        body = body == null ? new byte[0] : body.clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    public String header(String name) {
        return headers.get(name);
    }

    public String bodyAsUtf8() {
        return new String(body, StandardCharsets.UTF_8);
    }

    /** 报文里可能有金额、户名等内容，不进日志。 */
    @Override
    public String toString() {
        return "InboundNotification[headers=" + headers.size() + ", bodyBytes=" + body.length + "]";
    }
}
