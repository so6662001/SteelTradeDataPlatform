package com.sdp.app.gateway.pipeline;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.IOException;

/**
 * 数请求体里明细行的条数：顶层对象里某个字段是数组，数它有几个元素。边读边数，不把整个请求体建成对象。
 */
final class RowCounter {

    private static final JsonFactory FACTORY = new JsonFactory();

    private RowCounter() {
    }

    /** 请求体不是合法的 JSON。 */
    static final class MalformedJson extends Exception {

        private static final long serialVersionUID = 1L;

        MalformedJson(Throwable cause) {
            super(cause);
        }
    }

    /**
     * @return 行数；顶层不是对象、没有这个字段、这个字段不是数组时返回 -1（缺字段、类型不对由处理方法自己的校验去报）
     */
    static int count(byte[] body, String field) throws MalformedJson {
        try (JsonParser parser = FACTORY.createParser(body)) {
            int rows = -1;
            if (parser.nextToken() == JsonToken.START_OBJECT) {
                while (parser.nextToken() == JsonToken.FIELD_NAME) {
                    boolean wanted = rows < 0 && field.equals(parser.currentName());
                    JsonToken value = parser.nextToken();
                    if (wanted && value == JsonToken.START_ARRAY) {
                        rows = 0;
                        while (parser.nextToken() != JsonToken.END_ARRAY) {
                            if (parser.currentToken() == null) {
                                throw new IOException("数组没有结束");
                            }
                            rows++;
                            parser.skipChildren();
                        }
                    } else {
                        parser.skipChildren();
                    }
                }
                if (parser.currentToken() != JsonToken.END_OBJECT) {
                    throw new IOException("对象没有结束");
                }
            } else {
                parser.skipChildren();
            }
            // 后面还有别的内容也算不合法
            if (parser.nextToken() != null) {
                throw new IOException("JSON 后面还有多余的内容");
            }
            return rows;
        } catch (IOException e) {
            throw new MalformedJson(e);
        }
    }
}
