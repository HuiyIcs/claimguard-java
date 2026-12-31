<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, computed, watch } from 'vue'
import { init, use, type ECharts } from 'echarts/core'
import { PieChart } from 'echarts/charts'
import { SVGRenderer } from 'echarts/renderers'
import { cats, type Row, money } from './data'
use([PieChart, SVGRenderer])
const props = defineProps<{ rows: Row[] }>()
const colors = ['#1c67e8', '#13bea1', '#ffad49', '#8c78ea', '#5cb8f6', '#df758c', '#68ba67', '#9aa9c7']
const series = computed(() => {
  const map = new Map<string, number>()
  for (const r of props.rows)
    for (const i of r.claim.items) {
      const name = cats[i.category][0]
      map.set(name, (map.get(name) || 0) + Math.round(Number(i.amount) * 100))
    }
  return [...map.entries()].sort((a, b) => b[1] - a[1]).map(([name, v]) => ({ name, value: v / 100 }))
})
const el = ref<HTMLDivElement>()
let chart: ECharts | undefined
let resize: ResizeObserver
function draw() {
  chart?.setOption({
    animationDuration: 450,
    color: colors,
    series: [
      {
        type: 'pie',
        label: { show: false },
        radius: ['71%', '96%'],
        padAngle: series.value.length > 1 ? 2 : 0,
        itemStyle: { borderRadius: 4 },
        data: series.value,
        emptyCircleStyle: { color: '#edf2f9' },
      },
    ],
  })
}
onMounted(() => {
  chart = init(el.value!, undefined, { renderer: 'svg' })
  resize = new ResizeObserver(() => chart?.resize())
  resize.observe(el.value!)
  draw()
})
watch(series, draw)
onBeforeUnmount(() => {
  resize?.disconnect()
  chart?.dispose()
})
</script>
<template>
  <div class="card distribution">
    <h3>费用构成</h3>
    <div class="pie">
      <div ref="el"></div>
      <span
        ><strong>{{ series.length }}</strong
        >费用类别</span
      >
    </div>
    <div v-for="(s, i) in series" :key="s.name" class="legend">
      <i :style="{ background: colors[i] }"></i>{{ s.name }}<b>{{ money(s.value) }}</b>
    </div>
    <p v-if="!series.length" class="muted center">有单据后，这里会按类别汇总金额。</p>
  </div>
</template>
