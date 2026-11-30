-- 种子数据：替身种子企业的厂家资格（T-M1-08，OQ-145）。
--
-- 只给测试环境用，不是迁移脚本，生产环境不执行。企业和 10-enterprise.sql 是同一批虚构的企业。
-- 各家的资格走到哪一步，和登录替身（backend/sdp-ports 的 StubSeedAccounts，清单在 deploy/seed-accounts.txt）一致：
--   9200001 虚构甲钢铁：已通过，资格大类是建筑钢材、热轧板卷（有钢材）
--   9200002 虚构乙五金：已通过，资格大类是配套辅材（没有钢材）
--   9200003 虚构丙建材：没有申请过，这里一行都没有
--   9200004 虚构丁机电：提交了申请，待初审
--   9200005 虚构戊化工：初审驳回
--   9200021 虚构辛实业：已通过，资格大类是管材（有钢材）
--
-- 这个脚本是生成的，不要手改：backend/sdp-enterprise 的测试 QualificationSeedScenario 用种子账号把申请、初审、
-- 复核真的走一遍（时钟和标识固定），把写进八张表的行原样导出来；QualificationSeedScriptIT 保证脚本和生成的一致，
-- QualificationSeedScriptTest 保证各家的状态和登录替身一致。要改种子就改那个类，再照测试的提示替换这个文件。
--
-- 用法（库名在命令行里给，脚本里的表名不带库名）：
--   cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/40-mill-qualification.sql'
-- 要在迁移（V130 至 V139 建表）和 10-enterprise.sql 之后执行。
--
-- 可以重复执行：每张表都是已经有行的不动，测试时改过的状态（比如把一家暂停了）不会被冲掉；少了的行补回来。
--
-- 约定：
--   标识从 9410001 起连号（资格、申请、材料、品牌行、审核记录共用一串），在种子数据专用的范围里；
--   提交人是各家的企业管理员种子账号，初审是 op_operator（9100031），复核是 op_super（9100036）；
--   已通过的三家有效期至 2031-12-31，故意给得远，测试环境里不会过一阵自己到期；
--   证明材料只有表里的行，对象存储里没有对应的文件（种子脚本放不了文件），页面上列得出来、打不开；
--   申报的品牌名带“虚构”二字，和 30-mill-brand.sql 里照原型抄的品牌不是一回事，品牌字典里没有它们。

INSERT IGNORE INTO mill_qualification
    (qualification_id, enterprise_id, enterprise_name, status, status_version, has_steel, has_non_steel, valid_from, valid_to, reason_code, status_note, affiliates, current_application_id, reminded_days, revoke_proposed_by, revoke_proposed_name, revoke_proposed_at, revoke_reason_code, revoke_basis, status_changed_at, created_at, updated_at)
VALUES
    (9410006, 9200001, '虚构甲钢铁有限公司', 'APPROVED', 3, 1, 0, '2026-01-08', '2031-12-31', NULL, NULL, NULL, 9410007, NULL, NULL, NULL, NULL, NULL, NULL, '2026-01-08 10:30:00.000', '2026-01-06 09:30:00.000', '2026-01-08 10:30:00.000'),
    (9410016, 9200002, '虚构乙五金制造有限公司', 'APPROVED', 3, 0, 1, '2026-01-08', '2031-12-31', NULL, NULL, NULL, 9410017, NULL, NULL, NULL, NULL, NULL, NULL, '2026-01-08 11:00:00.000', '2026-01-06 10:20:00.000', '2026-01-08 11:00:00.000'),
    (9410026, 9200004, '虚构丁机电有限公司', 'PENDING_FIRST', 1, 0, 0, NULL, NULL, NULL, NULL, NULL, 9410027, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410034, 9200005, '虚构戊化工有限公司', 'REJECTED', 2, 0, 0, NULL, NULL, NULL, '营业执照的经营范围里没有相应产品的生产、制造或加工，不能认定有自己的生产能力', NULL, 9410035, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-12 15:00:00.000', '2026-11-10 09:30:00.000', '2026-11-12 15:00:00.000'),
    (9410043, 9200021, '虚构辛实业有限公司', 'APPROVED', 3, 1, 0, '2026-01-08', '2031-12-31', NULL, NULL, NULL, 9410044, NULL, NULL, NULL, NULL, NULL, NULL, '2026-01-08 11:30:00.000', '2026-01-06 11:20:00.000', '2026-01-08 11:30:00.000');

INSERT IGNORE INTO qualification_application
    (application_id, application_no, qualification_id, enterprise_id, enterprise_name, type, status, status_version, has_steel, has_non_steel, submit_seq, submitted_by, submitted_by_name, first_submitted_at, submitted_at, affiliates, first_reviewer_id, first_reviewer_name, first_reviewed_at, second_reviewer_id, second_reviewer_name, second_reviewed_at, review_note, review_checks, registered_affiliates, granted_valid_to, decided_at, created_at, updated_at)
VALUES
    (9410007, 'QA-20260106-410007', 9410006, 9200001, '虚构甲钢铁有限公司', 'FIRST', 'APPROVED', 3, 1, 0, 1, 9100001, '虚构用户01', '2026-01-06 09:30:00.000', '2026-01-06 09:30:00.000', NULL, 9100031, '虚构用户31', '2026-01-07 14:00:00.000', 9100036, '虚构用户36', '2026-01-08 10:30:00.000', '复核无异议', 'CAPACITY=1,IN_SCOPE=1,BRAND_OWNED=1,AFFILIATES_CHECKED=1', NULL, '2031-12-31', '2026-01-08 10:30:00.000', '2026-01-06 09:30:00.000', '2026-01-08 10:30:00.000'),
    (9410017, 'QA-20260106-410017', 9410016, 9200002, '虚构乙五金制造有限公司', 'FIRST', 'APPROVED', 3, 0, 1, 1, 9100006, '虚构用户06', '2026-01-06 10:20:00.000', '2026-01-06 10:20:00.000', NULL, 9100031, '虚构用户31', '2026-01-07 15:00:00.000', 9100036, '虚构用户36', '2026-01-08 11:00:00.000', '复核无异议', 'CAPACITY=1,IN_SCOPE=1,BRAND_OWNED=1,AFFILIATES_CHECKED=1', NULL, '2031-12-31', '2026-01-08 11:00:00.000', '2026-01-06 10:20:00.000', '2026-01-08 11:00:00.000'),
    (9410027, 'QA-20261125-410027', 9410026, 9200004, '虚构丁机电有限公司', 'FIRST', 'PENDING_FIRST', 1, 0, 1, 1, 9100008, '虚构用户08', '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410035, 'QA-20261110-410035', 9410034, 9200005, '虚构戊化工有限公司', 'FIRST', 'REJECTED', 2, 0, 1, 1, 9100009, '虚构用户09', '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000', NULL, 9100031, '虚构用户31', '2026-11-12 15:00:00.000', NULL, NULL, NULL, '营业执照的经营范围里没有相应产品的生产、制造或加工，不能认定有自己的生产能力', NULL, NULL, NULL, '2026-11-12 15:00:00.000', '2026-11-10 09:30:00.000', '2026-11-12 15:00:00.000'),
    (9410044, 'QA-20260106-410044', 9410043, 9200021, '虚构辛实业有限公司', 'FIRST', 'APPROVED', 3, 1, 0, 1, 9100021, '虚构用户21', '2026-01-06 11:20:00.000', '2026-01-06 11:20:00.000', NULL, 9100031, '虚构用户31', '2026-01-07 16:00:00.000', 9100036, '虚构用户36', '2026-01-08 11:30:00.000', '复核无异议', 'CAPACITY=1,IN_SCOPE=1,BRAND_OWNED=1,AFFILIATES_CHECKED=1', NULL, '2031-12-31', '2026-01-08 11:30:00.000', '2026-01-06 11:20:00.000', '2026-01-08 11:30:00.000');

INSERT IGNORE INTO qualification_application_category
    (application_id, submit_seq, category_code, steel, declared_product_ids, decision, verified_product_ids, created_at, updated_at)
VALUES
    (9410007, 1, 'CONSTRUCTION_STEEL', 1, '700101,700102,700103', 'REGISTER', '700101,700102,700103', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410007, 1, 'HOT_ROLLED_COIL', 1, '700201', 'REGISTER', '700201', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410017, 1, 'AUX_MATERIAL', 0, '700901,700902', 'REGISTER', '700901,700902', '2026-01-06 10:20:00.000', '2026-01-07 15:00:00.000'),
    (9410027, 1, 'AUX_MATERIAL', 0, '700902', NULL, NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410035, 1, 'AUX_MATERIAL', 0, '700901', NULL, NULL, '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000'),
    (9410044, 1, 'PIPE', 1, '700501,700502', 'REGISTER', '700501,700502', '2026-01-06 11:20:00.000', '2026-01-07 16:00:00.000');

INSERT IGNORE INTO qualification_application_brand
    (brand_id, application_id, submit_seq, enterprise_id, brand_name, name_key, category_codes, proof_type, aliases, link_decision, registered, created_at, updated_at)
VALUES
    (9410008, 9410007, 1, 9200001, '虚构甲钢', '虚构甲钢', 'CONSTRUCTION_STEEL,HOT_ROLLED_COIL', 'TRADEMARK_CERTIFICATE', NULL, 1, 1, '2026-01-06 09:30:00.000', '2026-01-08 10:30:00.000'),
    (9410018, 9410017, 1, 9200002, '虚构乙五金', '虚构乙五金', 'AUX_MATERIAL', 'TRADEMARK_CERTIFICATE', NULL, 1, 1, '2026-01-06 10:20:00.000', '2026-01-08 11:00:00.000'),
    (9410028, 9410027, 1, 9200004, '虚构丁机电', '虚构丁机电', 'AUX_MATERIAL', 'TRADEMARK_CERTIFICATE', NULL, NULL, 0, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410036, 9410035, 1, 9200005, '虚构戊化工', '虚构戊化工', 'AUX_MATERIAL', 'TRADEMARK_CERTIFICATE', NULL, NULL, 0, '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000'),
    (9410045, 9410044, 1, 9200021, '虚构辛实业', '虚构辛实业', 'PIPE', 'TRADEMARK_CERTIFICATE', NULL, 1, 1, '2026-01-06 11:20:00.000', '2026-01-08 11:30:00.000');

INSERT IGNORE INTO qualification_material
    (material_id, enterprise_id, file_name, content_type, size_bytes, sha256, object_key, uploaded_by, uploaded_by_name, created_at)
VALUES
    (9410001, 9200001, '营业执照.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200001/9410001', 9100001, '虚构用户01', '2026-01-06 09:20:00.000'),
    (9410002, 9200001, '排污许可证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200001/9410002', 9100001, '虚构用户01', '2026-01-06 09:20:00.000'),
    (9410003, 9200001, '商标注册证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200001/9410003', 9100001, '虚构用户01', '2026-01-06 09:20:00.000'),
    (9410004, 9200001, '产品质量证明书-建筑钢材.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200001/9410004', 9100001, '虚构用户01', '2026-01-06 09:20:00.000'),
    (9410005, 9200001, '产品质量证明书-热轧板卷.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200001/9410005', 9100001, '虚构用户01', '2026-01-06 09:20:00.000'),
    (9410012, 9200002, '营业执照.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200002/9410012', 9100006, '虚构用户06', '2026-01-06 10:10:00.000'),
    (9410013, 9200002, '排污许可证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200002/9410013', 9100006, '虚构用户06', '2026-01-06 10:10:00.000'),
    (9410014, 9200002, '商标注册证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200002/9410014', 9100006, '虚构用户06', '2026-01-06 10:10:00.000'),
    (9410015, 9200002, '产品检验报告-配套辅材.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200002/9410015', 9100006, '虚构用户06', '2026-01-06 10:10:00.000'),
    (9410022, 9200004, '营业执照.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200004/9410022', 9100008, '虚构用户08', '2026-11-25 14:00:00.000'),
    (9410023, 9200004, '排污许可证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200004/9410023', 9100008, '虚构用户08', '2026-11-25 14:00:00.000'),
    (9410024, 9200004, '商标注册证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200004/9410024', 9100008, '虚构用户08', '2026-11-25 14:00:00.000'),
    (9410025, 9200004, '产品检验报告-配套辅材.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200004/9410025', 9100008, '虚构用户08', '2026-11-25 14:00:00.000'),
    (9410030, 9200005, '营业执照.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200005/9410030', 9100009, '虚构用户09', '2026-11-10 09:20:00.000'),
    (9410031, 9200005, '排污许可证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200005/9410031', 9100009, '虚构用户09', '2026-11-10 09:20:00.000'),
    (9410032, 9200005, '商标注册证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200005/9410032', 9100009, '虚构用户09', '2026-11-10 09:20:00.000'),
    (9410033, 9200005, '产品检验报告-配套辅材.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200005/9410033', 9100009, '虚构用户09', '2026-11-10 09:20:00.000'),
    (9410039, 9200021, '营业执照.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200021/9410039', 9100021, '虚构用户21', '2026-01-06 11:10:00.000'),
    (9410040, 9200021, '排污许可证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200021/9410040', 9100021, '虚构用户21', '2026-01-06 11:10:00.000'),
    (9410041, 9200021, '商标注册证.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200021/9410041', 9100021, '虚构用户21', '2026-01-06 11:10:00.000'),
    (9410042, 9200021, '产品质量证明书-管材.pdf', 'application/pdf', 69, '69ff68a3957aaae3de7724f335ae036fd967910c66e5bfef7999f9d3a89d1351', 'qualification/9200021/9410042', 9100021, '虚构用户21', '2026-01-06 11:10:00.000');

INSERT IGNORE INTO qualification_application_material
    (application_id, submit_seq, material_id, item_id, category_code, verdict, created_at, updated_at)
VALUES
    (9410007, 1, 9410001, 1, NULL, 'MATCHED', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410007, 1, 9410002, 2, NULL, 'MATCHED', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410007, 1, 9410003, 5, NULL, 'MATCHED', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410007, 1, 9410004, 7, 'CONSTRUCTION_STEEL', 'MATCHED', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410007, 1, 9410005, 7, 'HOT_ROLLED_COIL', 'MATCHED', '2026-01-06 09:30:00.000', '2026-01-07 14:00:00.000'),
    (9410017, 1, 9410012, 1, NULL, 'MATCHED', '2026-01-06 10:20:00.000', '2026-01-07 15:00:00.000'),
    (9410017, 1, 9410013, 2, NULL, 'MATCHED', '2026-01-06 10:20:00.000', '2026-01-07 15:00:00.000'),
    (9410017, 1, 9410014, 5, NULL, 'MATCHED', '2026-01-06 10:20:00.000', '2026-01-07 15:00:00.000'),
    (9410017, 1, 9410015, 8, 'AUX_MATERIAL', 'MATCHED', '2026-01-06 10:20:00.000', '2026-01-07 15:00:00.000'),
    (9410027, 1, 9410022, 1, NULL, NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410027, 1, 9410023, 2, NULL, NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410027, 1, 9410024, 5, NULL, NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410027, 1, 9410025, 8, 'AUX_MATERIAL', NULL, '2026-11-25 14:10:00.000', '2026-11-25 14:10:00.000'),
    (9410035, 1, 9410030, 1, NULL, NULL, '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000'),
    (9410035, 1, 9410031, 2, NULL, NULL, '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000'),
    (9410035, 1, 9410032, 5, NULL, NULL, '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000'),
    (9410035, 1, 9410033, 8, 'AUX_MATERIAL', NULL, '2026-11-10 09:30:00.000', '2026-11-10 09:30:00.000'),
    (9410044, 1, 9410039, 1, NULL, 'MATCHED', '2026-01-06 11:20:00.000', '2026-01-07 16:00:00.000'),
    (9410044, 1, 9410040, 2, NULL, 'MATCHED', '2026-01-06 11:20:00.000', '2026-01-07 16:00:00.000'),
    (9410044, 1, 9410041, 5, NULL, 'MATCHED', '2026-01-06 11:20:00.000', '2026-01-07 16:00:00.000'),
    (9410044, 1, 9410042, 7, 'PIPE', 'MATCHED', '2026-01-06 11:20:00.000', '2026-01-07 16:00:00.000');

INSERT IGNORE INTO qualification_category
    (qualification_id, category_code, enterprise_id, steel, product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at)
VALUES
    (9410006, 'CONSTRUCTION_STEEL', 9200001, 1, '700101,700102,700103', 'ACTIVE', '2026-01-08', '2031-12-31', 9410007, '2026-01-08 10:30:00.000', '2026-01-08 10:30:00.000'),
    (9410006, 'HOT_ROLLED_COIL', 9200001, 1, '700201', 'ACTIVE', '2026-01-08', '2031-12-31', 9410007, '2026-01-08 10:30:00.000', '2026-01-08 10:30:00.000'),
    (9410016, 'AUX_MATERIAL', 9200002, 0, '700901,700902', 'ACTIVE', '2026-01-08', '2031-12-31', 9410017, '2026-01-08 11:00:00.000', '2026-01-08 11:00:00.000'),
    (9410043, 'PIPE', 9200021, 1, '700501,700502', 'ACTIVE', '2026-01-08', '2031-12-31', 9410044, '2026-01-08 11:30:00.000', '2026-01-08 11:30:00.000');

INSERT IGNORE INTO qualification_review
    (record_id, qualification_id, application_id, enterprise_id, enterprise_name, step, renewal, result, from_status, to_status, actor, operator_id, operator_name, reason_code, basis, created_at)
VALUES
    (9410009, 9410006, 9410007, 9200001, '虚构甲钢铁有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 9100001, '虚构用户01', NULL, NULL, '2026-01-06 09:30:00.000'),
    (9410010, 9410006, 9410007, 9200001, '虚构甲钢铁有限公司', 'FIRST_REVIEW', 0, 'PASS', 'PENDING_FIRST', 'PENDING_SECOND', 'OPERATOR', 9100031, '虚构用户31', NULL, '材料齐全，自产品类与申报一致，品牌的商标注册人是本企业', '2026-01-07 14:00:00.000'),
    (9410011, 9410006, 9410007, 9200001, '虚构甲钢铁有限公司', 'SECOND_REVIEW', 0, 'PASS', 'PENDING_SECOND', 'APPROVED', 'OPERATOR', 9100036, '虚构用户36', NULL, '复核无异议', '2026-01-08 10:30:00.000'),
    (9410019, 9410016, 9410017, 9200002, '虚构乙五金制造有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 9100006, '虚构用户06', NULL, NULL, '2026-01-06 10:20:00.000'),
    (9410020, 9410016, 9410017, 9200002, '虚构乙五金制造有限公司', 'FIRST_REVIEW', 0, 'PASS', 'PENDING_FIRST', 'PENDING_SECOND', 'OPERATOR', 9100031, '虚构用户31', NULL, '材料齐全，自产品类与申报一致，品牌的商标注册人是本企业', '2026-01-07 15:00:00.000'),
    (9410021, 9410016, 9410017, 9200002, '虚构乙五金制造有限公司', 'SECOND_REVIEW', 0, 'PASS', 'PENDING_SECOND', 'APPROVED', 'OPERATOR', 9100036, '虚构用户36', NULL, '复核无异议', '2026-01-08 11:00:00.000'),
    (9410029, 9410026, 9410027, 9200004, '虚构丁机电有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 9100008, '虚构用户08', NULL, NULL, '2026-11-25 14:10:00.000'),
    (9410037, 9410034, 9410035, 9200005, '虚构戊化工有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 9100009, '虚构用户09', NULL, NULL, '2026-11-10 09:30:00.000'),
    (9410038, 9410034, 9410035, 9200005, '虚构戊化工有限公司', 'FIRST_REVIEW', 0, 'REJECT', 'PENDING_FIRST', 'REJECTED', 'OPERATOR', 9100031, '虚构用户31', NULL, '营业执照的经营范围里没有相应产品的生产、制造或加工，不能认定有自己的生产能力', '2026-11-12 15:00:00.000'),
    (9410046, 9410043, 9410044, 9200021, '虚构辛实业有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 9100021, '虚构用户21', NULL, NULL, '2026-01-06 11:20:00.000'),
    (9410047, 9410043, 9410044, 9200021, '虚构辛实业有限公司', 'FIRST_REVIEW', 0, 'PASS', 'PENDING_FIRST', 'PENDING_SECOND', 'OPERATOR', 9100031, '虚构用户31', NULL, '材料齐全，自产品类与申报一致，品牌的商标注册人是本企业', '2026-01-07 16:00:00.000'),
    (9410048, 9410043, 9410044, 9200021, '虚构辛实业有限公司', 'SECOND_REVIEW', 0, 'PASS', 'PENDING_SECOND', 'APPROVED', 'OPERATOR', 9100036, '虚构用户36', NULL, '复核无异议', '2026-01-08 11:30:00.000');
