-- PG-D08 名称可见性设置页联调（visibility.live.spec.ts）写进业务库的行，全部删掉。用应用账号 sdp_biz 执行（见 visibility.live.sh）。
-- 替身登录的下游账号固定在种子企业 9200011（虚构庚钢贸有限公司）上，上架各表的行只能写在这家企业名下。
-- 这家企业在上架各表里本来没有行（visibility.live.sh seed 先核对过，有就不往下做）；申请上架要先有通过了的准入，
-- 所以只在准入是自己放的那一条（申请标识 9680001，7J 线的号段）时才删这家企业的上架行：别人放的准入下面产生的行不碰。
-- 先删通知和上架各表，最后删准入：前面每一句都要靠准入那一行判断是不是自己的。
--
-- 通知：申请上架给运营发“有待审核事项”（企业标识记 0），审核结果发给企业（9200011）；幂等键都是 listing-9200011-…。
-- 联调起的两个应用关着投递线程，通常只有发件箱里的行；别的应用实例要是已经把它投出去了，后面几张表里也会有，一起删。
DELETE FROM notify_inbox
 WHERE enterprise_id IN (0, 9200011)
   AND event_id IN (SELECT event_id FROM notify_event WHERE enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%')
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM notify_delivery_attempt
 WHERE enterprise_id IN (0, 9200011)
   AND delivery_id IN (SELECT delivery_id FROM notify_delivery WHERE enterprise_id IN (0, 9200011)
        AND event_id IN (SELECT event_id FROM notify_event WHERE enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%'))
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM notify_send_queue
 WHERE enterprise_id IN (0, 9200011)
   AND delivery_id IN (SELECT delivery_id FROM notify_delivery WHERE enterprise_id IN (0, 9200011)
        AND event_id IN (SELECT event_id FROM notify_event WHERE enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%'))
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM notify_delivery
 WHERE enterprise_id IN (0, 9200011)
   AND event_id IN (SELECT event_id FROM notify_event WHERE enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%')
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM notify_event
 WHERE enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%'
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM notify_outbox
 WHERE enterprise_id IN (0, 9200011) AND dedup_key LIKE 'listing-9200011-%'
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);

DELETE FROM listing_change_log
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM listing_category_declaration
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM listing_profile_version
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM listing_anonymous_code
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM listing_target
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM listing_declaration_check
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);
DELETE FROM listing
 WHERE enterprise_id = 9200011 AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680001 AND enterprise_id = 9200011);

DELETE FROM downstream_admission_category WHERE application_id = 9680001;
DELETE FROM downstream_admission WHERE application_id = 9680001;
