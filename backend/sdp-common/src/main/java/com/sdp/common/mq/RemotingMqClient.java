package com.sdp.common.mq;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 用 remoting 协议直接连名称服务和消息服务的收发实现。为什么自己写见包说明。
 *
 * <p>连接：每个地址一小池阻塞式连接，一条连接一次只做一问一答。消息服务会关掉闲了两分钟的连接，
 * 所以闲了超过一分钟的不再用；拿到的旧连接一写就断时换一条新的重发一次（等应答超时不重发）。
 * 路由：按主题缓存 30 秒，发送被拒或连接出错时作废。消费的做法见 {@link MqConsumer}。
 * 部署上要求：应用连得到消息服务登记在名称服务里的地址（容器之间、Linux 宿主机到容器都可以）。
 */
public final class RemotingMqClient implements MqProducer, MqConsumer, AutoCloseable {

    private static final int GET_ROUTE_BY_TOPIC = 105;
    private static final int SEND_MESSAGE_V2 = 310;
    private static final int PULL_MESSAGE = 11;
    private static final int QUERY_CONSUMER_OFFSET = 14;
    private static final int UPDATE_CONSUMER_OFFSET = 15;
    private static final int LOCK_BATCH_MQ = 41;
    private static final int UNLOCK_BATCH_MQ = 42;

    private static final int SUCCESS = 0;
    private static final int TOPIC_NOT_EXIST = 17;
    /** 消息已经收下，只是刷盘或同步到从节点没等到：和官方客户端一样算发送成功。 */
    private static final List<Integer> STORED_CODES = List.of(0, 10, 11, 12);
    private static final int QUERY_NOT_FOUND = 22;
    private static final int PULL_OFFSET_MOVED = 21;
    /** 这一次没取到消息的两种应答：没有新消息、稍后再试。 */
    private static final List<Integer> NO_MESSAGE_CODES = List.of(19, 20);
    /** 取消息时带上订阅表达式，消息服务就不要求消费组先用心跳登记。 */
    private static final int PULL_FLAG_SUBSCRIPTION = 0x4;

    private static final int PERM_WRITE = 2;
    private static final int PERM_READ = 4;
    private static final String MASTER_ID = "0";
    private static final int MAX_PULL_MESSAGES = 32;
    /** 消息服务上的队列锁 60 秒不续就失效，这里 20 秒续一次。 */
    private static final long LOCK_REFRESH_NANOS = TimeUnit.SECONDS.toNanos(20);
    private static final long MAX_IDLE_MILLIS = 60_000;
    private static final long ROUTE_TTL_NANOS = TimeUnit.SECONDS.toNanos(30);
    private static final List<String> RESERVED_PROPERTIES = List.of("KEYS", "TAGS", "UNIQ_KEY", "WAIT");

    private final List<String> nameServers;
    private final String producerGroup;
    private final int connectTimeoutMillis;
    private final int requestTimeoutMillis;
    private final int maxConnectionsPerAddress;
    private final Map<String, Pool> pools = new ConcurrentHashMap<>();
    private final Map<String, Route> routes = new ConcurrentHashMap<>();
    private final Map<String, Held> heldQueues = new ConcurrentHashMap<>();
    private final String consumerClientId;
    private final AtomicInteger roundRobin = new AtomicInteger();
    private final byte[] clientId = new byte[8];
    private final AtomicLong sequence = new AtomicLong();
    private volatile boolean closed;

    /**
     * @param nameServer           名称服务的地址，多个用分号隔开
     * @param producerGroup        发消息时报给消息服务的生产组名
     * @param requestTimeout       一次请求等应答最多多久
     * @param maxConnectionsPerAddress 到同一个地址最多开几条连接
     */
    public RemotingMqClient(String nameServer, String producerGroup, Duration connectTimeout, Duration requestTimeout,
            int maxConnectionsPerAddress) {
        List<String> servers = new ArrayList<>();
        for (String address : nameServer == null ? new String[0] : nameServer.split("[;,]")) {
            if (!address.isBlank()) {
                servers.add(address.trim());
            }
        }
        if (servers.isEmpty()) {
            throw new IllegalArgumentException("没有配置消息队列名称服务的地址");
        }
        if (maxConnectionsPerAddress < 1) {
            throw new IllegalArgumentException("连接数至少是 1");
        }
        this.nameServers = List.copyOf(servers);
        this.producerGroup = producerGroup;
        this.connectTimeoutMillis = Math.toIntExact(connectTimeout.toMillis());
        this.requestTimeoutMillis = Math.toIntExact(requestTimeout.toMillis());
        this.maxConnectionsPerAddress = maxConnectionsPerAddress;
        new SecureRandom().nextBytes(clientId);
        this.consumerClientId = "sdp-" + HexFormat.of().formatHex(clientId);
    }

    // ------------------------------------------------------------ 发送

    @Override
    public MqSendReceipt send(MqMessage message, String orderKey) {
        Route route = route(message.topic());
        if (route.writeQueues.isEmpty()) {
            throw new MqException("主题 " + message.topic() + " 没有可写的队列");
        }
        int index = orderKey == null ? roundRobin.getAndIncrement() : orderKey.hashCode();
        WriteQueue queue = route.writeQueues.get(Math.floorMod(index, route.writeQueues.size()));

        Map<String, String> properties = new LinkedHashMap<>();
        message.properties().forEach((name, value) -> {
            if (RESERVED_PROPERTIES.contains(name)) {
                throw new IllegalArgumentException("消息属性的名字和消息队列自己用的重了：" + name);
            }
            properties.put(name, value);
        });
        if (message.key() != null) {
            properties.put("KEYS", message.key());
        }
        if (message.tag() != null) {
            properties.put("TAGS", message.tag());
        }
        properties.put("UNIQ_KEY", newUniqueKey());
        properties.put("WAIT", "true");

        byte[] body = message.body();
        int sysFlag = 0;
        if (body.length > RemotingMessageCodec.COMPRESS_OVER_BYTES) {
            body = RemotingMessageCodec.compress(body);
            sysFlag |= RemotingMessageCodec.COMPRESSED_FLAG;
        }
        Map<String, String> header = new LinkedHashMap<>();
        header.put("a", producerGroup);
        header.put("b", message.topic());
        header.put("c", "TBW102");
        header.put("d", "4");
        header.put("e", String.valueOf(queue.queueId));
        header.put("f", String.valueOf(sysFlag));
        header.put("g", String.valueOf(System.currentTimeMillis()));
        header.put("h", "0");
        header.put("i", RemotingMessageCodec.encodeProperties(properties));
        header.put("j", "0");
        header.put("k", "false");
        header.put("m", "false");
        header.put("n", queue.brokerName);

        byte[] wire = body;
        RemotingReply reply;
        try {
            reply = exchange(queue.address, requestTimeoutMillis,
                    channel -> channel.call(SEND_MESSAGE_V2, header, wire, requestTimeoutMillis));
        } catch (MqException e) {
            routes.remove(message.topic());
            throw e;
        }
        if (!STORED_CODES.contains(reply.code())) {
            routes.remove(message.topic());
            throw new MqException("消息服务没有收下发往 " + message.topic() + " 的消息（应答码 " + reply.code() + "）",
                    reply.code(), null);
        }
        return new MqSendReceipt(reply.field("msgId"), queue.brokerName, queue.queueId,
                parseLong(reply.field("queueOffset"), -1));
    }

    // ------------------------------------------------------------ 消费

    @Override
    public List<MqDelivery> poll(String topic, String group, int maxMessages, Duration idleWait) {
        if (maxMessages < 1 || maxMessages > MAX_PULL_MESSAGES) {
            throw new IllegalArgumentException("一次取 1 到 " + MAX_PULL_MESSAGES + " 条");
        }
        List<ReadQueue> held = heldQueues(topic, group);
        int start = roundRobin.getAndIncrement();
        for (int i = 0; i < held.size(); i++) {
            ReadQueue queue = held.get(Math.floorMod(start + i, held.size()));
            List<MqDelivery> deliveries = pull(topic, group, queue, maxMessages);
            if (!deliveries.isEmpty()) {
                return deliveries;
            }
        }
        try {
            Thread.sleep(idleWait.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return List.of();
    }

    @Override
    public void commit(String group, List<MqDelivery> batch) {
        Map<String, MqDelivery> last = new LinkedHashMap<>();
        for (MqDelivery delivery : batch) {
            last.merge(delivery.brokerAddress() + "|" + delivery.topic() + "|" + delivery.queueId(), delivery,
                    (a, b) -> a.queueOffset() >= b.queueOffset() ? a : b);
        }
        for (MqDelivery delivery : last.values()) {
            commitOffset(delivery.brokerAddress(), group, delivery.topic(), delivery.queueId(),
                    delivery.queueOffset() + 1);
        }
    }

    private List<MqDelivery> pull(String topic, String group, ReadQueue queue, int maxMessages) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("consumerGroup", group);
        query.put("topic", topic);
        query.put("queueId", String.valueOf(queue.queueId));
        RemotingReply position = exchange(queue.address, requestTimeoutMillis,
                channel -> channel.call(QUERY_CONSUMER_OFFSET, query, null, requestTimeoutMillis));
        long offset;
        if (position.code() == SUCCESS) {
            offset = parseLong(position.field("offset"), 0);
        } else if (position.code() == QUERY_NOT_FOUND) {
            // 新的消费组：从队列里最早的消息开始，不丢消费组建起来之前已经发出的消息
            offset = 0;
        } else {
            throw new MqException("查消费位置被拒（应答码 " + position.code() + "）", position.code(), null);
        }

        Map<String, String> header = new LinkedHashMap<>();
        header.put("consumerGroup", group);
        header.put("topic", topic);
        header.put("queueId", String.valueOf(queue.queueId));
        header.put("queueOffset", String.valueOf(offset));
        header.put("maxMsgNums", String.valueOf(maxMessages));
        header.put("sysFlag", String.valueOf(PULL_FLAG_SUBSCRIPTION));
        header.put("commitOffset", "0");
        header.put("suspendTimeoutMillis", "0");
        header.put("subscription", "*");
        header.put("subVersion", "0");
        header.put("expressionType", "TAG");
        RemotingReply reply = exchange(queue.address, requestTimeoutMillis,
                channel -> channel.call(PULL_MESSAGE, header, null, requestTimeoutMillis));
        if (reply.code() == PULL_OFFSET_MOVED) {
            // 记的位置已经不在队列里了（太旧的消息被清掉，或者主题重建过）：挪到消息服务建议的位置，下一次从那里取
            commitOffset(queue.address, group, topic, queue.queueId, parseLong(reply.field("nextBeginOffset"), 0));
            return List.of();
        }
        if (NO_MESSAGE_CODES.contains(reply.code())) {
            return List.of();
        }
        if (reply.code() != SUCCESS) {
            if (reply.code() == TOPIC_NOT_EXIST) {
                routes.remove(topic);
            }
            throw new MqException("从 " + topic + " 取消息被拒（应答码 " + reply.code() + "）", reply.code(), null);
        }
        List<MqDelivery> deliveries = new ArrayList<>();
        for (RemotingMessageCodec.Decoded decoded : RemotingMessageCodec.decodeAll(reply.body())) {
            Map<String, String> properties = decoded.properties();
            deliveries.add(new MqDelivery(topic, properties.get("UNIQ_KEY"), properties.get("KEYS"),
                    properties.get("TAGS"), properties, decoded.body(), queue.brokerName, queue.address,
                    decoded.queueId(), decoded.queueOffset()));
        }
        return deliveries;
    }

    private void commitOffset(String address, String group, String topic, int queueId, long offset) {
        Map<String, String> header = new LinkedHashMap<>();
        header.put("consumerGroup", group);
        header.put("topic", topic);
        header.put("queueId", String.valueOf(queueId));
        header.put("commitOffset", String.valueOf(offset));
        RemotingReply reply = exchange(address, requestTimeoutMillis,
                channel -> channel.call(UPDATE_CONSUMER_OFFSET, header, null, requestTimeoutMillis));
        if (reply.code() != SUCCESS) {
            throw new MqException("提交消费位置被拒（应答码 " + reply.code() + "）", reply.code(), null);
        }
    }

    /** 这个实例现在占着的队列。隔一段时间续一次锁，顺便把别的实例放掉的队列占过来。 */
    private List<ReadQueue> heldQueues(String topic, String group) {
        String key = group + "|" + topic;
        Held held = heldQueues.get(key);
        if (held != null && System.nanoTime() - held.lockedNanos < LOCK_REFRESH_NANOS) {
            return held.queues;
        }
        Route route = route(topic);
        if (route.readQueues.isEmpty()) {
            throw new MqException("主题 " + topic + " 没有可读的队列");
        }
        Map<String, List<ReadQueue>> byBroker = new LinkedHashMap<>();
        for (ReadQueue queue : route.readQueues) {
            byBroker.computeIfAbsent(queue.address, address -> new ArrayList<>()).add(queue);
        }
        List<ReadQueue> locked = new ArrayList<>();
        byBroker.forEach((address, queues) -> {
            RemotingReply reply = lockRequest(LOCK_BATCH_MQ, address, group, topic, queues);
            if (reply.code() != SUCCESS) {
                throw new MqException("给 " + topic + " 的队列加锁被拒（应答码 " + reply.code() + "）", reply.code(), null);
            }
            try {
                for (JsonNode ok : RemotingChannel.JSON.readTree(reply.body()).path("lockOKMQSet")) {
                    int queueId = ok.path("queueId").asInt();
                    queues.stream().filter(queue -> queue.queueId == queueId).findFirst().ifPresent(locked::add);
                }
            } catch (IOException e) {
                throw new MqException("加锁的应答读不懂", e);
            }
        });
        heldQueues.put(key, new Held(group, topic, List.copyOf(locked), System.nanoTime()));
        return locked;
    }

    private RemotingReply lockRequest(int code, String address, String group, String topic, List<ReadQueue> queues) {
        List<Map<String, Object>> set = new ArrayList<>();
        for (ReadQueue queue : queues) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("topic", topic);
            one.put("brokerName", queue.brokerName);
            one.put("queueId", queue.queueId);
            set.add(one);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("consumerGroup", group);
        body.put("clientId", consumerClientId);
        body.put("mqSet", set);
        byte[] bytes;
        try {
            bytes = RemotingChannel.JSON.writeValueAsBytes(body);
        } catch (IOException e) {
            throw new MqException("加锁的请求拼不出来", e);
        }
        return exchange(address, requestTimeoutMillis,
                channel -> channel.call(code, Map.of(), bytes, requestTimeoutMillis));
    }

    // ------------------------------------------------------------ 路由

    private Route route(String topic) {
        Route cached = routes.get(topic);
        if (cached != null && System.nanoTime() - cached.loadedNanos < ROUTE_TTL_NANOS) {
            return cached;
        }
        Route loaded = loadRoute(topic);
        routes.put(topic, loaded);
        return loaded;
    }

    private Route loadRoute(String topic) {
        MqException last = null;
        for (String nameServer : nameServers) {
            RemotingReply reply;
            try {
                reply = exchange(nameServer, requestTimeoutMillis,
                        channel -> channel.call(GET_ROUTE_BY_TOPIC, Map.of("topic", topic), null, requestTimeoutMillis));
            } catch (MqException e) {
                last = e;
                continue;
            }
            if (reply.code() == TOPIC_NOT_EXIST) {
                throw new MqException("主题 " + topic + " 不存在（主题要由部署脚本事先建好）", TOPIC_NOT_EXIST, null);
            }
            if (reply.code() != SUCCESS) {
                throw new MqException("取主题 " + topic + " 的路由被拒（应答码 " + reply.code() + "）", reply.code(), null);
            }
            try {
                return parseRoute(RemotingChannel.JSON.readTree(reply.body()));
            } catch (IOException e) {
                throw new MqException("主题 " + topic + " 的路由读不懂", e);
            }
        }
        throw last == null ? new MqException("取不到主题 " + topic + " 的路由") : last;
    }

    private static Route parseRoute(JsonNode root) {
        Map<String, String> masters = new HashMap<>();
        for (JsonNode broker : root.path("brokerDatas")) {
            JsonNode master = broker.path("brokerAddrs").get(MASTER_ID);
            if (master != null) {
                masters.put(broker.path("brokerName").asText(), master.asText());
            }
        }
        List<WriteQueue> writeQueues = new ArrayList<>();
        List<ReadQueue> readQueues = new ArrayList<>();
        for (JsonNode queueData : root.path("queueDatas")) {
            String brokerName = queueData.path("brokerName").asText();
            String address = masters.get(brokerName);
            if (address == null) {
                continue;
            }
            int perm = queueData.path("perm").asInt();
            if ((perm & PERM_WRITE) != 0) {
                for (int queueId = 0; queueId < queueData.path("writeQueueNums").asInt(); queueId++) {
                    writeQueues.add(new WriteQueue(brokerName, address, queueId));
                }
            }
            if ((perm & PERM_READ) != 0) {
                for (int queueId = 0; queueId < queueData.path("readQueueNums").asInt(); queueId++) {
                    readQueues.add(new ReadQueue(brokerName, address, queueId));
                }
            }
        }
        // 排好序，各个实例按同一个键选到的是同一个队列
        writeQueues.sort(Comparator.comparing((WriteQueue queue) -> queue.brokerName)
                .thenComparingInt(queue -> queue.queueId));
        readQueues.sort(Comparator.comparing((ReadQueue queue) -> queue.brokerName)
                .thenComparingInt(queue -> queue.queueId));
        return new Route(List.copyOf(writeQueues), List.copyOf(readQueues), System.nanoTime());
    }

    // ------------------------------------------------------------ 连接

    private interface Exchange {
        RemotingReply apply(RemotingChannel channel) throws IOException;
    }

    private RemotingReply exchange(String address, int waitMillis, Exchange exchange) {
        if (closed) {
            throw new MqException("消息队列客户端已经关闭");
        }
        Pool pool = pools.computeIfAbsent(address, key -> new Pool(maxConnectionsPerAddress));
        try {
            if (!pool.permits.tryAcquire(waitMillis, TimeUnit.MILLISECONDS)) {
                throw new MqException("到 " + address + " 的连接都在用，等了 " + waitMillis + " 毫秒没等到");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MqException("等连接时被打断", e);
        }
        try {
            RemotingChannel channel = pool.idle.pollFirst();
            while (channel != null && channel.idleMillis() > MAX_IDLE_MILLIS) {
                channel.close();
                channel = pool.idle.pollFirst();
            }
            boolean reused = channel != null;
            if (channel == null) {
                channel = open(address);
            }
            try {
                RemotingReply reply = exchange.apply(channel);
                release(pool, channel);
                return reply;
            } catch (IOException first) {
                channel.close();
                if (!reused || first instanceof SocketTimeoutException) {
                    throw new MqException("和 " + address + " 通信出错", first);
                }
            }
            channel = open(address);
            try {
                RemotingReply reply = exchange.apply(channel);
                release(pool, channel);
                return reply;
            } catch (IOException again) {
                channel.close();
                throw new MqException("和 " + address + " 通信出错", again);
            }
        } finally {
            pool.permits.release();
        }
    }

    private RemotingChannel open(String address) {
        try {
            return RemotingChannel.connect(address, connectTimeoutMillis);
        } catch (IOException e) {
            throw new MqException("连不上 " + address, e);
        }
    }

    private void release(Pool pool, RemotingChannel channel) {
        if (closed) {
            channel.close();
        } else {
            pool.idle.addFirst(channel);
        }
    }

    @Override
    public void close() {
        // 把占着的队列放掉，别的实例不用等锁过期就能接手
        for (Held held : heldQueues.values()) {
            Map<String, List<ReadQueue>> byBroker = new LinkedHashMap<>();
            for (ReadQueue queue : held.queues) {
                byBroker.computeIfAbsent(queue.address, address -> new ArrayList<>()).add(queue);
            }
            byBroker.forEach((address, queues) -> {
                try {
                    lockRequest(UNLOCK_BATCH_MQ, address, held.group, held.topic, queues);
                } catch (MqException ignored) {
                    // 放不掉就等它在消息服务上自己过期
                }
            });
        }
        heldQueues.clear();
        closed = true;
        for (Pool pool : pools.values()) {
            RemotingChannel channel;
            while ((channel = pool.idle.pollFirst()) != null) {
                channel.close();
            }
        }
    }

    private String newUniqueKey() {
        byte[] bytes = new byte[16];
        System.arraycopy(clientId, 0, bytes, 0, 8);
        long next = sequence.incrementAndGet();
        long stamp = (System.currentTimeMillis() << 20) ^ next;
        for (int i = 0; i < 8; i++) {
            bytes[15 - i] = (byte) (stamp >>> (8 * i));
        }
        return HexFormat.of().withUpperCase().formatHex(bytes);
    }

    private static long parseLong(String text, long fallback) {
        try {
            return text == null ? fallback : Long.parseLong(text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static final class Pool {
        private final Semaphore permits;
        private final ConcurrentLinkedDeque<RemotingChannel> idle = new ConcurrentLinkedDeque<>();

        private Pool(int size) {
            this.permits = new Semaphore(size);
        }
    }

    private record WriteQueue(String brokerName, String address, int queueId) {
    }

    private record ReadQueue(String brokerName, String address, int queueId) {
    }

    private record Route(List<WriteQueue> writeQueues, List<ReadQueue> readQueues, long loadedNanos) {
    }

    private record Held(String group, String topic, List<ReadQueue> queues, long lockedNanos) {
    }
}
