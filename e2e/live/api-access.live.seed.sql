-- PG-D02 ERP 接口接入页联调（api-access.live.spec.ts）的预置数据：给种子企业 9200011（虚构庚钢贸有限公司）放一条“已通过”的下游准入。
-- 后端只让准入已通过的企业创建应用；测试环境里这家企业本来没有准入记录。
-- 一家企业只能有一条准入（唯一键）：别人已经给这家企业放了准入时，这里会报主键或唯一键冲突，就不要跑联调，先问是谁的。
-- 写法和后端自己的测试 DownstreamAccessApiTest 一样，只是申请标识换成 7F 线自己的 9680000011。
INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, status_version, business_form,
    non_steel_only, source, certified_at_submit, submit_seq, submitted_by, submitted_by_name, first_submitted_at, submitted_at,
    conclusion, reviewed_by, reviewed_at, created_at, updated_at)
VALUES (9680000011, 9200011, 'E2E-T-M2-20-虚构庚钢贸有限公司', 'APPROVED', 1, 'TRADER',
    0, 'SELF_REGISTERED', 1, 1, 1, 'E2E-T-M2-20-联系人', NOW(3), NOW(3),
    'APPROVE', 9100101, NOW(3), NOW(3), NOW(3));
INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, created_at)
VALUES (9680000011, 1, 'CONSTRUCTION_STEEL', 1, NOW(3));
