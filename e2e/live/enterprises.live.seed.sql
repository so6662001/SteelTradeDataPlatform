-- PG-O02 企业管理联调（enterprises.live.spec.ts）用的预置数据。先执行 enterprises.live.clean.sql 再执行这一份
-- （enterprises.live.sh seed 会按这个顺序做）。企业和人都是虚构的，名称以 E2E-T-M1-19- 开头，
-- 企业标识在 R 线专用的 9596000 至 9599999 里。后端没有“新建一家企业”的接口，所以直接写表。

-- 甲：下游，正常。用来看详情、调限流配额、登记和解除关联关系
INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, enterprise_type, source,
                        joined_at, certified_at, cert_synced_at, profile_version, created_at, updated_at)
VALUES (9596001, 'E2E-T-M1-19-甲钢贸有限公司', '91T000000009596001', 0, 1, 'TRADER', 'SELF_REGISTERED',
        '2026-10-01 09:00:00', '2026-09-15 12:00:00', '2026-10-01 09:00:00', 1, '2026-10-01 09:00:00', '2026-10-01 09:00:00');
INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, status_changed_at, paused_by,
                                          exit_requested_at, cooling_off_ends_at, created_at, updated_at)
VALUES (9596001, 'NORMAL', 2, '2026-10-08 10:00:00', NULL, NULL, NULL, '2026-10-01 09:00:00', '2026-10-08 10:00:00');
INSERT INTO enterprise_status_event (enterprise_id, status_version, event_id, transition, from_status, to_status, actor_type,
                                     actor_user_id, reason, occurred_at, dispatch_state, dispatch_attempts, dispatched_at)
VALUES (9596001, 1, 9596001001, 'ADMIT', NULL, 'ONBOARDING', 'OPERATOR', 9100031, NULL, '2026-10-01 09:00:00', 1, 1, '2026-10-01 09:00:01'),
       (9596001, 2, 9596001002, 'FIRST_VALID_REPORT', 'ONBOARDING', 'NORMAL', 'SYSTEM', NULL, NULL, '2026-10-08 10:00:00', 1, 1, '2026-10-08 10:00:01');

-- 乙：下游，运营暂停的。用来看“恢复为正常”
INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, enterprise_type, source,
                        joined_at, certified_at, cert_synced_at, profile_version, created_at, updated_at)
VALUES (9596002, 'E2E-T-M1-19-乙钢贸有限公司', '91T000000009596002', 0, 1, 'TRADER', 'MILL_REFERRAL',
        '2026-10-02 09:00:00', '2026-09-16 12:00:00', '2026-10-02 09:00:00', 1, '2026-10-02 09:00:00', '2026-10-02 09:00:00');
INSERT INTO enterprise_downstream_status (enterprise_id, status, status_version, status_changed_at, paused_by,
                                          exit_requested_at, cooling_off_ends_at, created_at, updated_at)
VALUES (9596002, 'PAUSED', 3, '2026-11-20 10:00:00', 'OPERATOR', NULL, NULL, '2026-10-02 09:00:00', '2026-11-20 10:00:00');
INSERT INTO enterprise_status_event (enterprise_id, status_version, event_id, transition, from_status, to_status, actor_type,
                                     actor_user_id, reason, paused_by, occurred_at, dispatch_state, dispatch_attempts, dispatched_at)
VALUES (9596002, 1, 9596002001, 'ADMIT', NULL, 'ONBOARDING', 'OPERATOR', 9100031, NULL, NULL, '2026-10-02 09:00:00', 1, 1, '2026-10-02 09:00:01'),
       (9596002, 2, 9596002002, 'FIRST_VALID_REPORT', 'ONBOARDING', 'NORMAL', 'SYSTEM', NULL, NULL, NULL, '2026-10-09 10:00:00', 1, 1, '2026-10-09 10:00:01'),
       (9596002, 3, 9596002003, 'PAUSE', 'NORMAL', 'PAUSED', 'OPERATOR', 9100036, '联调预置：运营暂停', 'OPERATOR', '2026-11-20 10:00:00', 1, 1, '2026-11-20 10:00:01');

-- 丙：上游生产厂家，自己是一个购买主体。用来看上游企业列表和关联关系
INSERT INTO enterprise (enterprise_id, name, credit_code, upstream_identity, downstream_identity, enterprise_type, source,
                        joined_at, certified_at, cert_synced_at, profile_version, created_at, updated_at)
VALUES (9596003, 'E2E-T-M1-19-丙钢铁有限公司', '91T000000009596003', 1, 0, 'MANUFACTURER', NULL,
        '2026-10-03 09:00:00', '2026-09-17 12:00:00', '2026-10-03 09:00:00', 1, '2026-10-03 09:00:00', '2026-10-03 09:00:00');
INSERT INTO buyer (buyer_id, buyer_type, name, principal_enterprise_id, status, version, created_at, updated_at)
VALUES (9596003, 'SINGLE', 'E2E-T-M1-19-丙钢铁有限公司', 9596003, 'ACTIVE', 1, '2026-10-03 09:00:00', '2026-10-03 09:00:00');

-- 丁：还没有进板块，有一份待审核的准入申请。用来看待审核和“驳回”
INSERT INTO downstream_admission (application_id, enterprise_id, enterprise_name, status, status_version, business_form, non_steel_only,
                                  region_code, steel_scale_tier, non_steel_scale_tier, source, certified_at_submit, submit_seq,
                                  submitted_by, submitted_by_name, first_submitted_at, submitted_at, created_at, updated_at)
VALUES (9596004, 9596004, 'E2E-T-M1-19-丁商贸有限公司', 'PENDING', 1, 'TRADER', 0,
        NULL, NULL, NULL, 'SELF_REGISTERED', 1, 1,
        95960041, '虚构联调用户', '2026-11-28 09:30:00', '2026-11-28 09:30:00', '2026-11-28 09:30:00', '2026-11-28 09:30:00');
INSERT INTO downstream_admission_category (application_id, submit_seq, category_code, is_main, created_at)
VALUES (9596004, 1, 'CONSTRUCTION_STEEL', 1, '2026-11-28 09:30:00'),
       (9596004, 1, 'PIPE', 0, '2026-11-28 09:30:00');
