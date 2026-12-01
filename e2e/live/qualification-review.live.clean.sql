-- PG-O03 厂家资格审核联调（qualification-review.live.spec.ts）写进业务库的行，全部删掉。
-- 只动 7E 线专用的企业标识段 9675000 至 9679999，和名称以 E2E-T-M1-17- 开头的材料清单项；
-- 用应用自己的账号 sdp_biz 执行（见 qualification-review.live.sh）。种子数据（9200001 等五家）不动。
-- 给运营的“有待初审、待复核的申请”通知不带企业标识（enterprise_id 是 0），去重键是 qualification-app-<申请标识>-…：
-- 趁申请还在，按申请标识找出来删掉（到期复核的申请标识是后端发的号，不在专用段里，只能这样找）
DELETE FROM notify_outbox
 WHERE enterprise_id = 0 AND event_code = 'OP_PENDING_REVIEW' AND dedup_key LIKE 'qualification-app-%'
   AND SUBSTRING_INDEX(SUBSTRING(dedup_key, 19), '-', 1)
       IN (SELECT CAST(application_id AS CHAR) FROM qualification_application WHERE enterprise_id BETWEEN 9675000 AND 9679999);
DELETE FROM qualification_application_material
 WHERE application_id IN (SELECT application_id FROM qualification_application WHERE enterprise_id BETWEEN 9675000 AND 9679999);
DELETE FROM qualification_application_category
 WHERE application_id IN (SELECT application_id FROM qualification_application WHERE enterprise_id BETWEEN 9675000 AND 9679999);
DELETE FROM qualification_application_brand WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM qualification_material WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM qualification_category WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM qualification_review WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM qualification_application WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM mill_qualification WHERE enterprise_id BETWEEN 9675000 AND 9679999;
-- 用例在“材料清单配置”里增加的那一项（增加以后马上停用）
DELETE FROM qualification_material_item WHERE name LIKE 'E2E-T-M1-17-%';
-- 初审、复核、暂停、撤销会给申请企业发通知（先进发件箱，等投递）。联调起的那个 sdp-biz-api 关着投递线程，
-- 所以通常只有发件箱里的行；别的应用实例要是已经把它投出去了，后面几张表里也会有，一起删。
DELETE FROM notify_outbox WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_send_queue WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_delivery_attempt WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_delivery WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_inbox WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_event WHERE enterprise_id BETWEEN 9675000 AND 9679999;
