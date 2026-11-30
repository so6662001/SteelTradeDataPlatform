/* PG-O02 企业管理：把接口的值写成页面文字的几个函数（views/admin/enterprises/text.ts）。 */
import { describe, expect, it } from 'vitest'
import type { EnterpriseOpsStatus, EnterpriseOpsStatusChange } from '@/api/sdp-biz-api'
import {
  AUDIT_KINDS,
  BASIS_OPTIONS,
  SOURCE_OPTIONS,
  STATUS_OPTIONS,
  admissionSummary,
  dateText,
  identitiesText,
  memberSideText,
  sourceColor,
  sourceTag,
  statusChangeText,
  timeText,
  waitHours,
  whyNotAvailable,
} from '@/views/admin/enterprises/text'

const status = (over: Partial<EnterpriseOpsStatus>): EnterpriseOpsStatus => ({
  sectorStatus: 'NORMAL',
  statusVersion: 2,
  statusChangedAt: '2026-11-01T09:00:00+08:00',
  availableActions: [],
  operatorPauseEnabled: true,
  ...over,
})

describe('企业管理：时间的写法', () => {
  it('带时区的时间一律按北京时间写', () => {
    expect(timeText('2026-11-23T15:40:00+08:00')).toBe('2026-11-23 15:40')
    expect(timeText('2026-11-23T16:30:00Z')).toBe('2026-11-24 00:30')
    expect(dateText('2026-11-23T16:30:00Z')).toBe('2026-11-24')
    expect(dateText('2026-11-23T00:00:00+08:00')).toBe('2026-11-23')
  })

  it('认不出来的原样写出来', () => {
    expect(timeText('不是时间')).toBe('不是时间')
    expect(dateText('')).toBe('')
  })

  it('等待时长向下取整到小时；时间不对或在将来的算 0', () => {
    const now = Date.parse('2026-11-24T14:20:00+08:00')
    expect(waitHours('2026-11-24T09:30:00+08:00', now)).toBe(4)
    expect(waitHours('2026-11-23T14:20:00+08:00', now)).toBe(24)
    expect(waitHours('2026-11-24T15:00:00+08:00', now)).toBe(0)
    expect(waitHours('不是时间', now)).toBe(0)
  })
})

describe('企业管理：筛选项和选项的写法', () => {
  it('板块状态五种（原型只有三种，多的两种用状态机里的名字）、入驻来源四种、关联依据四种、审核类型四种', () => {
    expect(STATUS_OPTIONS.map((o) => o.label)).toEqual(['入驻中', '正常', '暂停', '退出冷静期', '退出'])
    expect(SOURCE_OPTIONS.map((o) => o.label)).toEqual(['厂家带动', '一级代理带动', '平台运营邀请', '自主注册'])
    expect(BASIS_OPTIONS.map((o) => o.label)).toEqual(['工商登记的股权关系（控股或同一母公司）', '同一实际控制人', '企业自行申报并提供证明', '协议控制'])
    expect(AUDIT_KINDS).toEqual(['准入审核', '身份类型认定', '画像审核', '上架审核'])
  })

  it('入驻来源的颜色照原型', () => {
    expect([sourceColor('MILL_REFERRAL'), sourceColor('AGENT_REFERRAL'), sourceColor('PLATFORM_INVITE'), sourceColor(undefined)]).toEqual(['#2b6fd6', '#1b7a47', '#8a94a3', '#8a94a3'])
    expect([sourceTag('MILL_REFERRAL'), sourceTag('AGENT_REFERRAL'), sourceTag('PLATFORM_INVITE'), sourceTag('SELF_REGISTERED')]).toEqual(['primary', 'success', 'info', 'info'])
  })

  it('身份：上游在前；一个都没有写“—”', () => {
    expect(identitiesText(['DOWNSTREAM', 'UPSTREAM'])).toBe('上游 / 下游')
    expect(identitiesText(['DOWNSTREAM'])).toBe('下游')
    expect(identitiesText([])).toBe('—')
  })

  it('购买主体成员的板块身份：贸易公司带“名录标注”，生产企业带“归并”，本部只写身份', () => {
    expect(memberSideText({ role: 'AFFILIATED_TRADER', identities: ['DOWNSTREAM'] })).toBe('下游（名录标注“关联企业”）')
    expect(memberSideText({ role: 'AFFILIATED_MILL', identities: ['UPSTREAM'] })).toBe('上游（归并）')
    expect(memberSideText({ role: 'PRINCIPAL', identities: ['UPSTREAM', 'DOWNSTREAM'] })).toBe('上游 / 下游')
  })
})

describe('企业管理：准入申请写成一句话', () => {
  const cat = (name: string, main: boolean) => ({ categoryCode: name, name, steel: true, accepted: true, main })

  it('主营在前，别的大类跟在后面；不是贸易企业的写明', () => {
    expect(admissionSummary({ categories: [cat('不锈钢', true)], businessForm: 'TRADER' })).toBe('申请开通数据板块；主营不锈钢')
    expect(admissionSummary({ categories: [cat('管材', false), cat('建筑钢材', true), cat('型钢', false)], businessForm: 'TRADER' })).toBe('申请开通数据板块；主营建筑钢材；另申报管材、型钢')
    expect(admissionSummary({ categories: [cat('中厚板', true)], businessForm: 'PROCESSOR' })).toBe('申请开通数据板块；主营中厚板；加工企业')
    expect(admissionSummary({ categories: [], businessForm: 'END_USER' })).toBe('申请开通数据板块；终端用户')
  })
})

describe('企业管理：状态操作现在为什么不能做', () => {
  it('后端说能做的，不给原因', () => {
    expect(whyNotAvailable(status({ availableActions: ['PAUSE'] }), 'PAUSE')).toBe('')
  })

  it('暂停：不是正常的不能暂停；运营暂停没有启用时写明', () => {
    expect(whyNotAvailable(status({ sectorStatus: 'PAUSED' }), 'PAUSE')).toBe('只有“正常”的企业可以暂停')
    expect(whyNotAvailable(status({ operatorPauseEnabled: false }), 'PAUSE')).toBe('运营暂停板块服务还没有启用（运营在什么情形下可以暂停一家企业还没有定）')
    expect(whyNotAvailable(status({}), 'PAUSE')).toBe('现在不能暂停')
  })

  it('恢复：只能恢复运营暂停的', () => {
    expect(whyNotAvailable(status({}), 'RESUME')).toBe('只有“暂停”的企业可以恢复')
    expect(whyNotAvailable(status({ sectorStatus: 'PAUSED', pausedBy: 'ENTERPRISE' }), 'RESUME')).toBe('这家企业是企业管理员自己暂停的，只能由企业自己恢复')
    expect(whyNotAvailable(status({ sectorStatus: 'PAUSED', pausedBy: 'OPERATOR' }), 'RESUME')).toBe('现在不能恢复')
  })

  it('办理退出：企业自己申请、冷静期满了才行', () => {
    expect(whyNotAvailable(status({}), 'COMPLETE_EXIT')).toBe('企业自己申请退出、冷静期结束以后才能办理；运营不能替企业申请退出')
    expect(whyNotAvailable(status({ sectorStatus: 'EXITED' }), 'COMPLETE_EXIT')).toBe('企业已经退出')
    expect(whyNotAvailable(status({ sectorStatus: 'EXITING', coolingOffEndsAt: '2026-12-01T10:00:00+08:00' }), 'COMPLETE_EXIT')).toBe('退出冷静期到 2026-12-01 10:00 结束，结束以后才能办理')
    expect(whyNotAvailable(status({ sectorStatus: 'EXITING' }), 'COMPLETE_EXIT')).toBe('退出冷静期还没有结束')
  })
})

describe('企业管理：最近一次状态变化写成一句话', () => {
  const change = (over: Partial<EnterpriseOpsStatusChange>): EnterpriseOpsStatusChange => ({ statusVersion: 3, transition: 'PAUSE', toStatus: 'PAUSED', actor: 'OPERATOR', occurredAt: '2026-11-24T10:00:00+08:00', ...over })

  it('什么时候、谁、做了什么；有依据的带上依据', () => {
    expect(statusChangeText(change({ reason: '经营异常' }))).toBe('2026-11-24 10:00，运营：暂停（依据：经营异常）')
    expect(statusChangeText(change({ actor: 'ENTERPRISE', transition: 'REQUEST_EXIT' }))).toBe('2026-11-24 10:00，企业管理员：申请退出')
    expect(statusChangeText(change({ actor: 'SYSTEM', transition: 'COMPLETE_EXIT' }))).toBe('2026-11-24 10:00，系统：退出完成')
  })
})
