-- 变更单上“还有一条通知没有发出去”的标记（T-M0-12 接通知组件）。
-- 标记和状态在同一条语句里一起改：提交时写 REVIEW_PENDING（PRD 08 第 8.3 节“参数变更待复核”），
-- 进入待生效并且要公告的写 ANNOUNCEMENT（第 8.2 节“披露参数将调整”），驳回、撤回、生效前撤销时清空。
-- 所以“状态改了、通知没记下来”这种情况不会出现；发通知的任务按这个标记找要发的，发完清空，
-- 中途出错下一轮从头再发，通知组件按幂等键去重，不会多发。
-- 找带标记的行用的索引在 V61（TiDB 不能在同一条语句里给刚加的列建索引）。
ALTER TABLE param_change
    ADD COLUMN notice_pending VARCHAR(16) NULL COMMENT '还没有发出去的通知：REVIEW_PENDING 待复核，ANNOUNCEMENT 生效前公告；没有要发的为空';
