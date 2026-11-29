/* 通知的 mock（src/mock/handlers/notify.ts）：返回的结构由 conformance.test.ts 按契约核对，
 * 这里看几条和后端一样的规则在 mock 里也成立，页面照着 mock 做出来换到后端不用改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { NotifyEventList, NotifyInboxPage } from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { resetNotifyMocks } from '@/mock/handlers/notify'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'

async function data<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await callMock(mocks, operationId, req)
  expect(res.status, JSON.stringify(res.body)).toBe(200)
  return (res.body as { data: T }).data
}

beforeEach(() => resetNotifyMocks())

describe('通知模板的 mock', () => {
  const target = { eventCode: 'UP_RENEWAL_REMINDER', channel: 'INBOX' }

  it('站内信不能关，外部通道默认不发；发给未注册联系人的事件只有短信', async () => {
    writeMockSession({ loggedIn: true, portal: 'admin' })
    const { events } = await data<NotifyEventList>('listNotifyEvents')
    for (const e of events.filter((x) => x.eventCode !== 'DN_INVITE_SMS')) {
      expect(e.channels.map((c) => c.channel)).toEqual(['INBOX', 'SMS', 'EMAIL', 'WECHAT'])
      expect(e.channels[0]).toMatchObject({ enabled: true, switchable: false, customized: false, version: 0 })
      expect(e.channels.slice(1).every((c) => !c.enabled && c.switchable && c.title === undefined)).toBe(true)
    }
    expect(events.find((x) => x.eventCode === 'DN_INVITE_SMS')!.channels).toEqual([
      { channel: 'SMS', channelName: '短信', enabled: true, switchable: true, customized: false, version: 0, channelTemplateCode: 'SDP_INVITE' },
    ])
  })

  it('保存以后版本号加一，再用旧版本号保存是 3505；恢复默认回到版本 0', async () => {
    writeMockSession({ loggedIn: true, portal: 'admin' })
    const body = { enabled: true, title: '订阅快到期了', body: '还有 {daysLeft} 天，到期日 {expireDate}。', expectedVersion: 0 }
    expect(await data('saveNotifyTemplate', { params: target, body })).toMatchObject({ customized: true, version: 1, title: '订阅快到期了' })
    expect(await callMock(mocks, 'saveNotifyTemplate', { params: target, body })).toMatchObject({ status: 409, body: { code: 3505 } })
    expect(await data('resetNotifyTemplate', { params: target, body: { expectedVersion: 1 } })).toMatchObject({ customized: false, version: 0, title: '订阅即将到期，请及时续费' })
  })

  it('模板里不能写数量和金额，不能用没有登记的变量；打开外部通道要有模板编码', async () => {
    writeMockSession({ loggedIn: true, portal: 'admin' })
    const save = (channel: string, body: object) => callMock(mocks, 'saveNotifyTemplate', { params: { ...target, channel }, body: { expectedVersion: 0, ...body } })
    expect(await save('INBOX', { enabled: true, title: '续费', body: '应付 12000 元' })).toMatchObject({ status: 422, body: { code: 3504 } })
    expect(await save('INBOX', { enabled: true, title: '续费', body: '到期日 {expireDate}，订单 {orderNo}' })).toMatchObject({ status: 422, body: { code: 3503 } })
    expect(await save('SMS', { enabled: true })).toMatchObject({ status: 422, body: { code: 3504 } })
    expect(await save('SMS', { enabled: true, title: '续费', channelTemplateCode: 'SDP_RENEWAL' })).toMatchObject({ status: 409, body: { code: 3502 } })
    expect(await save('SMS', { enabled: true, channelTemplateCode: 'SDP_RENEWAL' })).toMatchObject({ status: 200 })
  })
})

describe('站内信的 mock', () => {
  it('各端只看得到自己这一端的；翻页接得上', async () => {
    writeMockSession({ loggedIn: true, portal: 'upstream' })
    const first = await data<NotifyInboxPage>('listNotifyInbox', { params: { limit: 2 } })
    expect(first.items.map((m) => m.eventCode)).toEqual(['UP_RENEWAL_REMINDER', 'UP_QUALIFICATION_REVIEW_RESULT'])
    const rest = await data<NotifyInboxPage>('listNotifyInbox', { params: { limit: 2, cursor: first.nextCursor } })
    expect(rest.items).toHaveLength(1)
    expect(rest.nextCursor).toBeUndefined()
    writeMockSession({ portal: 'admin' })
    const admin = await data<NotifyInboxPage>('listNotifyInbox')
    expect(admin.items.every((m) => m.eventCode === 'OP_PENDING_REVIEW')).toBe(true)
  })

  it('标已读以后未读数跟着变；别的端的消息标不动', async () => {
    writeMockSession({ loggedIn: true, portal: 'upstream' })
    expect(await data('getNotifyInboxUnreadCount')).toEqual({ count: 2, more: false })
    const { items } = await data<NotifyInboxPage>('listNotifyInbox', { params: { unreadOnly: true } })
    expect(await data('markNotifyInboxRead', { body: { messageIds: [items[0].messageId] } })).toEqual({ updated: 1 })
    expect(await data('markNotifyInboxRead', { body: { messageIds: [items[0].messageId] } })).toEqual({ updated: 0 })
    expect(await data('getNotifyInboxUnreadCount')).toEqual({ count: 1, more: false })

    writeMockSession({ portal: 'downstream' })
    expect(await data('markNotifyInboxRead', { body: { messageIds: [items[1].messageId] } })).toEqual({ updated: 0 })
    expect(await data('markAllNotifyInboxRead')).toEqual({ updated: 1 })
    writeMockSession({ portal: 'upstream' })
    expect(await data('getNotifyInboxUnreadCount')).toEqual({ count: 1, more: false })
  })
})
