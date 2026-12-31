<script setup lang="ts">
import { computed, ref } from 'vue'
import { CopyCheck, RefreshCw } from 'lucide-vue-next'
import { api, fail, labels, money, type Row, type Claim } from './data'
import ReceiptViewer from './ReceiptViewer.vue'

type Match = { receipt_id: string; claim_id: string }
const props = defineProps<{ claim: Claim }>()
const matches = ref<Match[]>()
const selected = ref<Match>()
const other = ref<Row>()
const loading = ref(false)
const sameNumber = (c: Claim, id: string) => c.items.filter(i => i.receipt_id === id)
const repeated = computed(() =>
  [...new Set(props.claim.items.map(i => i.receipt_id))].filter(
    (id): id is string => !!id && sameNumber(props.claim, id).length > 1,
  ),
)
const details = computed(() => {
  if (!selected.value || !other.value) return []
  const id = selected.value.receipt_id
  return [
    { label: '本单', claim: props.claim, lines: sameNumber(props.claim, id) },
    { label: '关联单', claim: other.value.claim, lines: sameNumber(other.value.claim, id) },
  ]
})
async function refresh() {
  loading.value = true
  selected.value = undefined
  other.value = undefined
  matches.value = undefined
  try {
    matches.value = await api<Match[]>('/claims/' + encodeURIComponent(props.claim.claim_id) + '/receipt-matches')
  } catch (e) {
    fail(e)
  } finally {
    loading.value = false
  }
}
async function compare(match: Match) {
  if (selected.value === match) {
    selected.value = undefined
    other.value = undefined
    return
  }
  loading.value = true
  selected.value = undefined
  other.value = undefined
  try {
    const row = await api<Row>('/claims/' + encodeURIComponent(match.claim_id))
    if (row.status === 'rejected' || !sameNumber(row.claim, match.receipt_id).length) {
      await refresh()
      fail(new Error('关联单已变更，已重新查询'))
      return
    }
    other.value = row
    selected.value = match
  } catch (e) {
    fail(e)
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <section class="comparison" aria-label="核对重复票据">
    <div class="rowhead">
      <b><CopyCheck /> 核对重复票据</b>
      <button type="button" class="link" :disabled="loading" @click="refresh">
        <RefreshCw />{{ loading ? '查询中…' : matches ? '刷新关联单' : '查找关联单据' }}
      </button>
    </div>
    <p v-for="id in repeated" :key="id">
      票号 {{ id }} 位于本单明细 {{ sameNumber(claim, id).map(i => i.item_id).join('、') }}
    </p>
    <p v-if="!matches">按当前票号查找其他单据，已驳回的单据不参与查重。</p>
    <template v-else>
      <p v-if="!matches.length">当前未找到其他有效单据。请核对本单明细及审核时的记录。</p>
      <p v-else>以下是当前匹配结果。关联单补件或驳回后，结果可能与审核时不同。</p>
      <button v-for="m in matches" :key="m.claim_id + ':' + m.receipt_id" class="pair"
              :disabled="loading" :aria-expanded="selected === m" @click="compare(m)">
        <span>票号 {{ m.receipt_id }}<small>{{ m.claim_id }}</small></span>
        <b>{{ selected === m ? '收起' : '对比明细' }}</b>
      </button>
      <div v-if="other && selected" class="comparison-body">
        <div class="receipt-lines">
          <div v-for="group in details" :key="group.claim.claim_id">
            <strong>{{ group.label }}</strong>
            <small>{{ group.claim.department }} · {{ group.claim.employee_id }}</small>
            <div v-for="i in group.lines" :key="i.item_id" class="line">
              <b>{{ money(Number(i.amount)) }}</b>
              <small>{{ i.expense_date }} · 明细 {{ i.item_id }}</small>
              <p>{{ i.vendor }}</p>
              <p>{{ i.description }}</p>
            </div>
          </div>
        </div>
        <p>关联单 {{ other.claim.claim_id }} · {{ labels[other.status] }}</p>
        <ReceiptViewer :key="other.claim.claim_id" :path="'/claims/' + encodeURIComponent(other.claim.claim_id)" />
      </div>
    </template>
  </section>
</template>

<style scoped>
.comparison { background:#f5f8ff; border:1px solid #dbe5f8; padding:14px; margin:14px 0;
  border-radius:12px; font-size:14px; overflow-wrap:anywhere }
.comparison .rowhead { display:flex; flex-flow:row wrap; gap:8px; align-items:center }
.comparison .rowhead b, .comparison .link { display:inline-flex; align-items:center; gap:6px }
.comparison svg { width:17px; height:17px }
.pair { display:flex; width:100%; align-items:center; text-align:left; justify-content:space-between;
  padding:12px; gap:10px; border:1px solid #d9e3f7; background:white; border-radius:8px; margin-top:8px }
.pair:hover, .pair[aria-expanded=true] { border-color:var(--blue) }
.pair b { flex-shrink:0; font-size:13px; color:var(--blue) }
.comparison small { display:block; font-size:12px; color:#52668a; margin-top:4px }
.receipt-lines { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); margin-top:12px; gap:10px }
.receipt-lines > div { background:white; padding:12px; border-radius:8px }
.receipt-lines strong { color:#27589e; font-size:13px }
.line { border-top:1px solid var(--line); margin-top:10px; padding-top:10px }
.line b { font-size:17px }
@media(max-width:480px) { .receipt-lines { grid-template-columns:1fr } }
</style>

