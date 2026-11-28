/* 上游的可见范围（UP-115）：厂家只能查看资格品类所在大类的数据。
 * 范围由服务端从资格登记算出，这里只存服务端给的结果，供“可见范围说明”等组件展示；
 * 前端不自己推算范围，范围外的大类也不会出现在这里。取数的接口由后面的页面任务接入。 */
import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

export interface ScopeCategory {
  /** 资格大类的名称 */
  name: string
  /** 品类有效池是否满足最小规模；不满足的大类暂不提供数据（PV-119） */
  ok: boolean
  /** 是否非钢材大类（按数量计量） */
  ns?: boolean
  /** 品类有效池的家数：本厂数据池里申报经营该大类的企业数 */
  n?: number
  /** 品类有效池的最小规模 */
  min?: number
  /** 还差多少家 */
  short?: number
}

export const useScopeStore = defineStore('scope', () => {
  /** 各资格大类的品类有效池情况 */
  const eff = ref<ScopeCategory[]>([])
  /** 是否已经从服务端取到 */
  const on = ref(false)

  /** 当前提供数据的大类 */
  const cats = computed(() => eff.value.filter((c) => c.ok).map((c) => c.name))
  /** 有效池不足、暂不提供数据的大类 */
  const shortCats = computed(() => eff.value.filter((c) => !c.ok))

  function setScope(next: ScopeCategory[]): void {
    eff.value = next
    on.value = true
  }

  function clear(): void {
    eff.value = []
    on.value = false
  }

  return { eff, on, cats, shortCats, setScope, clear }
})
