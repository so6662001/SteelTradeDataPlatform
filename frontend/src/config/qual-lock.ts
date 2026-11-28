/* 资格前置拦截页上的文字（UP-113）。
 * 未申请、审核中、已驳回三种照原型 app-layout 的写法；
 * 待补充、已暂停、已到期、已撤销是 PRD 04（SM-01）有、原型没有画的状态，文字是按 PRD“说明原因和恢复方法”补的。 */
import type { LockKind } from '@/router/access'

export interface LockText {
  /** 标题的前半句，后面接“，暂时不能使用“页面名”” */
  text: string
  body: string
  /** 主按钮的文字，点了去厂家资格认证页 */
  action: string
}

const BEFORE_PASS = '厂家资格审核通过后，才能浏览名录、下单和查看聚合数据。在此之前可以先看模拟数据的演示看板，了解产品的样子。'
const AFTER_STOP = '资格恢复后，才能继续浏览名录、下单和查看聚合数据。原因和恢复办法见“厂家资格认证”页；在此之前可以先看模拟数据的演示看板。'

export const LOCK_TEXT: Record<LockKind, LockText> = {
  none: { text: '尚未申请厂家资格', body: BEFORE_PASS, action: '去申请厂家资格' },
  wait: { text: '厂家资格正在审核', body: BEFORE_PASS, action: '查看审核进度' },
  rejected: { text: '厂家资格申请已被驳回', body: BEFORE_PASS, action: '去申请厂家资格' },
  more: { text: '厂家资格申请待补充材料', body: BEFORE_PASS, action: '查看审核进度' },
  paused: { text: '厂家资格已暂停', body: AFTER_STOP, action: '查看资格状态' },
  expired: { text: '厂家资格已到期', body: AFTER_STOP, action: '查看资格状态' },
  revoked: {
    text: '厂家资格已撤销',
    body: '重新取得厂家资格后，才能继续浏览名录、下单和查看聚合数据。原因见“厂家资格认证”页；在此之前可以先看模拟数据的演示看板。',
    action: '去申请厂家资格',
  },
}
