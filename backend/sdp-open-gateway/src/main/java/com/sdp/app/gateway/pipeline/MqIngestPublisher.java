package com.sdp.app.gateway.pipeline;

import com.sdp.app.gateway.open.OpenCaller;
import com.sdp.app.gateway.open.OpenIngestPublisher;
import com.sdp.common.context.RequestContext;
import com.sdp.common.error.BizException;
import com.sdp.common.error.CommonErrorCode;
import com.sdp.common.mq.MqException;
import com.sdp.common.mq.MqMessage;
import com.sdp.common.mq.MqProducer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 受理后写消息队列。正式环境的应用发来的进正式的主题，沙箱环境的进沙箱的主题；
 * 进哪个只看验签通过的应用是哪个环境的，处理方法指定不了。
 *
 * <p>同一家企业的消息进同一个队列，后面的处理按受理的先后来。消息队列收下了才算受理成功；
 * 发不出去抛 5002，调用方按原来的批次号重发。
 */
public final class MqIngestPublisher implements OpenIngestPublisher {

    public static final String PROPERTY_ENV = "env";
    public static final String PROPERTY_ENTERPRISE_ID = "enterpriseId";
    public static final String PROPERTY_APP_ID = "appId";
    public static final String PROPERTY_SOURCE_SYSTEM = "sourceSystem";
    public static final String PROPERTY_DATA_TYPE = "dataType";
    public static final String PROPERTY_REQUEST_ID = "requestId";

    private static final Pattern DATA_TYPE = Pattern.compile("[A-Z][A-Z0-9_]{0,31}");
    private static final Pattern BATCH_NO = Pattern.compile("[\\x21-\\x7e]{1,64}");

    private static final Logger log = LoggerFactory.getLogger(MqIngestPublisher.class);

    private final MqProducer producer;
    private final String topic;
    private final String sandboxTopic;

    public MqIngestPublisher(MqProducer producer, String topic, String sandboxTopic) {
        if (topic == null || topic.isBlank() || sandboxTopic == null || sandboxTopic.isBlank()
                || topic.equals(sandboxTopic)) {
            throw new IllegalArgumentException("正式和沙箱的主题都要配，而且不能是同一个：" + topic + "、" + sandboxTopic);
        }
        this.producer = producer;
        this.topic = topic;
        this.sandboxTopic = sandboxTopic;
    }

    /** 这个调用方的数据进哪个主题。 */
    public String topicOf(OpenCaller caller) {
        return caller.sandbox() ? sandboxTopic : topic;
    }

    @Override
    public void publish(OpenCaller caller, String dataType, String batchNo, byte[] payload) {
        if (dataType == null || !DATA_TYPE.matcher(dataType).matches()) {
            throw new IllegalArgumentException("数据种类只能是大写字母、数字、下划线：" + dataType);
        }
        if (batchNo == null || !BATCH_NO.matcher(batchNo).matches()) {
            throw new IllegalArgumentException("批次号要是 1 到 64 个可见的 ASCII 字符");
        }
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put(PROPERTY_ENV, caller.env().name());
        properties.put(PROPERTY_ENTERPRISE_ID, String.valueOf(caller.enterpriseId()));
        properties.put(PROPERTY_APP_ID, String.valueOf(caller.appId()));
        properties.put(PROPERTY_SOURCE_SYSTEM, caller.sourceSystem());
        properties.put(PROPERTY_DATA_TYPE, dataType);
        String requestId = RequestContext.requestId();
        if (requestId != null && !requestId.isBlank()) {
            properties.put(PROPERTY_REQUEST_ID, requestId);
        }
        try {
            producer.send(new MqMessage(topicOf(caller), batchNo, dataType, properties, payload),
                    String.valueOf(caller.enterpriseId()));
        } catch (MqException e) {
            log.error("受理的数据没写进消息队列 internal={} topic={} batchNo={}",
                    GatewayErrorCode.QUEUE_UNAVAILABLE.code(), topicOf(caller), batchNo, e);
            throw new BizException(CommonErrorCode.SERVICE_UNAVAILABLE, CommonErrorCode.SERVICE_UNAVAILABLE.message(),
                    e);
        }
    }
}
