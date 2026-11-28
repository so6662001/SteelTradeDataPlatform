package com.sdp.common.id.persistence.biz;

import com.sdp.common.id.IdGenerationException;
import com.sdp.common.id.SnowflakeIdGenerator;
import com.sdp.common.id.WorkerGrant;
import com.sdp.common.id.WorkerIdProvider;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 在业务库的 sys_worker_lease 表里租机器号。
 *
 * <p>怎么保证不重复：
 * <ul>
 * <li>同一时刻：一行就是一个机器号，谁把自己的名字写进去谁用。只有租约过期的行才能被别人接手，
 * 接手用“带条件的更新”，两个实例抢同一行只有一个成功。</li>
 * <li>前后两个持有者：持有者每次续约都把“时间戳最多用到哪里”登记到 last_ts_ms，自己不会用超过它的时间戳；
 * 下一个持有者从它之后开始用。所以即使上一个持有者卡住了、时钟不准，两者生成的标识也不会相同。</li>
 * </ul>
 *
 * <p>第一次生成标识时才去租，不生成标识的实例不占机器号。后台每隔租期的三分之一续约一次。
 * 数据库连不上的时间超过租期时，暂时生成不了标识（抛异常），恢复后自动恢复。
 *
 * <p>过期的判断用数据库的时间（NOW(3)），不用各实例自己的时钟。
 */
public final class LeasedWorkerIdProvider implements WorkerIdProvider {

    private static final Logger log = LoggerFactory.getLogger(LeasedWorkerIdProvider.class);

    private static final String DEFAULT_TABLE = "sys_worker_lease";
    private static final int MAX_ATTEMPTS = 20;

    private final JdbcTemplate jdbcTemplate;
    private final String table;
    private final String appName;
    private final long ttlSeconds;
    private final LongSupplier clock;
    private final String holder = UUID.randomUUID().toString();

    private WorkerGrant current;
    private boolean released;
    private ScheduledExecutorService heartbeat;

    public LeasedWorkerIdProvider(JdbcTemplate bizJdbcTemplate, String appName, Duration ttl) {
        this(bizJdbcTemplate, appName, ttl, System::currentTimeMillis);
    }

    public LeasedWorkerIdProvider(JdbcTemplate bizJdbcTemplate, String appName, Duration ttl, LongSupplier clock) {
        this(bizJdbcTemplate, appName, ttl, clock, DEFAULT_TABLE);
    }

    /** 表名可以换，只是为了测试时用临时表，不动正式的表。 */
    LeasedWorkerIdProvider(JdbcTemplate bizJdbcTemplate, String appName, Duration ttl, LongSupplier clock,
            String table) {
        if (!table.matches("[a-z][a-z0-9_]*")) {
            throw new IllegalArgumentException("表名不合法");
        }
        this.table = table;
        if (ttl.toSeconds() < 3) {
            throw new IllegalArgumentException("机器号的租期不能短于 3 秒");
        }
        this.jdbcTemplate = bizJdbcTemplate;
        this.appName = appName == null || appName.isBlank() ? "unknown"
                : appName.substring(0, Math.min(32, appName.length()));
        this.ttlSeconds = ttl.toSeconds();
        this.clock = clock;
    }

    @Override
    public synchronized WorkerGrant grant(long neededMillis) {
        if (released) {
            throw new IdGenerationException("机器号已经归还");
        }
        try {
            if (current != null && neededMillis > current.ceilingMillis() && !renew(neededMillis)) {
                log.warn("机器号 {} 的租约已经失效，重新租一个", current.workerId());
                current = null;
            }
            if (current == null) {
                current = acquire(neededMillis);
                startHeartbeat();
                log.info("租到机器号 {}", current.workerId());
            }
            return current;
        } catch (DataAccessException e) {
            throw new IdGenerationException("租机器号时访问业务库失败，暂时不能生成标识", e);
        }
    }

    @Override
    public synchronized void release(long lastUsedMillis) {
        if (released) {
            return;
        }
        released = true;
        if (heartbeat != null) {
            heartbeat.shutdownNow();
        }
        if (current == null) {
            return;
        }
        try {
            // 把上限改回实际用到的地方，下一个持有者不用等
            jdbcTemplate.update("UPDATE " + table + " SET expires_at = NOW(3), last_ts_ms = ?, updated_at = NOW(3) "
                    + "WHERE worker_id = ? AND holder = ?",
                    Math.max(lastUsedMillis, current.floorMillis()), current.workerId(), holder);
            log.info("已归还机器号 {}", current.workerId());
        } catch (DataAccessException e) {
            // 归还失败不要紧：租约到期以后别人照样能接手
            log.warn("归还机器号 {} 失败，等租约到期后自动释放：{}", current.workerId(), e.getClass().getSimpleName());
        }
        current = null;
    }

    /** 当前持有的机器号；还没有租到时返回 -1。 */
    public synchronized int currentWorkerId() {
        return current == null ? -1 : current.workerId();
    }

    /** 续约一次。后台定时调用；测试里也可以直接调。 */
    public synchronized void heartbeat() {
        if (released || current == null) {
            return;
        }
        try {
            if (!renew(clock.getAsLong())) {
                log.warn("机器号 {} 的租约已经失效，下次生成标识时重新租", current.workerId());
                current = null;
            }
        } catch (DataAccessException e) {
            // 续不上先不管，已登记的上限用完之前还能继续生成标识
            log.warn("机器号 {} 续约失败：{}", current.workerId(), e.getClass().getSimpleName());
        }
    }

    private boolean renew(long neededMillis) {
        long ceiling = Math.max(current.ceilingMillis(), Math.max(clock.getAsLong(), neededMillis) + ttlSeconds * 1000);
        int updated = jdbcTemplate.update("UPDATE " + table
                + " SET expires_at = DATE_ADD(NOW(3), INTERVAL ? SECOND), last_ts_ms = ?, updated_at = NOW(3) "
                + "WHERE worker_id = ? AND holder = ? AND expires_at > NOW(3)",
                ttlSeconds, ceiling, current.workerId(), holder);
        if (updated != 1) {
            return false;
        }
        current = new WorkerGrant(current.workerId(), current.floorMillis(), ceiling);
        return true;
    }

    private WorkerGrant acquire(long neededMillis) {
        long now = Math.max(clock.getAsLong(), neededMillis);
        long ceiling = now + ttlSeconds * 1000;
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            // 先接手过期的：上一个持有者登记的上限已经过去了的才要，不然要等本机时钟追上来
            List<Map<String, Object>> expired = jdbcTemplate.queryForList("SELECT worker_id, holder, last_ts_ms FROM "
                    + table + " WHERE worker_id BETWEEN 0 AND ? AND expires_at < NOW(3) AND last_ts_ms < ? "
                    + "ORDER BY worker_id LIMIT 8", SnowflakeIdGenerator.MAX_WORKER_ID, now);
            for (Map<String, Object> row : expired) {
                int workerId = ((Number) row.get("worker_id")).intValue();
                long floor = ((Number) row.get("last_ts_ms")).longValue();
                int updated = jdbcTemplate.update("UPDATE " + table + " SET holder = ?, app_name = ?, "
                        + "expires_at = DATE_ADD(NOW(3), INTERVAL ? SECOND), last_ts_ms = ?, updated_at = NOW(3) "
                        + "WHERE worker_id = ? AND holder = ? AND last_ts_ms = ? AND expires_at < NOW(3)",
                        holder, appName, ttlSeconds, ceiling, workerId, row.get("holder"), floor);
                if (updated == 1) {
                    return new WorkerGrant(workerId, floor, ceiling);
                }
            }
            // 没有可接手的，占一个没人用过的
            int free = firstUnusedWorkerId();
            if (free < 0) {
                if (expired.isEmpty()) {
                    break;
                }
                continue;
            }
            try {
                jdbcTemplate.update("INSERT INTO " + table
                        + " (worker_id, holder, app_name, expires_at, last_ts_ms, updated_at) "
                        + "VALUES (?, ?, ?, DATE_ADD(NOW(3), INTERVAL ? SECOND), ?, NOW(3))",
                        free, holder, appName, ttlSeconds, ceiling);
                return new WorkerGrant(free, 0, ceiling);
            } catch (DuplicateKeyException e) {
                // 被别的实例抢先了，再来
            }
        }
        throw new IdGenerationException("租不到机器号：" + (SnowflakeIdGenerator.MAX_WORKER_ID + 1)
                + " 个机器号都在使用中，或者一直被别的实例抢先");
    }

    private int firstUnusedWorkerId() {
        List<Integer> used = jdbcTemplate.queryForList("SELECT worker_id FROM " + table
                + " WHERE worker_id BETWEEN 0 AND ? ORDER BY worker_id", Integer.class,
                SnowflakeIdGenerator.MAX_WORKER_ID);
        int candidate = 0;
        for (int workerId : used) {
            if (workerId != candidate) {
                break;
            }
            candidate++;
        }
        return candidate > SnowflakeIdGenerator.MAX_WORKER_ID ? -1 : candidate;
    }

    private void startHeartbeat() {
        if (heartbeat != null) {
            return;
        }
        heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "sdp-worker-lease");
            thread.setDaemon(true);
            return thread;
        });
        long periodMillis = Math.max(1000, ttlSeconds * 1000 / 3);
        heartbeat.scheduleWithFixedDelay(this::heartbeat, periodMillis, periodMillis, TimeUnit.MILLISECONDS);
    }
}
