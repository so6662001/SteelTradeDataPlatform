-- PG-O05 非钢材下游准入与申报核对联调（ns-downstream.live.spec.ts）用的预置数据。先执行 ns-downstream.live.clean.sql
-- 再执行这一份（ns-downstream.live.sh seed 会按这个顺序做）。企业和人都是虚构的，名称以 E2E-T-M1-20- 开头，
-- 企业标识在 7I 线专用的 9675000 至 9679999 里（用 9676001 起，和“厂家资格审核”联调用的 9675001 至 9675003 错开）。
-- 后端没有“替企业提交一份准入申请”“写一条核对结果”的运营接口，所以直接写表。
-- 大类只用业务库里现有的、在受理范围内的（建筑钢材、管材、配套辅材）：现在没有不在受理范围内的大类，
-- “全部不在受理范围内 → 登记意向”这条路在真实环境里走不到，这里不造。

-- 甲：贸易企业，钢材和非钢材都经营，认证通过，协议没有确认。用来看“只能退回补充”和退回以后的样子
INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, status_version, business_form, non_steel_only,
                                  region_code, steel_scale_tier, non_steel_scale_tier, source, certified_at_submit, submit_seq,
                                  submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at)
VALUES (9676001, 9676001, 'E2E-T-M1-20-甲建材有限公司', 'PENDING', 1, 'TRADER', 0,
        '320500', NULL, NULL, 'SELF_REGISTERED', 1, 1,
        96760011, '虚构联调用户甲', '2026-11-28 09:30:00', '2026-11-28 09:30:00', '2026-11-28 09:30:00', '2026-11-28 09:30:00');
INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, created_at)
VALUES (9676001, 1, 'CONSTRUCTION_STEEL', 1, '2026-11-28 09:30:00'),
       (9676001, 1, 'AUX_MATERIAL', 0, '2026-11-28 09:30:00');

-- 乙：贸易企业，只经营非钢材。只看，不动
INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, status_version, business_form, non_steel_only,
                                  region_code, steel_scale_tier, non_steel_scale_tier, source, certified_at_submit, submit_seq,
                                  submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at)
VALUES (9676002, 9676002, 'E2E-T-M1-20-乙辅材经营部', 'PENDING', 1, 'TRADER', 1,
        NULL, NULL, NULL, 'MILL_REFERRAL', 0, 1,
        96760021, '虚构联调用户乙', '2026-11-27 09:30:00', '2026-11-27 09:30:00', '2026-11-27 09:30:00', '2026-11-27 09:30:00');
INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, created_at)
VALUES (9676002, 1, 'AUX_MATERIAL', 1, '2026-11-27 09:30:00');

-- 丙：加工企业。用来看“暂缓”，和暂缓以后“放回待审核”被后端拒绝（这类企业还没有纳入）
INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, status_version, business_form, non_steel_only,
                                  region_code, steel_scale_tier, non_steel_scale_tier, source, certified_at_submit, submit_seq,
                                  submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at)
VALUES (9676003, 9676003, 'E2E-T-M1-20-丙金属加工厂', 'PENDING', 1, 'PROCESSOR', 0,
        '320500', NULL, NULL, 'SELF_REGISTERED', 1, 1,
        96760031, '虚构联调用户丙', '2026-11-26 09:30:00', '2026-11-26 09:30:00', '2026-11-26 09:30:00', '2026-11-26 09:30:00');
INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, created_at)
VALUES (9676003, 1, 'PIPE', 1, '2026-11-26 09:30:00'),
       (9676003, 1, 'AUX_MATERIAL', 0, '2026-11-26 09:30:00');

-- 丁、戊：已经在板块里的下游企业，各有一条申报核对的结果（核对任务现在还没有启用，结果是直接写的）。
-- 丁：上传了没有申报的“配套辅材”。用来看“提醒企业”
-- 戊：申报的“管材”一直没有数据。用来看“记录说明”
INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, enterprise_type, source,
                        joined_at, certified_at, cert_synced_at, profile_version, created_at, updated_at)
VALUES (9676004, 'E2E-T-M1-20-丁钢贸有限公司', '91T000000009676004', 0, 1, 'TRADER', 'SELF_REGISTERED',
        '2026-08-01 09:00:00', '2026-07-15 12:00:00', '2026-08-01 09:00:00', 1, '2026-08-01 09:00:00', '2026-08-01 09:00:00'),
       (9676005, 'E2E-T-M1-20-戊五金有限公司', '91T000000009676005', 0, 1, 'TRADER', 'SELF_REGISTERED',
        '2026-08-02 09:00:00', '2026-07-16 12:00:00', '2026-08-02 09:00:00', 1, '2026-08-02 09:00:00', '2026-08-02 09:00:00');
INSERT INTO listing_declaration_check (enterprise_id, status, version, months, share_percent, declared_codes, no_data_codes, undeclared_codes,
                                       distribution, remind_count, last_reminded_at, last_remind_channel, note, noted_by, noted_at,
                                       checked_at, created_at, updated_at)
VALUES (9676004, 'FOLLOW_UP', 1, 3, 10, 'CONSTRUCTION_STEEL', NULL, 'AUX_MATERIAL',
        'CONSTRUCTION_STEEL=82.0,AUX_MATERIAL=18.0', 0, NULL, NULL, NULL, NULL, NULL,
        '2026-11-30 02:00:00', '2026-11-30 02:00:00', '2026-11-30 02:00:00'),
       (9676005, 'FOLLOW_UP', 1, 3, 10, 'AUX_MATERIAL,PIPE', 'PIPE', NULL,
        'AUX_MATERIAL=100.0', 0, NULL, NULL, NULL, NULL, NULL,
        '2026-11-30 02:00:00', '2026-11-30 02:00:00', '2026-11-30 02:00:00');
