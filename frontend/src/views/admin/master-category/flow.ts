/* 不经过主数据编辑器、在自己的弹窗里填好就提交的变更（新增品名、调整受理范围、规格归一的几个弹窗……）怎么走变更流程：
 * 建草稿 → 影响评估 → 提交，三步连着做。中途哪一步被拒绝，把刚建的草稿放弃掉，不在“草稿与待复核的变更”里留下半截的单子。 */
import {
  assessMasterChange,
  createMasterChange,
  discardMasterChange,
  reviseMasterChange,
  submitMasterChange,
  type MasterChangeDetail,
  type MasterChangeDraftRequest,
  type MasterChangeSubmitRequest,
} from '@/api/sdp-biz-api'
import { ElMessage, ElMessageBox } from 'element-plus'
import type { ApiCallOptions } from '@/request'

/** 把一张还没有提交的变更单放弃掉（在影响评估的先返回修改）。尽力而为：放弃不掉的留在“草稿与待复核的变更”里，可以在那里放弃 */
export async function abandonChange(change: Pick<MasterChangeDetail, 'changeId' | 'status'>): Promise<void> {
  try {
    if (change.status === 'assessing') await reviseMasterChange({ changeId: change.changeId }, { silent: true })
    await discardMasterChange({ changeId: change.changeId }, { silent: true })
  } catch {
    /* 见上 */
  }
}

/** 建草稿并做影响评估，返回带影响评估的变更单。评估被拒绝时草稿已经放弃 */
export async function draftAndAssess(draft: MasterChangeDraftRequest, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  const created = await createMasterChange(draft, options)
  try {
    return await assessMasterChange({ changeId: created.changeId }, options)
  } catch (err) {
    await abandonChange(created)
    throw err
  }
}

/** 建草稿、评估、提交，一次做完。失败时抛出原来的错误（请求层已经提示过） */
export async function submitDirect(draft: MasterChangeDraftRequest, submit: MasterChangeSubmitRequest): Promise<MasterChangeDetail> {
  const assessed = await draftAndAssess(draft)
  try {
    return await submitMasterChange({ changeId: assessed.changeId }, submit)
  } catch (err) {
    await abandonChange(assessed)
    throw err
  }
}

/** 小弹窗里“提交复核”按下去以后的一整套：先问一句（操作留痕），再建草稿、评估、提交，成了提示单号。
 * 返回提交成的变更单；点了“再想想”或者后端拒绝了返回 null（拒绝的原因请求层已经提示过，弹窗留着）。 */
export async function confirmSubmit(draft: MasterChangeDraftRequest, submit: MasterChangeSubmitRequest): Promise<MasterChangeDetail | null> {
  try {
    await ElMessageBox.confirm(`${draft.content ?? draft.target}。生效日期 ${submit.effectiveDate}。提交后须由另一人复核。`, '提交复核？', { confirmButtonText: '提交复核', cancelButtonText: '再想想', type: 'warning' })
  } catch {
    return null
  }
  try {
    const done = await submitDirect(draft, submit)
    ElMessage.success(`已提交复核（${done.changeNo}），须由另一人复核后生效`)
    return done
  } catch {
    return null
  }
}
