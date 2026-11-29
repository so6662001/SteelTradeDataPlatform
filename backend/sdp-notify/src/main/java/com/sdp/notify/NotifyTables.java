package com.sdp.notify;

/**
 * 通知组件用的七张表的名字。正式环境用 {@link #standard()}；测试里换成 it_notify_ 开头的临时表，不动正式的表。
 *
 * @param template  后台改过的模板和通道开关
 * @param outbox    发件箱：业务事务里写进来，等着投递
 * @param event     通知事件记录（按月分区）
 * @param delivery  发送记录：一个事件、一个接收人、一个通道一行（按月分区）
 * @param attempt   每一次发送尝试（按月分区，只追加）
 * @param sendQueue 外部通道的发送队列：还没有结果的发送
 * @param inbox     站内信（按月分区）
 */
public record NotifyTables(String template, String outbox, String event, String delivery, String attempt,
                           String sendQueue, String inbox) {

    private static final String TEST_PREFIX = "it_notify_";

    public static NotifyTables standard() {
        return new NotifyTables("notify_template", "notify_outbox", "notify_event", "notify_delivery",
                "notify_delivery_attempt", "notify_send_queue", "notify_inbox");
    }

    /** 测试用的一套临时表：it_notify_{tag}_template 等。 */
    public static NotifyTables forTest(String tag) {
        if (tag == null || !tag.matches("[a-z0-9]{1,16}")) {
            throw new IllegalArgumentException("临时表的标记只能是 1 到 16 个小写字母或数字");
        }
        String prefix = TEST_PREFIX + tag + "_";
        return new NotifyTables(prefix + "template", prefix + "outbox", prefix + "event", prefix + "delivery",
                prefix + "attempt", prefix + "queue", prefix + "inbox");
    }

    /**
     * 表名只能是正式的名字，或者 it_notify_ 开头的临时表名。表名会拼进 SQL，所以每个存储类在构造时都过这一道。
     */
    public static String requireTable(String table, String standardName) {
        if (table == null || !(table.equals(standardName) || table.matches("it_notify_[a-z0-9_]{1,40}"))) {
            throw new IllegalArgumentException("表名不合法：只能是 " + standardName + " 或 it_notify_ 开头的临时表");
        }
        return table;
    }
}
