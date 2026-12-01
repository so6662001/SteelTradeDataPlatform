-- 按变更单找“两项一起改”的两行用的索引（标记列在 V240）。绝大多数行的 pair_id 是 NULL，索引只用来找不是 NULL 的那几行。
ALTER TABLE param_change
    ADD KEY idx_param_change_pair (pair_id, change_id);
