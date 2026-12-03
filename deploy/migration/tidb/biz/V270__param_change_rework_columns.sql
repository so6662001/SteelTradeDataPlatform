-- 参数中心返工（T-M0-12，7G 线）给变更单加的列。业务方 2026-12-01 确认的几处流程要记的东西都在这里，一次加完：
-- 一、一起改的变更单只用一个申请编号（OQ-282）。一张变更单在这张表里是两行或三行，几行的 change_no 相同。
--     change_no_holder 标出哪一行占着这个编号：单项变更和变更单里主的一行（k）是 1，随行的各行是 NULL。
--     唯一索引改建在（change_no，change_no_holder）上（V271），唯一索引不管 NULL，所以随行的各行不和主的一行相撞，
--     而一个编号仍然只能被一张变更单占着。原有的行都取默认值 1，和原来“每行一个编号”一样。
-- 二、收紧类变更可以关闭提前公告，关闭必须填原因（OQ-284）。announce_off_reason 有值就是关闭了公告。
-- 三、公告到“生效时间减提前天数”那一刻才发出（OQ-296）。announce_at 是发出日；announce_started_at 是公告开始往外发的时刻，
--     从这一刻起算“发过公告”，之后撤销的要通知下游公告作废；announced_at 是发完的时刻。一起改的变更单后两列只记在主的一行上。
-- 四、生效前撤销要另一人复核（OQ-063、OQ-295）。status 多一个取值 CANCEL_REVIEW 撤销待复核（仍是在途，到时间照常生效）。
--     cancel_ 开头的各列记最近一次撤销申请：谁在什么时候为什么申请，谁在什么时候复核、意见是什么。
--     cancel_status：APPLIED 待复核，APPROVED 复核通过（变更已撤销），REJECTED 已驳回（变更回到待生效），
--     CLOSED 变更到时间照常生效、申请自动关闭。cancel_notified_at 是这一次申请通知复核人的时刻，没通知过为空。
-- 都是可空的列，原有的行不受影响。新的唯一索引在 V271（TiDB 不能在同一条语句里给刚加的列建索引）。
ALTER TABLE param_change
    ADD COLUMN change_no_holder TINYINT NULL DEFAULT 1 COMMENT '是否占着申请编号：单项变更和一起改里主的一行是 1，一起改里随行的各行为空',
    ADD COLUMN announce_off_reason VARCHAR(512) NULL COMMENT '关闭提前公告的原因；没有关闭、或者不用公告的为空',
    ADD COLUMN announce_at DATETIME(3) NULL COMMENT '公告的发出日：生效时间减提前公告的天数；不提前公告的为空',
    ADD COLUMN announce_started_at DATETIME(3) NULL COMMENT '公告开始往外发的时刻，从这一刻起算发过公告；没开始为空',
    ADD COLUMN announced_at DATETIME(3) NULL COMMENT '公告发完的时刻；没发完为空',
    ADD COLUMN cancel_status VARCHAR(16) NULL COMMENT '最近一次撤销申请：APPLIED 待复核，APPROVED 复核通过，REJECTED 已驳回，CLOSED 变更已生效申请关闭；没申请过为空',
    ADD COLUMN cancel_applicant_id BIGINT NULL COMMENT '申请撤销的人的用户标识',
    ADD COLUMN cancel_applicant_account VARCHAR(64) NULL COMMENT '申请撤销的人的账号',
    ADD COLUMN cancel_applicant_name VARCHAR(64) NULL COMMENT '申请撤销的人的姓名',
    ADD COLUMN cancel_applied_at DATETIME(3) NULL COMMENT '申请撤销的时间',
    ADD COLUMN cancel_reason VARCHAR(512) NULL COMMENT '撤销的原因',
    ADD COLUMN cancel_reviewer_id BIGINT NULL COMMENT '复核撤销的人的用户标识；自动关闭的为空',
    ADD COLUMN cancel_reviewer_account VARCHAR(64) NULL COMMENT '复核撤销的人的账号',
    ADD COLUMN cancel_reviewer_name VARCHAR(64) NULL COMMENT '复核撤销的人的姓名',
    ADD COLUMN cancel_reviewed_at DATETIME(3) NULL COMMENT '复核撤销的时间；自动关闭的是变更生效的时刻',
    ADD COLUMN cancel_review_comment VARCHAR(512) NULL COMMENT '复核撤销的意见；驳回时必有',
    ADD COLUMN cancel_notified_at DATETIME(3) NULL COMMENT '这一次撤销申请通知复核人的时刻；没通知过为空';
