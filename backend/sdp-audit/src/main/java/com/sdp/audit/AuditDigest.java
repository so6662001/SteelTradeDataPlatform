package com.sdp.audit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * 审计行的摘要和摘要链。
 *
 * <p>每一行的摘要 = SHA-256（表名、算法版本、链标识、链内序号、上一行的摘要、这一行的全部内容）。
 * 一个应用实例对一张表有一条链，序号从 1 连续递增。事后改了某一行的内容，这一行的摘要对不上；
 * 删掉链中间的一行，序号断开、后一行记着的“上一行摘要”也对不上。
 *
 * <p>管不到的（见 backend/README.md 的“审计留痕”）：摘要不带密钥，能直接改库的人可以连摘要一起重算；
 * 从链尾删、整条链删也看不出来。这两件事要靠带密钥的摘要或者把每天的摘要存到库外，现在没有做。
 */
public final class AuditDigest {

    /** 现在的算法版本，写进 digest_version 列。换算法时加一个版本，旧行按旧版本校验。 */
    public static final int VERSION = 1;

    /** 链的第一行没有上一行，prev_digest 记 64 个 0。 */
    public static final String GENESIS = "0".repeat(64);

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private AuditDigest() {
    }

    public static String of(AuditRow row, long chainId, long chainSeq, String prevDigest) {
        Canonical text = new Canonical("audit_log", chainId, chainSeq, prevDigest);
        text.add(row.enterpriseId()).add(row.auditDate().toString()).add(row.auditId()).add(row.opId())
                .add(time(row.occurredAt())).add(row.outcome()).add(row.category()).add(row.action())
                .add(row.actorType()).add(row.actorSide()).add(row.actorUserId()).add(row.actorName())
                .add(row.actorRoles()).add(row.targetEnterpriseId()).add(row.objectType()).add(row.objectId())
                .add(row.summary()).add(row.reason()).add(row.refNo()).add(row.beforeValue()).add(row.afterValue())
                .add(row.errorCode()).add(row.failureReason()).add(row.requestId()).add(row.clientIp())
                .add(row.appName());
        return text.sha256();
    }

    public static String of(QueryAuditRow row, long chainId, long chainSeq, String prevDigest) {
        Canonical text = new Canonical("query_audit", chainId, chainSeq, prevDigest);
        text.add(row.enterpriseId()).add(row.auditDate().toString()).add(row.auditId())
                .add(time(row.occurredAt())).add(row.outcome()).add(row.channel())
                .add(row.includesPrice() ? 1L : 0L).add(row.actorType()).add(row.actorSide())
                .add(row.actorUserId()).add(row.actorName()).add(row.actorRoles()).add(row.buyerId())
                .add(row.memberVersion()).add(row.paramVersion()).add(row.viewCode()).add(row.conditions())
                .add(row.hitCells()).add(row.maskedCells()).add(row.maskedBreakdown()).add(row.exportRows())
                .add(row.exportNo()).add(row.errorCode()).add(row.requestId()).add(row.clientIp())
                .add(row.appName());
        return text.sha256();
    }

    /** 从审计库读回来的一行，内容和它自己记的摘要对不对得上。 */
    public static boolean matchesLog(Stamped<AuditRow> stamped) {
        ChainStamp stamp = stamped.stamp();
        return stamp.digestVersion() == VERSION
                && of(stamped.row(), stamp.chainId(), stamp.chainSeq(), stamp.prevDigest()).equals(stamp.rowDigest());
    }

    public static boolean matchesQuery(Stamped<QueryAuditRow> stamped) {
        ChainStamp stamp = stamped.stamp();
        return stamp.digestVersion() == VERSION
                && of(stamped.row(), stamp.chainId(), stamp.chainSeq(), stamp.prevDigest()).equals(stamp.rowDigest());
    }

    /**
     * 检查同一条链上按序号排好的一段：序号是不是连续，每一行记的“上一行摘要”是不是上一行的摘要。
     * 只看链的几列，各行自己的摘要对不对用 {@link #matchesLog}、{@link #matchesQuery} 另查。
     *
     * @return 第一处对不上的地方的说明；都对得上返回空
     */
    public static Optional<String> firstBreak(List<ChainStamp> stampsInSeqOrder) {
        ChainStamp previous = null;
        for (ChainStamp stamp : stampsInSeqOrder) {
            if (previous == null) {
                if (stamp.chainSeq() == 1 && !GENESIS.equals(stamp.prevDigest())) {
                    return Optional.of("链 " + stamp.chainId() + " 的第 1 行记的上一行摘要不是初始值");
                }
            } else if (stamp.chainId() != previous.chainId()) {
                return Optional.of("不是同一条链：" + previous.chainId() + " 和 " + stamp.chainId());
            } else if (stamp.chainSeq() != previous.chainSeq() + 1) {
                return Optional.of("链 " + stamp.chainId() + " 在序号 " + previous.chainSeq() + " 后面缺行");
            } else if (!stamp.prevDigest().equals(previous.rowDigest())) {
                return Optional.of("链 " + stamp.chainId() + " 序号 " + stamp.chainSeq() + " 记的上一行摘要对不上");
            }
            previous = stamp;
        }
        return Optional.empty();
    }

    private static String time(LocalDateTime time) {
        return TIME.format(time);
    }

    /** 把各项按固定顺序接成一段文字：每一项前面带长度，免得相邻两项的内容挪一挪还能算出同一个摘要。 */
    private static final class Canonical {

        private final StringBuilder text = new StringBuilder(512);

        Canonical(String table, long chainId, long chainSeq, String prevDigest) {
            add(table).add((long) VERSION).add(chainId).add(chainSeq).add(prevDigest);
        }

        Canonical add(String value) {
            if (value == null) {
                text.append("~|");
            } else {
                text.append(value.length()).append(':').append(value).append('|');
            }
            return this;
        }

        Canonical add(long value) {
            return add(Long.toString(value));
        }

        Canonical add(Integer value) {
            return add(value == null ? null : value.toString());
        }

        String sha256() {
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                return HexFormat.of().formatHex(digest.digest(text.toString().getBytes(StandardCharsets.UTF_8)));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("这个 Java 运行环境没有 SHA-256", e);
            }
        }
    }
}
