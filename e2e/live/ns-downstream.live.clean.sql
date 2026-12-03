-- PG-O05 非钢材下游准入与申报核对联调（ns-downstream.live.spec.ts）写进业务库的行，全部删掉。
-- 只动 7I 线专用的企业标识段 9675000 至 9679999，和原因以 E2E-T-M1-20- 开头的规模档（非钢材）变更；
-- 用应用自己的账号 sdp_biz 执行（见 ns-downstream.live.sh）。种子数据和造数企业不动。
DELETE FROM downstream_admission_category
 WHERE application_id IN (SELECT application_id FROM downstream_admission WHERE enterprise_id BETWEEN 9675000 AND 9679999);
DELETE FROM downstream_admission WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM listing_declaration_check WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM listing_profile_version WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM listing WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM enterprise_onboarding_step WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM enterprise_status_event WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM enterprise_downstream_status WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM enterprise WHERE enterprise_id BETWEEN 9675000 AND 9679999;
-- 用例提交的规模档（非钢材）调整：都在生效以前撤回，或者申请撤销、由另一个账号复核通过撤销了，没有生效过，
-- 现行值的表里没有它们的行。后端给平台人员发的通知企业标识记 0：
--   每提交一条，一条“参数变更待复核”，幂等键 param-review-<变更标识>；
--   每申请一次生效前撤销，一条“撤销待复核”，幂等键 param-cancel-review-<变更标识>-<申请的时刻>。
-- 先按变更标识把这些通知删掉，再删变更。别的线、别的变更带出来的通知不动。
DELETE FROM notify_outbox
 WHERE enterprise_id = 0
   AND (dedup_key LIKE 'param-review-%' OR dedup_key LIKE 'param-cancel-review-%')
   AND EXISTS (SELECT 1 FROM param_change c
                WHERE c.param_type = 'NS_SCALE_BAND' AND c.reason LIKE 'E2E-T-M1-20-%'
                  AND (notify_outbox.dedup_key = CONCAT('param-review-', c.change_id)
                       OR notify_outbox.dedup_key LIKE CONCAT('param-cancel-review-', c.change_id, '-%')));
DELETE FROM notify_inbox
 WHERE enterprise_id = 0
   AND event_id IN (SELECT event_id FROM notify_event
                     WHERE enterprise_id = 0
                       AND (dedup_key LIKE 'param-review-%' OR dedup_key LIKE 'param-cancel-review-%')
                       AND EXISTS (SELECT 1 FROM param_change c
                                    WHERE c.param_type = 'NS_SCALE_BAND' AND c.reason LIKE 'E2E-T-M1-20-%'
                                      AND (notify_event.dedup_key = CONCAT('param-review-', c.change_id)
                                           OR notify_event.dedup_key LIKE CONCAT('param-cancel-review-', c.change_id, '-%'))));
DELETE FROM notify_delivery
 WHERE enterprise_id = 0
   AND event_id IN (SELECT event_id FROM notify_event
                     WHERE enterprise_id = 0
                       AND (dedup_key LIKE 'param-review-%' OR dedup_key LIKE 'param-cancel-review-%')
                       AND EXISTS (SELECT 1 FROM param_change c
                                    WHERE c.param_type = 'NS_SCALE_BAND' AND c.reason LIKE 'E2E-T-M1-20-%'
                                      AND (notify_event.dedup_key = CONCAT('param-review-', c.change_id)
                                           OR notify_event.dedup_key LIKE CONCAT('param-cancel-review-', c.change_id, '-%'))));
DELETE FROM notify_event
 WHERE enterprise_id = 0
   AND (dedup_key LIKE 'param-review-%' OR dedup_key LIKE 'param-cancel-review-%')
   AND EXISTS (SELECT 1 FROM param_change c
                WHERE c.param_type = 'NS_SCALE_BAND' AND c.reason LIKE 'E2E-T-M1-20-%'
                  AND (notify_event.dedup_key = CONCAT('param-review-', c.change_id)
                       OR notify_event.dedup_key LIKE CONCAT('param-cancel-review-', c.change_id, '-%')));
DELETE FROM param_change WHERE param_type = 'NS_SCALE_BAND' AND reason LIKE 'E2E-T-M1-20-%';
-- 审核结论、提醒会给企业发通知（先进发件箱，等投递）。联调起的那个 sdp-biz-api 关着投递线程，
-- 所以通常只有发件箱里的行；别的应用实例要是已经把它投出去了，后面几张表里也会有，一起删。
DELETE FROM notify_outbox WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_send_queue WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_delivery_attempt WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_delivery WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_inbox WHERE enterprise_id BETWEEN 9675000 AND 9679999;
DELETE FROM notify_event WHERE enterprise_id BETWEEN 9675000 AND 9679999;
