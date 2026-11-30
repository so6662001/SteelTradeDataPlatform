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
-- 准入“驳回”会给申请企业发一条通知（先进发件箱，等投递）。联调起的那个 sdp-biz-api 关着投递线程，
-- 所以通常只有发件箱里的一行；别的应用实例要是已经把它投出去了，后面几张表里也会有，一起删。
DELETE FROM notify_outbox WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM notify_send_queue WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM notify_delivery_attempt WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM notify_delivery WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM notify_inbox WHERE enterprise_id BETWEEN 9596000 AND 9599999;
DELETE FROM notify_event WHERE enterprise_id BETWEEN 9596000 AND 9599999;
