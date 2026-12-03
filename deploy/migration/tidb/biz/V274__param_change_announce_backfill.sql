-- 给已有的变更单补上公告的发出日和“发没发过”（列在 V270）。原来的做法是复核通过以后就发公告：
-- 提前公告天数大于 0 的行，发出日按新规则补成生效时间减提前天数；已经进入过待生效、并且待发的标记已经清掉的，
-- 公告当时已经发出，开始和发完的时刻按复核通过的时刻补（不须复核的按提交的时刻）。标记还在的是还没发出去的，
-- 留给发通知的任务到了发出日再发。只补 announce_at 还空着的行，所以可以重复执行；没有这样的行时一行也不改。
UPDATE param_change
SET announce_started_at = CASE WHEN status IN ('PENDING_EFFECTIVE', 'EFFECTIVE', 'SUPERSEDED') AND notice_pending IS NULL
                               THEN COALESCE(reviewed_at, submitted_at) ELSE NULL END,
    announced_at = CASE WHEN status IN ('PENDING_EFFECTIVE', 'EFFECTIVE', 'SUPERSEDED') AND notice_pending IS NULL
                        THEN COALESCE(reviewed_at, submitted_at) ELSE NULL END,
    announce_at = DATE_SUB(effective_at, INTERVAL announce_days DAY)
WHERE announce_days > 0
  AND effective_at IS NOT NULL
  AND announce_at IS NULL;
