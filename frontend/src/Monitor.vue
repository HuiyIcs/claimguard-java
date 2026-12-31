<script setup lang="ts">
import { onMounted, ref, computed } from 'vue'
import { Activity, Clock, Database, Coins, RefreshCw } from 'lucide-vue-next'
import { api, fail, localTime } from './data'
type Call = {
  model: string
  ms: number
  input: number | null
  output: number | null
  ok: boolean
  time: string
}
type Report = { calls: Call[]; hybrid: boolean; redis: boolean }
const report = ref<Report>({ calls: [], hybrid: false, redis: false }),
  filter = ref('')
const calls = computed(() => report.value.calls.filter((c) => !filter.value || c.model === filter.value))
const timed = computed(() => calls.value.map((c) => c.ms).sort((a, b) => a - b))
const measured = computed(() => calls.value.filter((c) => c.input != null && c.output != null))
const costIn = ref<number>(),
  costOut = ref<number>()
const estimated = computed(() => {
  if (
    !filter.value ||
    !measured.value.length ||
    typeof costIn.value !== 'number' ||
    typeof costOut.value !== 'number' ||
    costIn.value < 0 ||
    costOut.value < 0
  )
    return '—'
  return (
    '¥' +
    (
      measured.value.reduce(
        (s, c) => s + Number(c.input) * Number(costIn.value) + Number(c.output) * Number(costOut.value),
        0,
      ) / 1000000
    ).toFixed(6)
  )
})
const info = computed(() => [
  { label: '模型请求', value: calls.value.length, icon: Activity },
  { label: '请求失败', value: calls.value.filter((c) => !c.ok).length, icon: Database },
  {
    label: 'P95 延迟',
    value: timed.value.length
      ? (timed.value[Math.ceil(timed.value.length * 0.95) - 1] / 1000).toFixed(2) + ' s'
      : '—',
    icon: Clock,
  },
  {
    label: '已报告 Token',
    value: measured.value.length
      ? measured.value.reduce((s, c) => s + Number(c.input) + Number(c.output), 0).toLocaleString()
      : '—',
    icon: Coins,
  },
])
async function load() {
  try {
    report.value = await api<Report>('/monitor')
  } catch (e) {
    fail(e)
  }
}
onMounted(load)
</script>
<template>
  <div>
    <div class="rowhead">
      <h2>模型调用监控</h2>
      <button class="btn" @click="load"><RefreshCw />更新</button>
    </div>
    <p>
      最近 100 次聊天请求 · {{ report.hybrid ? 'BM25 + 向量检索' : 'BM25 检索' }} ·
      {{ report.redis ? 'Redis 检查点' : '内存检查点' }}
    </p>
    <div class="metrics">
      <div class="card metric" v-for="(m, i) in info" :key="m.label">
        <span class="tile" :class="'color' + i"><component :is="m.icon" /></span>
        <div>
          {{ m.label }}<strong>{{ m.value }}</strong>
        </div>
      </div>
    </div>
    <div class="card block">
      <h3>费用试算</h3>
      <p>本地推理没有云 API 账单。选择模型并输入每百万 Token 价格，按已报告用量估算，不计电费和硬件。</p>
      <div class="rates">
        <label
          >筛选模型<select v-model="filter" @change="costIn = costOut = undefined">
            <option value="">全部模型</option>
            <option v-for="m in [...new Set(report.calls.map((c) => c.model))]" :key="m">{{ m }}</option>
          </select></label
        >
        <label
          >输入单价（元）<input
            v-model.number="costIn"
            type="number"
            min="0"
            step="any"
            placeholder="未设置"
        /></label>
        <label
          >输出单价（元）<input
            v-model.number="costOut"
            type="number"
            min="0"
            step="any"
            placeholder="未设置"
        /></label>
        <label
          >预计费用<strong>{{ estimated }}</strong></label
        >
      </div>
    </div>
    <div class="card block">
      <h3>
        <Activity />请求耗时 <small>用量可用 {{ measured.length }} / {{ calls.length }}</small>
      </h3>
      <p>一次审核可能触发多次请求。请求成功仅表示模型返回结果，结构校验与路由结论请查单据审计记录。</p>
      <div v-if="!calls.length" class="empty">暂无记录，完成一次智能审核后刷新。</div>
      <div v-for="(c, i) in calls" :key="i" class="call-row">
        <div>
          <b>{{ c.model }}</b
          ><small>{{ localTime(c.time) }} · {{ c.ok ? '成功' : '失败' }}</small>
        </div>
        <div>
          <div class="bar">
            <i :style="{ width: Math.max(1, (100 * c.ms) / (timed.at(-1) || 1)) + '%' }" />
          </div>
          <small>{{ (c.ms / 1000).toFixed(2) }} 秒</small>
        </div>
        <div>
          输入 {{ c.input ?? '—' }}<small>输出 {{ c.output ?? '—' }}</small>
        </div>
      </div>
    </div>
  </div>
</template>
