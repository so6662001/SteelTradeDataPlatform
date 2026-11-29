-- 种子数据：替身种子企业在企业与购买主体各表里的对应行（T-M1-07）。
--
-- 只给测试环境用，不是迁移脚本，生产环境不执行。
-- 这些企业是虚构的（名称里带“虚构”二字），和登录替身的种子账号是同一批：
-- backend/sdp-ports 的 StubSeedAccounts（给人看的清单是 deploy/seed-accounts.txt）。
-- 两边要一致，有测试保证（backend/sdp-enterprise 的 EnterpriseSeedScriptTest、EnterpriseSeedScriptIT）：
-- 种子账号里的企业有上游身份的，这里有档案和购买主体；有下游身份的，这里有档案和板块状态；
-- 没有开通任何身份的（9200031）这里没有行。
--
-- 用法（库名在命令行里给，脚本里的表名不带库名）：
--   cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/10-enterprise.sql'
-- 要在迁移（V50 至 V54 建表）之后执行。
--
-- 可以重复执行：
--   企业档案按种子的定义覆盖（名称、统一社会信用代码、身份以这里为准）；
--   板块状态、状态变更事件、购买主体已经有行的不动，测试时改过的状态不会被冲掉。
--
-- 约定：
--   统一社会信用代码是编的，以 XXSEED 开头，不会和真的代码相同；
--   购买主体标识是企业标识加 100000（9300001 起），事件标识是 9400001 起，都在种子数据专用的范围里；
--   下游企业的板块状态是“正常”，配了“准入通过”“首次有效报送”两条已经发出的事件，状态版本号是 2，
--   这样状态和事件对得上，也不会在环境起来以后补发出两条和实际操作无关的事件。

INSERT INTO enterprise
    (enterprise_id, name, credit_code, upstream_identity, downstream_identity, enterprise_type, source,
     joined_at, certified_at, cert_synced_at, profile_version, created_at, updated_at)
VALUES
    (9200001, '虚构甲钢铁有限公司', 'XXSEED000009200001', 1, 0, 'MANUFACTURER', NULL, '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9200002, '虚构乙五金制造有限公司', 'XXSEED000009200002', 1, 0, 'MANUFACTURER', NULL, '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9200003, '虚构丙建材有限公司', 'XXSEED000009200003', 1, 0, 'MANUFACTURER', NULL, '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9200004, '虚构丁机电有限公司', 'XXSEED000009200004', 1, 0, 'MANUFACTURER', NULL, '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9200005, '虚构戊化工有限公司', 'XXSEED000009200005', 1, 0, 'MANUFACTURER', NULL, '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9200011, '虚构庚钢贸有限公司', 'XXSEED000009200011', 0, 1, 'TRADER', 'MILL_REFERRAL', '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9200021, '虚构辛实业有限公司', 'XXSEED000009200021', 1, 1, 'UNDETERMINED', 'SELF_REGISTERED', '2026-01-05 10:00:00.000', '2026-01-05 09:00:00.000', '2026-01-05 10:00:00.000', 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000')
ON DUPLICATE KEY UPDATE
    name = VALUES(name), credit_code = VALUES(credit_code), upstream_identity = VALUES(upstream_identity),
    downstream_identity = VALUES(downstream_identity);

INSERT IGNORE INTO enterprise_downstream_status
    (enterprise_id, status, status_version, status_changed_at, paused_by, exit_requested_at, cooling_off_ends_at,
     created_at, updated_at)
VALUES
    (9200011, 'NORMAL', 2, '2026-01-06 10:00:00.000', NULL, NULL, NULL, '2026-01-05 10:00:00.000', '2026-01-06 10:00:00.000'),
    (9200021, 'NORMAL', 2, '2026-01-06 10:00:00.000', NULL, NULL, NULL, '2026-01-05 10:00:00.000', '2026-01-06 10:00:00.000');

INSERT IGNORE INTO enterprise_status_event
    (enterprise_id, status_version, event_id, transition, from_status, to_status, actor_type, actor_user_id, reason,
     paused_by, cooling_off_ends_at, occurred_at, dispatch_state, dispatch_attempts, claimed_until, dispatched_at)
VALUES
    (9200011, 1, 9400001, 'ADMIT', NULL, 'ONBOARDING', 'SYSTEM', NULL, NULL, NULL, NULL, '2026-01-05 10:00:00.000', 1, 0, NULL, '2026-01-05 10:00:00.000'),
    (9200011, 2, 9400002, 'FIRST_VALID_REPORT', 'ONBOARDING', 'NORMAL', 'SYSTEM', NULL, NULL, NULL, NULL, '2026-01-06 10:00:00.000', 1, 0, NULL, '2026-01-06 10:00:00.000'),
    (9200021, 1, 9400003, 'ADMIT', NULL, 'ONBOARDING', 'SYSTEM', NULL, NULL, NULL, NULL, '2026-01-05 10:00:00.000', 1, 0, NULL, '2026-01-05 10:00:00.000'),
    (9200021, 2, 9400004, 'FIRST_VALID_REPORT', 'ONBOARDING', 'NORMAL', 'SYSTEM', NULL, NULL, NULL, NULL, '2026-01-06 10:00:00.000', 1, 0, NULL, '2026-01-06 10:00:00.000');

INSERT IGNORE INTO buyer
    (buyer_id, buyer_type, name, principal_enterprise_id, status, merged_into_buyer_id, version, created_at, updated_at)
VALUES
    (9300001, 'SINGLE', '虚构甲钢铁有限公司', 9200001, 'ACTIVE', NULL, 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9300002, 'SINGLE', '虚构乙五金制造有限公司', 9200002, 'ACTIVE', NULL, 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9300003, 'SINGLE', '虚构丙建材有限公司', 9200003, 'ACTIVE', NULL, 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9300004, 'SINGLE', '虚构丁机电有限公司', 9200004, 'ACTIVE', NULL, 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9300005, 'SINGLE', '虚构戊化工有限公司', 9200005, 'ACTIVE', NULL, 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000'),
    (9300021, 'SINGLE', '虚构辛实业有限公司', 9200021, 'ACTIVE', NULL, 1, '2026-01-05 10:00:00.000', '2026-01-05 10:00:00.000');
