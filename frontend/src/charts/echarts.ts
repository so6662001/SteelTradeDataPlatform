/* ECharts 按需引入：只注册公共图表用到的部分（折线、柱状、饼图，网格、提示框、图例、标线，Canvas 渲染）。
 * 页面要用别的图表或组件（例如聚合看板的地图、视觉映射），在页面里从 echarts/charts、echarts/components
 * 引入后调用这里的 use 注册，不要引入整个 echarts。 */
import { BarChart, LineChart, PieChart } from 'echarts/charts'
import { GridComponent, LegendComponent, MarkLineComponent, TooltipComponent } from 'echarts/components'
import { init, registerMap, use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'

use([LineChart, BarChart, PieChart, GridComponent, TooltipComponent, LegendComponent, MarkLineComponent, CanvasRenderer])

export { init, registerMap, use }
export type { ECharts, EChartsCoreOption } from 'echarts/core'
