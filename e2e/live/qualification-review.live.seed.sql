-- PG-O03 厂家资格审核联调（qualification-review.live.spec.ts）用的预置数据。先执行 qualification-review.live.clean.sql
-- 再执行这一份（qualification-review.live.sh seed 会按这个顺序做）。企业和人都是虚构的，名称以 E2E-T-M1-17- 开头，
-- 企业标识在 7E 线专用的 9675000 至 9679999 里，资格、申请、材料、品牌行、审核记录的标识也在这一段里。
-- 后端没有替别的企业提交资格申请的接口（申请要企业管理员自己提交，登录替身里没有这三家企业），所以直接写表；
-- 行的写法照 deploy/seed/tidb/40-mill-qualification.sql（那一份是后端用种子账号真的走一遍导出来的）。
-- 种子数据（9200001 等五家）一行都不动。

-- 甲：首次申请，待初审，申报配套辅材。用来走初审通过、自己复核被拒、另一人退回初审、驳回
-- 乙：首次申请，待初审，申报配套辅材。用来走“要求补充”
-- 丙：资格有效（管材），2026-12-20 到期。用来走发起到期复核、暂停、提出撤销、另一人不同意、恢复
INSERT INTO mill_qualification
    (qualification_id, enterprise_id, enterprise_name, status, status_version, has_steel, has_non_steel, valid_from, valid_to, reason_code, status_note, affiliates, current_application_id, reminded_days, revoke_proposed_by, revoke_proposed_name, revoke_proposed_at, revoke_reason_code, revoke_basis, status_changed_at, created_at, updated_at)
VALUES
    (9675101, 9675001, 'E2E-T-M1-17-甲五金制造有限公司', 'PENDING_FIRST', 1, 0, 0, NULL, NULL, NULL, NULL, NULL, 9675111, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675102, 9675002, 'E2E-T-M1-17-乙五金制造有限公司', 'PENDING_FIRST', 1, 0, 0, NULL, NULL, NULL, NULL, NULL, 9675112, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675103, 9675003, 'E2E-T-M1-17-丙钢管有限公司', 'APPROVED', 3, 1, 0, '2025-12-21', '2026-12-20', NULL, NULL, NULL, 9675113, NULL, NULL, NULL, NULL, NULL, NULL, '2025-12-21 10:30:00.000', '2025-12-19 09:30:00.000', '2025-12-21 10:30:00.000');

INSERT INTO qualification_application
    (application_id, application_no, qualification_id, enterprise_id, enterprise_name, type, status, status_version, has_steel, has_non_steel, submit_seq, submitted_by, submitted_by_name, first_submitted_at, submitted_at, affiliates, first_reviewer_id, first_reviewer_name, first_reviewed_at, second_reviewer_id, second_reviewer_name, second_reviewed_at, review_note, review_checks, registered_affiliates, granted_valid_to, decided_at, created_at, updated_at)
VALUES
    (9675111, 'QA-20261130-675111', 9675101, 9675001, 'E2E-T-M1-17-甲五金制造有限公司', 'FIRST', 'PENDING_FIRST', 1, 0, 1, 1, 96750011, '虚构联调用户甲', '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675112, 'QA-20261130-675112', 9675102, 9675002, 'E2E-T-M1-17-乙五金制造有限公司', 'FIRST', 'PENDING_FIRST', 1, 0, 1, 1, 96750021, '虚构联调用户乙', '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000', NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675113, 'QA-20251219-675113', 9675103, 9675003, 'E2E-T-M1-17-丙钢管有限公司', 'FIRST', 'APPROVED', 3, 1, 0, 1, 96750031, '虚构联调用户丙', '2025-12-19 09:30:00.000', '2025-12-19 09:30:00.000', NULL, 9100031, '虚构用户31', '2025-12-20 14:00:00.000', 9100036, '虚构用户36', '2025-12-21 10:30:00.000', '复核无异议', 'CAPACITY=1,IN_SCOPE=1,BRAND_OWNED=1,AFFILIATES_CHECKED=1', NULL, '2026-12-20', '2025-12-21 10:30:00.000', '2025-12-19 09:30:00.000', '2025-12-21 10:30:00.000');

INSERT INTO qualification_application_category
    (application_id, submit_seq, category_code, steel, declared_product_ids, decision, verified_product_ids, created_at, updated_at)
VALUES
    (9675111, 1, 'AUX_MATERIAL', 0, '700902', NULL, NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675112, 1, 'AUX_MATERIAL', 0, '700901', NULL, NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675113, 1, 'PIPE', 1, '700501,700502', 'REGISTER', '700501,700502', '2025-12-19 09:30:00.000', '2025-12-20 14:00:00.000');

INSERT INTO qualification_application_brand
    (brand_id, application_id, submit_seq, enterprise_id, brand_name, name_key, category_codes, proof_type, aliases, link_decision, registered, created_at, updated_at)
VALUES
    (9675301, 9675111, 1, 9675001, 'E2E-T-M1-17-甲牌', 'e2e-t-m1-17-甲牌', 'AUX_MATERIAL', 'TRADEMARK_CERTIFICATE', NULL, NULL, 0, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675302, 9675112, 1, 9675002, 'E2E-T-M1-17-乙牌', 'e2e-t-m1-17-乙牌', 'AUX_MATERIAL', 'TRADEMARK_CERTIFICATE', NULL, NULL, 0, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675303, 9675113, 1, 9675003, 'E2E-T-M1-17-丙牌', 'e2e-t-m1-17-丙牌', 'PIPE', 'TRADEMARK_CERTIFICATE', NULL, 1, 1, '2025-12-19 09:30:00.000', '2025-12-21 10:30:00.000');

-- 证明材料在对象存储里要有对应的文件，后端才给下载地址：占位文件由 qualification-review.live.sh objects 写到对象存储替身的目录里
INSERT INTO qualification_material
    (material_id, enterprise_id, file_name, content_type, size_bytes, sha256, object_key, uploaded_by, uploaded_by_name, created_at)
VALUES
    (9675201, 9675001, '营业执照.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675001/9675201', 96750011, '虚构联调用户甲', '2026-11-30 09:20:00.000'),
    (9675202, 9675001, '排污许可证.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675001/9675202', 96750011, '虚构联调用户甲', '2026-11-30 09:20:00.000'),
    (9675203, 9675001, '商标注册证.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675001/9675203', 96750011, '虚构联调用户甲', '2026-11-30 09:20:00.000'),
    (9675204, 9675001, '产品检验报告-配套辅材.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675001/9675204', 96750011, '虚构联调用户甲', '2026-11-30 09:20:00.000'),
    (9675205, 9675002, '营业执照.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675002/9675205', 96750021, '虚构联调用户乙', '2026-11-30 10:20:00.000'),
    (9675206, 9675002, '排污许可证.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675002/9675206', 96750021, '虚构联调用户乙', '2026-11-30 10:20:00.000'),
    (9675207, 9675002, '商标注册证.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675002/9675207', 96750021, '虚构联调用户乙', '2026-11-30 10:20:00.000'),
    (9675208, 9675002, '产品检验报告-配套辅材.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675002/9675208', 96750021, '虚构联调用户乙', '2026-11-30 10:20:00.000'),
    (9675209, 9675003, '营业执照.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675003/9675209', 96750031, '虚构联调用户丙', '2025-12-19 09:20:00.000'),
    (9675210, 9675003, '排污许可证.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675003/9675210', 96750031, '虚构联调用户丙', '2025-12-19 09:20:00.000'),
    (9675211, 9675003, '商标注册证.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675003/9675211', 96750031, '虚构联调用户丙', '2025-12-19 09:20:00.000'),
    (9675212, 9675003, '产品质量证明书-管材.pdf', 'application/pdf', 75, '00f79731c1ed4c3c1ebb7ec82f3758152129a8dc80c0d904a11ced6a6a01d428', 'qualification/9675003/9675212', 96750031, '虚构联调用户丙', '2025-12-19 09:20:00.000');

INSERT INTO qualification_application_material
    (application_id, submit_seq, material_id, item_id, category_code, verdict, created_at, updated_at)
VALUES
    (9675111, 1, 9675201, 1, NULL, NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675111, 1, 9675202, 2, NULL, NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675111, 1, 9675203, 5, NULL, NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675111, 1, 9675204, 8, 'AUX_MATERIAL', NULL, '2026-11-30 09:30:00.000', '2026-11-30 09:30:00.000'),
    (9675112, 1, 9675205, 1, NULL, NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675112, 1, 9675206, 2, NULL, NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675112, 1, 9675207, 5, NULL, NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675112, 1, 9675208, 8, 'AUX_MATERIAL', NULL, '2026-11-30 10:30:00.000', '2026-11-30 10:30:00.000'),
    (9675113, 1, 9675209, 1, NULL, 'MATCHED', '2025-12-19 09:30:00.000', '2025-12-20 14:00:00.000'),
    (9675113, 1, 9675210, 2, NULL, 'MATCHED', '2025-12-19 09:30:00.000', '2025-12-20 14:00:00.000'),
    (9675113, 1, 9675211, 5, NULL, 'MATCHED', '2025-12-19 09:30:00.000', '2025-12-20 14:00:00.000'),
    (9675113, 1, 9675212, 7, 'PIPE', 'MATCHED', '2025-12-19 09:30:00.000', '2025-12-20 14:00:00.000');

INSERT INTO qualification_category
    (qualification_id, category_code, enterprise_id, steel, product_ids, status, valid_from, valid_to, source_application_id, created_at, updated_at)
VALUES
    (9675103, 'PIPE', 9675003, 1, '700501,700502', 'ACTIVE', '2025-12-21', '2026-12-20', 9675113, '2025-12-21 10:30:00.000', '2025-12-21 10:30:00.000');

INSERT INTO qualification_review
    (record_id, qualification_id, application_id, enterprise_id, enterprise_name, step, renewal, result, from_status, to_status, actor, operator_id, operator_name, reason_code, basis, created_at)
VALUES
    (9675401, 9675101, 9675111, 9675001, 'E2E-T-M1-17-甲五金制造有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 96750011, '虚构联调用户甲', NULL, NULL, '2026-11-30 09:30:00.000'),
    (9675402, 9675102, 9675112, 9675002, 'E2E-T-M1-17-乙五金制造有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 96750021, '虚构联调用户乙', NULL, NULL, '2026-11-30 10:30:00.000'),
    (9675403, 9675103, 9675113, 9675003, 'E2E-T-M1-17-丙钢管有限公司', 'SUBMIT', 0, NULL, NULL, 'PENDING_FIRST', 'ENTERPRISE_ADMIN', 96750031, '虚构联调用户丙', NULL, NULL, '2025-12-19 09:30:00.000'),
    (9675404, 9675103, 9675113, 9675003, 'E2E-T-M1-17-丙钢管有限公司', 'FIRST_REVIEW', 0, 'PASS', 'PENDING_FIRST', 'PENDING_SECOND', 'OPERATOR', 9100031, '虚构用户31', NULL, '联调预置：材料齐全', '2025-12-20 14:00:00.000'),
    (9675405, 9675103, 9675113, 9675003, 'E2E-T-M1-17-丙钢管有限公司', 'SECOND_REVIEW', 0, 'PASS', 'PENDING_SECOND', 'APPROVED', 'OPERATOR', 9100036, '虚构用户36', NULL, '联调预置：复核无异议', '2025-12-21 10:30:00.000');
