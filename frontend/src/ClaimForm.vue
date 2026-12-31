<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Plus, Trash2, Send, Info, BookOpen, ReceiptText } from 'lucide-vue-next'
import { api, fail, cats, money, sum, today, type Item, type User, type Row, type Policy } from './data'
import ReceiptInput from './ReceiptInput.vue'
import SupplementChecklist from './SupplementChecklist.vue'
import type { Material } from './data'
import { ElMessageBox, ElMessage } from 'element-plus'
const props = defineProps<{ user: User; policies: Policy[]; original?: Row }>()
const emit = defineEmits<{ dirty: [boolean]; submit: [Row]; cancel: [] }>()
const busy = ref(false),
  notes = ref(props.original?.claim.notes || ''),
  items = ref<Item[]>(props.original?.claim.items.map((i) => ({ ...i })) || [fresh()])
function fresh(): Item {
  return {
    item_id: crypto.randomUUID(),
    category: 'office_supply',
    expense_date: today(),
    amount: null,
    vendor: '',
    description: '',
  }
}
const amount = computed(() => sum(items.value))
const relevant = computed(() => {
  const ids = new Set(['POL-RCPT-001'])
  for (const i of items.value) {
    const id: Record<string, string> = {
      meal: 'MEAL',
      hotel: 'HOTEL',
      transport: 'TRAVEL',
      client_entertainment: 'ENT',
      personal: 'GEN',
    }
    if (id[i.category]) ids.add('POL-' + id[i.category] + '-001')
    if (['it_equipment', 'office_supply'].includes(i.category)) ids.add('POL-APPROVAL-002')
  }
  return props.policies.filter((p) => ids.has(p.id))
})
const needsReceipt = (i: Item) =>
  Number(i.amount) >= 100 ||
  ['hotel', 'transport', 'it_equipment', 'client_entertainment'].includes(i.category)
function resetExtras(i: Item) {
  delete i.attendees
  delete i.nights
  delete i.travel_class
  delete i.client_name
}
let key = '',
  number = '',
  lastBody = ''
watch([items, notes], () => emit('dirty', true), { deep: true })
async function submit() {
  if (busy.value) return
  const prev = props.original
  const details = items.value.map(({ picture, ...item }, i) => ({
    ...item,
    item_id: prev ? item.item_id : String(i + 1).padStart(2, '0'),
  }))
  const files = items.value.flatMap((item, i) =>
    item.picture ? [{ item_id: details[i].item_id, content: item.picture.split(',')[1] }] : [],
  )
  if (files.length > 8 || files.reduce((s, i) => s + i.content.length * 0.75, 0) > 8388610) {
    ElMessage.warning('最多 8 张票据，合计不超过 8 MB')
    return
  }
  const data = {
    employee_id: props.user.id,
    department: prev?.claim.department || props.user.department,
    submitted_date: prev?.claim.submitted_date || today(),
    items: details,
    notes: notes.value.trim(),
  }
  const fingerprint = JSON.stringify([data, files])
  if (lastBody !== fingerprint) {
    key = crypto.randomUUID()
    number = 'CG-' + today().replaceAll('-', '').slice(2) + '-' + key.slice(0, 8).toUpperCase()
    lastBody = fingerprint
  }
  busy.value = true
  try {
    const missing = details.filter((i) => needsReceipt(i) && !i.receipt_id?.trim()).length
    const message =
      '本次共 ' +
      items.value.length +
      ' 笔，合计 ' +
      money(amount.value) +
      '。' +
      (missing ? '其中 ' + missing + ' 笔缺少票据编号，可能需要补件。' : '') +
      '提交后无法直接修改。'
    await ElMessageBox.confirm(message, '确认提交报销单？', {
      confirmButtonText: '确认提交',
      cancelButtonText: '返回检查',
    })
    const body = {
      claim: { ...data, claim_id: prev?.claim.claim_id || number },
      files,
      expected_version: prev?.version,
    }
    const record = prev
      ? await api<Row>('/claims/' + prev.claim.claim_id + '/resubmit', body)
      : (await api<{ record: Row }>('/applications', body, key)).record
    emit('submit', record)
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') fail(e)
  } finally {
    busy.value = false
  }
}
const formElement = ref<HTMLFormElement>()
function locate(m: Material) {
  const lines = formElement.value?.querySelectorAll<HTMLElement>('[data-line]')
  const line = Array.from(lines || []).find(el => el.dataset.line === m.item_id)
  const input = line?.querySelector<HTMLElement>('[name="' + m.field + '"]')
  if (!input) {
    ElMessage.warning('费用类别已变更，请先核对原明细和当前类别。')
    return
  }
  input.focus({ preventScroll: true })
  input.scrollIntoView({ block: 'center', behavior: 'smooth' })
}
defineExpose({ busy })
</script>
<template>
  <form ref="formElement" class="form-layout" @submit.prevent="submit">
    <section>
      <div class="card block">
        <h2>{{ original?.status === 'withdrawn' ? '修改申请' : original ? '补充材料' : '新建报销单' }}</h2>
        <div v-if="original" class="notice">
          原单 {{ original.claim.claim_id }} · 原附件将保留，请核对明细后重新提交审核。
        </div>
        <SupplementChecklist
          v-if="original?.status === 'needs_info'"
          :id="original.claim.claim_id"
          :items="items"
          editing
          @locate="locate"
        />
        <div class="metadata">
          <span
            >申请人 <b>{{ user.name }}</b></span
          ><span
            >所属部门 <b>{{ original?.claim.department || user.department }}</b></span
          ><span
            >提交日期 <b>{{ original?.claim.submitted_date || today() }}</b></span
          >
        </div>
        <label
          >报销事由 <em>*</em
          ><input
            required
            pattern=".*\S.*"
            maxlength="80"
            placeholder="例如：杭州客户拜访差旅费用"
            v-model="notes"
        /></label>
      </div>
      <div v-for="(item, n) in items" :key="item.item_id" :data-line="item.item_id" class="card block">
        <div class="rowhead">
          <h3>
            <span class="number">{{ String(n + 1).padStart(2, '0') }}</span
            >费用明细
          </h3>
          <button
            type="button"
            v-if="!original && items.length > 1"
            class="link danger"
            @click="items.splice(n, 1)"
          >
            <Trash2 />删除
          </button>
        </div>
        <div class="grid2">
          <label
            >费用类别 <em>*</em
            ><select v-model="item.category" @change="resetExtras(item)">
              <option v-for="(c, k) in cats" :key="k" :value="k">{{ c[0] }}</option>
            </select></label
          >
          <label
            >金额（元） <em>*</em
            ><input
              type="number"
              v-model.number="item.amount"
              required
              min="0.01"
              step="0.01"
              max="9999999999.99"
              placeholder="0.00"
          /></label>
          <label
            >消费日期 <em>*</em><input type="date" v-model="item.expense_date" required :max="today()"
          /></label>
          <label
            >商家名称 <em>*</em
            ><input
              required
              pattern=".*\S.*"
              maxlength="128"
              v-model.trim="item.vendor"
              placeholder="填写商家或服务方"
          /></label>
          <label v-if="['meal', 'client_entertainment'].includes(item.category)"
            >用餐人数 <em>*</em
            ><input
              name="attendees" v-model.number="item.attendees"
              required
              type="number"
              min="1"
              max="10000"
              placeholder="实际用餐人数"
          /></label>
          <label v-if="item.category === 'hotel'"
            >住宿晚数 <em>*</em
            ><input
              name="nights" v-model.number="item.nights"
              required
              type="number"
              min="1"
              max="365"
              placeholder="实际入住晚数"
          /></label>
          <label v-if="item.category === 'transport'"
            >交通席别 <em>*</em
            ><select required name="travel_class" v-model="item.travel_class">
              <option value="economy">经济舱</option>
              <option value="second_class">二等座</option>
              <option value="taxi">出租车</option>
              <option value="business">商务舱</option>
              <option value="first_class">头等舱 / 一等座</option>
              <option value="other">其他</option>
            </select></label
          >
          <label v-if="item.category === 'client_entertainment'"
            >客户名称 <em>*</em
            ><input
              required
              maxlength="128"
              name="client_name" v-model.trim="item.client_name"
              placeholder="客户或单位名称"
          /></label>
          <label
            >发票 / 收据编号<input
              maxlength="128"
              name="receipt_id" v-model.trim="item.receipt_id"
              :placeholder="needsReceipt(item) ? '按制度需提供票据编号' : '如有票据请填写'"
          /></label>
          <label
            >业务用途 <em v-if="item.category === 'client_entertainment'">*</em
            ><input
              maxlength="180"
              name="business_purpose" v-model.trim="item.business_purpose"
              :required="item.category === 'client_entertainment'"
              placeholder="这笔费用用于什么业务？"
          /></label>
        </div>
        <label
          >消费描述 <em>*</em
          ><input
            required
            pattern=".*\S.*"
            maxlength="300"
            name="description" v-model="item.description"
            placeholder="具体商品、服务内容或行程"
        /></label>
        <ReceiptInput :item="item" />
        <div v-if="needsReceipt(item) && !item.receipt_id" class="notice">
          <Info />该笔费用按制度需提供票据，请核对编号。
        </div>
      </div>
      <button
        v-if="!original"
        type="button"
        class="add"
        :disabled="items.length >= 50"
        @click="items.push(fresh())"
      >
        <Plus />添加一笔费用
      </button>
    </section>
    <section class="summary">
      <div class="card block">
        <h3><ReceiptText />报销汇总</h3>
        <div class="sumline" v-for="(i, n) in items" :key="i.item_id">
          <span>{{ n + 1 }} · {{ cats[i.category][0] }}</span
          ><b>{{ money(Number(i.amount)) }}</b>
        </div>
        <div class="sumtotal">
          合计 · {{ items.length }} 笔<strong>{{ money(amount) }}</strong>
        </div>
        <button class="btn primary wide" :disabled="busy">
          <Send />{{ busy ? '等待确认…' : original ? '重新提交' : '提交报销' }}
        </button>
        <button type="button" class="btn wide" :disabled="busy" @click="emit('cancel')">取消</button>
      </div>
      <div class="card block guide">
        <h3><BookOpen />相关制度</h3>
        <details v-for="p in relevant" :key="p.id" open>
          <summary>{{ p.title }}</summary>
          {{ p.text }}
        </details>
      </div>
    </section>
  </form>
</template>
