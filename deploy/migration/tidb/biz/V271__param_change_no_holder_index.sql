-- 申请编号的唯一索引改建在（申请编号，是否占着编号）上（列在 V270）。一起改的变更单几行共用一个编号，
-- 随行的各行 change_no_holder 是 NULL，唯一索引不管 NULL；占着编号的行（单项变更、变更单里主的一行）仍然不能重号。
-- 原来只建在申请编号上的唯一索引在 V272 去掉：先建新的再去掉旧的，中间没有“编号不设防”的时刻。
ALTER TABLE param_change
    ADD UNIQUE KEY uk_param_change_no_holder (change_no, change_no_holder);
