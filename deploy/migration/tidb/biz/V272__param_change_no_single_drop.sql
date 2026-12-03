-- 去掉原来只建在申请编号上的唯一索引（新的在 V271）：一起改的变更单几行共用一个申请编号，旧索引不容许。
ALTER TABLE param_change
    DROP INDEX uk_param_change_no;
