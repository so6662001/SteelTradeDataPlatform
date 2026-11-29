/* 已经报上去、还没有结论的差异。
 *
 * 并排比对把“已知、有意的差异”全部抹平以后，剩下的每一条差异都必须登记在这里，否则比对不通过；
 * 这里登记了、实际已经没有了的，比对也不通过（提醒把它删掉，免得以后同样的差异再出现时被放过去）。
 * 这样外壳一旦走样，或者原型改了外壳，跑一遍就能发现。
 *
 * 这里不是“白名单”：登记的每一条都要有人处理（改前端，或者裁定它是有意的并挪到 known-differences.ts）。
 * 新加一条之前先看差异清单，确认它已经写进汇报、交给了前端的负责人或协调者。 */

export interface OpenDifference {
  /** 页面，和差异清单里的写法一样，例如 upstream-dashboard-locked */
  page: string
  /** 在哪里量到的：外壳、悬停、下拉：切换身份、下拉：用户菜单、像素 */
  where: string
  key: string
  prop: string
  /** 是什么、交给了谁 */
  note: string
}

export const OPEN_DIFFERENCES: OpenDifference[] = [
  {
    page: 'upstream-dashboard-locked',
    where: '外壳',
    key: '内容区/水印',
    prop: '存在',
    note:
      '没有厂家资格、页面被拦截的时候，原型的内容区照样铺着水印（页面本来带水印的话），工程的资格拦截页没有水印。' +
      'T-M0-09 比对时发现，已写进 T-M0-09 的汇报，等协调者裁定：是让前端补上，还是认定拦截页不需要水印。',
  },
]

export const openId = (d: Pick<OpenDifference, 'page' | 'where' | 'key' | 'prop'>): string => `${d.page} | ${d.where} | ${d.key} | ${d.prop}`
