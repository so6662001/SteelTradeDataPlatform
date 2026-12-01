-- PG-D02 ERP 接口接入页联调（api-access.live.spec.ts）写进业务库的行，全部删掉。用应用账号 sdp_biz 执行（见 api-access.live.sh）。
-- 替身登录的下游账号固定在种子企业 9200011（虚构庚钢贸有限公司）上，所以只按“自己的记号”删：
--   应用：名称以 E2E-T-M2-20- 开头的，连同它们的密钥和调用日志；
--   准入：申请标识 9680000011 的那一条（7F 线自己的号段 9680000000 起），连同它的大类；
--   入驻步骤：只有“创建应用与密钥”这一步，而且只在准入是自己放的那一条时才删。
-- 种子脚本、别的线放在这家企业上的行不碰。先删步骤，再删准入：步骤那一句要靠准入那一行判断是不是自己的。
DELETE FROM access_call_log
 WHERE enterprise_id = 9200011
   AND app_id IN (SELECT app_id FROM access_app WHERE enterprise_id = 9200011 AND app_name LIKE 'E2E-T-M2-20-%');
DELETE FROM access_app_secret
 WHERE app_id IN (SELECT app_id FROM access_app WHERE enterprise_id = 9200011 AND app_name LIKE 'E2E-T-M2-20-%');
DELETE FROM access_app WHERE enterprise_id = 9200011 AND app_name LIKE 'E2E-T-M2-20-%';
DELETE FROM enterprise_onboarding_step
 WHERE enterprise_id = 9200011 AND step_code = 'APP_KEY'
   AND EXISTS (SELECT 1 FROM downstream_admission WHERE application_id = 9680000011 AND enterprise_id = 9200011);
DELETE FROM downstream_admission_category WHERE application_id = 9680000011;
DELETE FROM downstream_admission WHERE application_id = 9680000011;
