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

-- 丁、戊、己：已经在板块里的下游企业，各有一条申报核对的结果（核对任务现在还没有启用，结果是直接写的）。
-- 丁：上传了没有申报的“配套辅材”。用来看“提醒企业”
-- 戊：申报的“管材”一直没有数据。用来看“记录说明”
-- 己：和丁一样的不符，但没有画像。只看不操作，用来看“所在地取不到时写‘—’”
INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, enterprise_type, source,
                        joined_at, certified_at, cert_synced_at, profile_version, created_at, updated_at)
VALUES (9676004, 'E2E-T-M1-20-丁钢贸有限公司', '91T000000009676004', 0, 1, 'TRADER', 'SELF_REGISTERED',
        '2026-08-01 09:00:00', '2026-07-15 12:00:00', '2026-08-01 09:00:00', 1, '2026-08-01 09:00:00', '2026-08-01 09:00:00'),
       (9676005, 'E2E-T-M1-20-戊五金有限公司', '91T000000009676005', 0, 1, 'TRADER', 'SELF_REGISTERED',
        '2026-08-02 09:00:00', '2026-07-16 12:00:00', '2026-08-02 09:00:00', 1, '2026-08-02 09:00:00', '2026-08-02 09:00:00'),
       (9676006, 'E2E-T-M1-20-己建材经营部', '91T000000009676006', 0, 1, 'TRADER', 'SELF_REGISTERED',
        '2026-08-03 09:00:00', '2026-07-17 12:00:00', '2026-08-03 09:00:00', 1, '2026-08-03 09:00:00', '2026-08-03 09:00:00');
INSERT INTO listing_declaration_check (enterprise_id, status, version, months, share_percent, declared_codes, no_data_codes, undeclared_codes,
                                       distribution, remind_count, last_reminded_at, last_remind_channel, note, noted_by, noted_at,
                                       checked_at, created_at, updated_at)
VALUES (9676004, 'FOLLOW_UP', 1, 3, 10, 'CONSTRUCTION_STEEL', NULL, 'AUX_MATERIAL',
        'CONSTRUCTION_STEEL=82.0,AUX_MATERIAL=18.0', 0, NULL, NULL, NULL, NULL, NULL,
        '2026-11-30 02:00:00', '2026-11-30 02:00:00', '2026-11-30 02:00:00'),
       (9676005, 'FOLLOW_UP', 1, 3, 10, 'AUX_MATERIAL,PIPE', 'PIPE', NULL,
        'AUX_MATERIAL=100.0', 0, NULL, NULL, NULL, NULL, NULL,
        '2026-11-30 02:00:00', '2026-11-30 02:00:00', '2026-11-30 02:00:00'),
       (9676006, 'FOLLOW_UP', 1, 3, 10, 'CONSTRUCTION_STEEL', NULL, 'AUX_MATERIAL',
        'CONSTRUCTION_STEEL=70.0,AUX_MATERIAL=30.0', 0, NULL, NULL, NULL, NULL, NULL,
        '2026-11-30 02:00:00', '2026-11-30 02:00:00', '2026-11-30 02:00:00');

-- 丁（苏州市）、戊（无锡市）确认过画像，后来自己改成了不上架：核对列表里它们的所在地写得出来。己没有画像，所在地写“—”。
-- 注意，后端现在有一个问题（记在 T-M1-20 的报告里，没有在这条线上改）：DeclarationCheckService.items 在要返回的企业
-- 一家都没有现行的画像时，对着一张不可变的空表按空键取值，报 5001。两种情况会碰到：
--   列表这一页的企业都没有画像；对一家没有画像的企业“提醒企业”“记录说明”（这时状态已经改了，返回的却是 5001）。
-- 所以要操作的丁、戊都配了画像，己只看不操作。
INSERT INTO listing (enterprise_id, status, version, status_changed_at, mode, requested_mode, profile_version, pending_profile_version,
                     latest_profile_version, applied_by, applied_at, review_conclusion, review_note, reviewed_by, reviewed_at,
                     listed_at, delist_reason, delist_note, delisted_at, created_at, updated_at)
VALUES (9676004, 'DELISTED', 3, '2026-09-01 09:00:00', 'NONE', NULL, 1, NULL,
        1, 96760041, '2026-08-05 09:00:00', 'APPROVE', NULL, 9100031, '2026-08-06 09:00:00',
        '2026-08-06 09:00:00', 'ENTERPRISE', NULL, '2026-09-01 09:00:00', '2026-08-05 09:00:00', '2026-09-01 09:00:00'),
       (9676005, 'DELISTED', 3, '2026-09-02 09:00:00', 'NONE', NULL, 1, NULL,
        1, 96760051, '2026-08-05 09:00:00', 'APPROVE', NULL, 9100031, '2026-08-06 09:00:00',
        '2026-08-06 09:00:00', 'ENTERPRISE', NULL, '2026-09-02 09:00:00', '2026-08-05 09:00:00', '2026-09-02 09:00:00');
INSERT INTO listing_profile_version (enterprise_id, version, state, province_code, city_code, category_codes, brand_codes, steel_scale_band,
                                     nonsteel_lower_wan, nonsteel_upper_wan, coverage, provides_price, confirmed_by, confirmed_by_name,
                                     confirmed_at, effective_at, created_at, updated_at)
VALUES (9676004, 1, 'EFFECTIVE', '320000', '320500', 'CONSTRUCTION_STEEL', NULL, NULL,
        NULL, NULL, 'FULL', NULL, 96760041, '虚构联调用户丁',
        '2026-08-05 09:00:00', '2026-08-06 09:00:00', '2026-08-05 09:00:00', '2026-08-06 09:00:00'),
       (9676005, 1, 'EFFECTIVE', '320000', '320200', 'AUX_MATERIAL,PIPE', NULL, NULL,
        NULL, NULL, 'FULL', NULL, 96760051, '虚构联调用户戊',
        '2026-08-05 09:00:00', '2026-08-06 09:00:00', '2026-08-05 09:00:00', '2026-08-06 09:00:00');
