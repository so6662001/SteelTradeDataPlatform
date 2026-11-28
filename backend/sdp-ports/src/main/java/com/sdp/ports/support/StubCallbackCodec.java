package com.sdp.ports.support;

import com.sdp.common.error.BizException;
import com.sdp.ports.PortErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 替身自己的回调报文格式，只在替身里用。真的货袋子的回调格式由真的适配实现处理。
 *
 * <p>报文体是 {@code 键=值} 用 {@code &} 连接；请求头 {@code X-Sdp-Stub-Signature} 是“密钥 + 报文体”的摘要。
 * 每个替身实例有自己的随机密钥，所以测试里手写的、改过内容的、别的替身发的报文都验不过，
 * 业务代码可以测到“回调验证失败”的分支。
 */
public final class StubCallbackCodec {

    public static final String SIGNATURE_HEADER = "X-Sdp-Stub-Signature";

    private final String kind;
    private final String secret = UUID.randomUUID().toString();

    /** @param kind 报文的种类，例如 payment、invoice；别的种类的报文验不过 */
    public StubCallbackCodec(String kind) {
        this.kind = kind;
    }

    public InboundNotification encode(Map<String, String> fields) {
        StringBuilder body = new StringBuilder("kind=").append(kind);
        fields.forEach((name, value) -> body.append('&').append(name).append('=').append(value));
        String text = body.toString();
        return new InboundNotification(Map.of(SIGNATURE_HEADER, sign(text)), text.getBytes(StandardCharsets.UTF_8));
    }

    /** 验证并解析；验不过报 {@link PortErrorCode#CALLBACK_VERIFICATION_FAILED}。 */
    public Map<String, String> decode(InboundNotification notification) {
        if (notification == null) {
            throw PortArgs.missing("notification");
        }
        String text = notification.bodyAsUtf8();
        String signature = notification.header(SIGNATURE_HEADER);
        if (signature == null || !signature.equals(sign(text))) {
            throw new BizException(PortErrorCode.CALLBACK_VERIFICATION_FAILED);
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (String pair : text.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                throw new BizException(PortErrorCode.CALLBACK_VERIFICATION_FAILED);
            }
            fields.put(pair.substring(0, eq), pair.substring(eq + 1));
        }
        if (!kind.equals(fields.get("kind"))) {
            throw new BizException(PortErrorCode.CALLBACK_VERIFICATION_FAILED);
        }
        return fields;
    }

    private String sign(String text) {
        return Digests.sha256Hex(secret + "\n" + text);
    }
}
