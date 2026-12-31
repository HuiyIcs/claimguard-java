<script setup lang="ts">
import { computed, ref, onMounted, watch, onUnmounted } from 'vue'
import ReceiptViewer from './ReceiptViewer.vue'
import ReceiptComparison from './ReceiptComparison.vue'
import SupplementChecklist from './SupplementChecklist.vue'
import { ElDrawer, ElMessage, ElMessageBox } from 'element-plus'
import {
  ArrowLeft,
  ScanSearch,
  ShieldCheck,
  FileCheck2,
  Check,
  X,
  History,
  LoaderCircle,
  BookOpenText,
} from 'lucide-vue-next'
import {
  api,
  fail,
  cats,
  labels,
  localTime,
  money,
  total,
  type Row,
  type User,
  roleNames,
  type Policy,
  type EventData,
} from './data'
const props = defineProps<{ row: Row; finance: boolean; policies: Policy[]; user: User }>()
const emit = defineEmits<{ close: []; refresh: []; revise: [Row] }>()
const claim = computed(() => props.row.claim)
const events = ref<EventData[]>([]),
  busy = ref(false),
  error = ref(false),
  comment = ref(''),
  verify = ref(''),
  checking = ref(false)
const path = '/claims/' + encodeURIComponent(claim.value.claim_id)
const route = computed(() =>
  ['received', 'withdrawn'].includes(props.row.status)
    ? undefined
    : [...events.value].reverse().find((e) => e.event_type === 'route_decided')?.payload,
)
const related = computed(() => props.policies.filter((p) => route.value?.policy_ids?.includes(p.id)))
const feedback = ref<{ comment: string; requirements: string[] }>()
const seconds = ref(0)
let timer: number | undefined
const modelUnavailable = computed(() => route.value?.reason?.includes('Agent 审核不可用'))
const explanation = computed(() => route.value?.reason?.split('模型说明：')[1])
const tags: Record<string, string> = {
  personal_use_suspected: '疑似个人消费',
  category_mismatch: '类别不符',
  purpose_conflict: '用途冲突',
}
const aiCodes = computed(
  () =>
    route.value?.findings?.filter((f) => f.source === 'model').map((f) => tags[f.code] || f.code) || [],
)
const rules = computed(() => route.value?.findings?.filter((f) => f.source === 'rule') || [])
const action: Record<string, string> = {
  auto_approve: '自动通过',
  human_review: '人工复核',
  needs_info: '补充材料',
  reject: '驳回',
}
const source: Record<string, string> = {
  rules_only: '规则判定',
  model_confirmed: '模型与规则复核',
  model_escalated: '模型建议升级',
  fallback_human: '降级为人工复核',
}
const titles: Record<string, string> = {
  claim_submitted: '员工提交',
  claim_resubmitted: '员工重提',
  claim_withdrawn: '员工撤回',
  review_retried: '财务重试',
  route_decided: '系统审核',
  human_decision: '人工审批',
}
const travel: Record<string, string> = {
  economy: '经济舱',
  second_class: '二等座',
  business: '商务舱',
  first_class: '头等舱 / 一等座',
  taxi: '出租车',
  other: '其他',
}
async function audit() {
  if (!props.finance) {
    if (['approved', 'rejected'].includes(props.row.status)) {
      try {
        feedback.value = await api(path + '/feedback')
      } catch (e) {
        fail(e)
      }
    }
    return
  }
  try {
    events.value = await api<EventData[]>(path + '/audit')
    error.value = false
  } catch (e) {
    error.value = true
    fail(e)
  }
}
onMounted(audit)
watch(
  () => props.row.version,
  () => {
    feedback.value = undefined
    if (!busy.value) audit()
  },
)
onUnmounted(() => window.clearInterval(timer))
const checkpoint = ref<{ count: number; storage: string; thread: string }>()
async function inspect() {
  try {
    checkpoint.value = await api(path + '/checkpoints')
  } catch (e) {
    fail(e)
  }
}
async function check() {
  checking.value = true
  try {
    const r = await api<{ ok: boolean; checked_events: number }>(path + '/audit/verify')
    verify.value = r.ok ? '校验通过 · ' + r.checked_events + ' 条事件' : '校验失败，请核查记录'
  } catch (e) {
    fail(e)
  } finally {
    checking.value = false
  }
}
const activeAction = ref<'withdraw' | 'retry'>()
async function transition(action: 'withdraw' | 'retry') {
  if (busy.value) return
  const retry = action === 'retry'
  const version = props.row.version
  try {
    busy.value = true
    activeAction.value = action
    await ElMessageBox.confirm(
      retry
        ? '原人工待办将关闭，系统重新执行规则和模型。本轮只能重试一次，再次失败将由人工处理。'
        : '撤回后将终止当前审批，保留原单和历史记录。修改后需要重新审核。',
      retry ? '重新运行智能审核？' : '撤回这张申请？',
      { confirmButtonText: retry ? '确认重试' : '确认撤回', cancelButtonText: '取消' },
    )
    await api(path + '/' + action, { expected_version: version })
    verify.value = ''
    checkpoint.value = undefined
    comment.value = ''
    ElMessage.success(retry ? '已完成重试，请核对最新审核结果' : '申请已撤回')
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') fail(e)
  } finally {
    busy.value = false
    activeAction.value = undefined
    emit('refresh')
  }
}
async function process(decision?: string) {
  if (busy.value) return
  if (decision && decision !== 'approve' && !comment.value.trim()) {
    ElMessage.warning('请填写审批意见')
    return
  }
  busy.value = true
  try {
    if (decision)
      await ElMessageBox.confirm(
        '单据 ' +
          claim.value.claim_id +
          '，金额 ' +
          money(total(props.row)) +
          '。确认后将记录审批结果。',
        decision === 'request_info'
          ? '退回申请人补件？'
          : decision === 'reject'
            ? '确认驳回？'
            : '确认通过？',
        {
          confirmButtonText:
            '确认' + (decision === 'request_info' ? '退回' : decision === 'reject' ? '驳回' : '通过'),
          cancelButtonText: '取消',
        },
      )
    if (decision)
      await api(path + '/decision', {
        decision,
        expected_version: props.row.version,
        comment: comment.value.trim(),
      })
    else {
      seconds.value = 0
      timer = window.setInterval(() => seconds.value++, 1000)
      await api(path + '/review', {})
    }
    verify.value = ''
    ElMessage.success(decision ? '已记录审批结果' : '审核完成')
    emit('refresh')
    await audit()
  } catch (e) {
    if (e !== 'cancel' && e !== 'close') {
      fail(e)
      emit('refresh')
      await audit()
    }
  } finally {
    window.clearInterval(timer)
    busy.value = false
  }
}
defineExpose({ busy })
</script>
<template>
  <ElDrawer
    :model-value="true"
    size="min(680px,100vw)"
    :close-on-click-modal="!busy"
    :close-on-press-escape="!busy"
    :show-close="!busy"
    @close="emit('close')"
    title="报销单详情"
    class="detail"
  >
    <template #header="{ titleId, titleClass }">
      <button v-if="!busy" class="nav-back" type="button" aria-label="返回上一页" @click="emit('close')">
        <ArrowLeft />返回
      </button>
      <span :id="titleId" :class="titleClass">报销单详情</span>
    </template>
    <div class="card block">
      <div class="rowhead">
        <small>{{ claim.claim_id }}</small
        ><span class="pill" :class="row.status">{{ row.reviewing || (busy && !activeAction && row.status === 'received') ? '智能审核中' : labels[row.status] }}</span>
      </div>
      <h2>{{ claim.notes || '费用申请' }}</h2>
      <strong class="price">{{ money(total(row)) }}</strong>
      <div class="metadata">
        <span>{{ claim.department }} · {{ claim.employee_id }}</span
        ><span>{{ claim.submitted_date }} 提交</span>
      </div>
      <div v-if="!finance" class="steps">
        <div class="done">提交申请</div>
        <div v-if="row.status === 'withdrawn'" class="done">申请人撤回</div>
        <div v-else :class="{ done: row.status !== 'received' }">
          {{ row.reviewing || (busy && !activeAction && row.status === 'received') ? '审核中' : row.status === 'received' ? '等待审核' : '系统审核' }}
        </div>
        <div :class="{ done: !['received', 'pending_human_review', 'withdrawn'].includes(row.status) }">
          {{ row.status === 'withdrawn' ? '可修改重提' : row.status === 'received' ? '处理结果' : labels[row.status] }}
        </div>
      </div>
      <div v-if="feedback?.comment" class="comment">
        <b>审批意见</b>
        <p>{{ feedback.comment }}</p>
      </div>
      <SupplementChecklist
        v-if="!finance && row.status === 'needs_info'"
        :key="row.version"
        :id="claim.claim_id"
        :items="claim.items"
      />
      <button
        v-if="!finance && row.status === 'needs_info'"
        class="btn primary wide"
        @click="emit('revise', row)"
      >
        补充材料并重提
      </button>
      <template v-if="!finance && row.status === 'withdrawn'">
        <p>申请已撤回。原单号、附件和审批记录保留，重新提交后将从头审核。</p>
        <button class="btn primary wide" @click="emit('revise', row)">修改并重新提交</button>
      </template>
      <button
        v-if="!finance && !row.reviewing && ['received', 'pending_human_review', 'needs_info'].includes(row.status)"
        class="btn danger wide" style="margin-top:12px" :disabled="busy" @click="transition('withdraw')"
      >撤回申请</button>
      <div v-if="row.approval_role" class="calc">
        当前审批节点 · {{ row.approval_role === 'MANAGER' ? claim.department + ' / ' : ''
        }}{{ roleNames[row.approval_role] }}
      </div>
    </div>
    <div class="card block">
      <h3>
        费用明细 <small>共 {{ claim.items.length }} 笔</small>
      </h3>
      <article class="item" v-for="i in claim.items" :key="i.item_id">
        <div class="rowhead">
          <b>{{ cats[i.category][0] }} · {{ i.vendor }}</b
          ><strong>{{ money(Number(i.amount)) }}</strong>
        </div>
        <p>{{ i.description }}</p>
        <p v-if="i.business_purpose">业务用途　{{ i.business_purpose }}</p>
        <p>{{ i.expense_date }}　票据编号　{{ i.receipt_id || '未提供' }}</p>
        <div v-if="i.attendees || i.nights" class="calc">
          {{ money(Number(i.amount)) }} ÷ {{ i.attendees || i.nights }} {{ i.attendees ? '人' : '晚' }} ≈
          {{ money(Number(i.amount) / (i.attendees || i.nights || 1)) }} /
          {{ i.attendees ? '人' : '晚' }}
        </div>
        <p v-if="i.travel_class || i.client_name">
          {{ i.attendees ? i.attendees + ' 人' : '' }} {{ i.nights ? i.nights + ' 晚' : '' }}
          {{ i.travel_class ? travel[i.travel_class] || i.travel_class : '' }} {{ i.client_name }}
        </p>
      </article>
    </div>
    <ReceiptViewer :path="path" />
    <template v-if="finance">
      <div class="card block" v-if="row.status === 'received' && user.role === 'FINANCE'">
        <h3><ScanSearch />智能审核</h3>
        <template v-if="row.reviewing && !busy">
          <p role="status">这张单据正在智能审核中，无需重复发起。刷新后可查看最新进度。</p>
          <button class="btn wide" @click="emit('refresh')">刷新审核进度</button>
        </template>
        <template v-else>
          <p>核对报销规则，并按需调用模型复核用途和描述。模型异常时转人工处理。</p>
          <button class="btn primary wide" @click="process()" :disabled="busy">
            <LoaderCircle v-if="busy" class="spin" />{{
              busy ? '正在审核 · ' + seconds + ' 秒' : '开始智能审核'
            }}
          </button>
          <p v-if="busy" class="center">本地模型首次加载可能需要几分钟，请勿重复提交。</p>
        </template>
      </div>
      <div class="card block decision" v-if="route">
        <h3><FileCheck2 />审核依据</h3>
        <div class="notice" v-for="(f, index) in rules" :key="index">规则 · {{ f.message }}</div>
        <div v-if="route.receipt_checks?.length" class="receipt-facts">
          <b>票据核对 · Java 规则</b>
          <div v-for="check in route.receipt_checks" :key="check.itemId">
            明细 {{ check.itemId }} · {{ check.amount }} {{ check.currency }} ·
            {{ check.always ? '该类别必须提供票据' : check.required ? '达到 ' + check.threshold + ' 元门槛，须提供票据' : '未达到 ' + check.threshold + ' 元门槛' }}
            · {{ check.provided ? '已填票号' : '未填票号' }}
          </div>
          <small>票号填写情况不代表票据真伪核验结果。</small>
        </div>
        <ReceiptComparison
          v-if="['FINANCE','DIRECTOR'].includes(user.role) && rules.some(f => f.code === 'duplicate_receipt')"
          :key="claim.claim_id + ':' + row.version"
          :claim="claim"
        />
        <div v-if="modelUnavailable">
          <p class="notice">模型未返回可用的复核结果，系统已转人工处理。</p>
          <template v-if="row.retryable && user.role === 'FINANCE' && user.id !== claim.employee_id">
            <p>服务恢复后可重试一次，也可保留当前人工审批流程。</p>
            <button class="btn wide" :disabled="busy" @click="transition('retry')">
              {{ activeAction === 'retry' ? '正在重试…' : '重试智能审核' }}
            </button>
          </template>
        </div>
        <template v-else>
          <p>{{ route.reason?.split('；模型说明：')[0] || source[route.decision_source || ''] }}</p>
          <div v-if="route.model_action" class="ai">
            <b>模型建议 · {{ action[route.model_action] }}</b>
            <p v-for="m in route.materials?.filter(m => m.source === 'model')" :key="m.item_id + ':' + m.field">
              {{ route.action === 'needs_info' ? '补件要求' : '待核实的补件建议' }} · {{ m.message }}
            </p>
            <p v-if="aiCodes.length">待核实 · {{ aiCodes.join('、') }}</p>
            <details v-if="explanation && !explanation.includes('已隔离') && !explanation.includes('同时判定高风险')">
              <summary>查看模型原文（待核实）</summary>
              {{ explanation }}
            </details>
            <p v-if="explanation?.includes('已隔离') || explanation?.includes('同时判定高风险')" class="notice">
              {{ explanation }}
            </p>
            <small>模型可能误判，请以原始明细和制度条款为准。</small>
          </div>
        </template>
        <details v-for="p in related" :key="p.id">
          <summary>
            <BookOpenText />{{ p.title }} <small>{{ p.id }}</small>
          </summary>
          {{ p.text }}
        </details>
      </div>
      <div
        v-if="
          row.status === 'pending_human_review' &&
          user.role === row.approval_role &&
          user.id !== claim.employee_id
        "
        class="card block"
      >
        <h3>{{ user.role === 'MANAGER' ? '部门初审' : '人工复核' }}</h3>
        <p v-if="user.role === 'MANAGER'">
          通过后移交{{ total(row) > 10000 ? '财务负责人' : '财务人员' }}终审。
        </p>
        <textarea
          maxlength="500"
          v-model="comment"
          placeholder="审批意见对申请人可见，驳回时必填"
          rows="3"
        ></textarea>
        <div class="actions">
          <button class="btn" @click="process('request_info')" :disabled="busy">退回补件</button>
          <button class="btn danger" @click="process('reject')" :disabled="busy"><X />驳回</button>
          <button class="btn primary" @click="process('approve')" :disabled="busy">
            <Check />通过审批
          </button>
        </div>
      </div>
      <div class="card block">
        <div class="rowhead">
          <h3><History />审计记录</h3>
          <button class="link" :disabled="checking" @click="check"><ShieldCheck />校验审计链</button>
        </div>
        <div v-if="user.role === 'FINANCE' && route" class="calc">
          <button class="link" @click="inspect">读取 Agent 检查点</button>
          <p v-if="checkpoint">
            {{ checkpoint.storage }} · {{ checkpoint.count }} 个检查点 · {{ checkpoint.thread }}
          </p>
        </div>
        <div v-if="verify" :class="verify.startsWith('校验通过') ? 'success' : 'notice'">
          {{ verify }}
        </div>
        <button v-if="error" class="link" @click="audit">加载失败，重试</button>
        <div v-for="e in events" :key="e.seq" class="event">
          <b
            >{{ e.payload.reviewer_role ? roleNames[e.payload.reviewer_role] : titles[e.event_type] }}
            {{
              e.payload.next_role
                ? '→ ' + roleNames[e.payload.next_role]
                : labels[e.payload.to_status || '']
            }}</b
          ><small
            >{{ localTime(e.created_at) }} ·
            {{
              e.actor === 'system' ? '系统' : e.actor === 'employee' ? claim.employee_id : e.actor
            }}</small
          >
          <p v-if="e.payload.comment">{{ e.payload.comment }}</p>
          <details>
            <summary>查看事件哈希</summary>
            {{ e.event_hash }}
          </details>
        </div>
      </div>
    </template>
  </ElDrawer>
</template>

<style scoped>
.receipt-facts{border:1px solid #dce6f0;border-radius:10px;padding:12px 14px;margin:12px 0;background:#f7faff;font-size:14px;line-height:1.65;color:#385471}
.receipt-facts b{color:#143859;display:block;margin-bottom:4px}
.receipt-facts small{color:#62758b}
</style>
