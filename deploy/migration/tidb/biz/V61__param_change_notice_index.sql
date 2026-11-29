-- 找“还有通知没发出去”的变更用的索引（标记列在 V60）。绝大多数行的标记是 NULL，索引只用来找不是 NULL 的那几行。
ALTER TABLE param_change
    ADD KEY idx_param_change_notice (notice_pending, change_id);
