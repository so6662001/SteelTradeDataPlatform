-- PG-O02 企业管理联调（enterprises.live.spec.ts）写进业务库的行，全部删掉。
-- 只动 R 线专用的企业标识段 9596000 至 9599999；用应用自己的账号 sdp_biz 执行（见 enterprises.live.sh）。
DELETE FROM downstream_admission_category
 WHERE application_id IN (SELECT application_id FROM downstream_admission WHERE enterprise_id BETWEEN 9596000 AND 9599999);
DELETE FROM downstream_admission WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM agreement_signing WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM enterprise_onboarding_step WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM buyer_member WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM buyer_member WHERE buyer_id BETWEEN 9596000 AND 9599999;
DELETE FROM buyer WHERE buyer_id BETWEEN 9596000 AND 9599999;
DELETE FROM enterprise_ingest_quota WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM enterprise_status_event WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM enterprise_downstream_status WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM enterprise WHERE enterprise_id BETWEEN 9596000 AND 9599999;
