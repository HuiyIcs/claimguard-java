<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch, defineAsyncComponent } from 'vue'
import {
  Bell,
  LayoutDashboard,
  FilePlus2,
  Files,
  BookOpenText,
  LogOut,
  CalendarDays,
  RefreshCw,
  ChevronRight,
  ArrowRight,
  Plus,
  Wallet,
  Clock3,
  CheckCircle2,
  FileClock,
  ClipboardCheck,
  Search,
  Inbox,
  Menu,
  PanelLeftClose,
  PanelLeftOpen,
  ClipboardList,
  FileSearch,
  ArrowLeft,
  TriangleAlert,
  Users,
  Activity,
} from 'lucide-vue-next'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  api,
  fail,
  labels,
  money,
  total,
  title,
  cats,
  localTime,
  type Row,
  roleNames,
  type User,
  type Notice,
  type Policy,
} from './data'
import Login from './Login.vue'
import Scene from './Scene.vue'
import ReviewScene from './ReviewScene.vue'
import ClaimForm from './ClaimForm.vue'
import Details from './Details.vue'
import Directory from './Directory.vue'
import NoticeCenter from './NoticeCenter.vue'
import Monitor from './Monitor.vue'
import SearchPolicy from './SearchPolicy.vue'
const notices = ref<Notice[]>([])
const inboxError = ref(false)
const unread = computed(() => notices.value.filter(n => n.unread).length)
const revision = ref<Row>()
const tick = ref(0)
const ExpenseChart = defineAsyncComponent(() => import('./ExpenseChart.vue'))
const user = ref<User>(),
  rows = ref<Row[]>([]),
  policies = ref<Policy[]>([])
const page = ref('home'),
  filter = ref(''),
  query = ref(''),
  current = ref(1),
  mobile = ref(false),
  fold = ref(false),
  ready = ref(false)
const pending = ref(false),
  disconnected = ref(false),
  selected = ref<Row>(),
  dirty = ref(false)
const finance = computed(() => user.value?.role !== 'EMPLOYEE')
const admin = computed(() => user.value?.role === 'ADMIN')
const monitor = { id: 'monitor', name: '模型监控', icon: Activity }
const handbook = { id: 'policies', name: '制度手册', icon: BookOpenText }
const nav = computed(() =>
  admin.value
    ? [{ id: 'accounts', name: '账号管理', icon: Users }, monitor, handbook]
    : [
        { id: 'home', name: finance.value ? '审核概览' : '报销概览', icon: LayoutDashboard },
        finance.value
          ? { id: 'queue', name: '审核队列', icon: ClipboardList }
          : { id: 'new', name: revision.value?.status === 'withdrawn' ? '修改申请' : revision.value ? '补充材料' : '新建报销', icon: FilePlus2 },
        { id: 'all', name: finance.value ? '全部单据' : '我的单据', icon: Files },
        { id: 'notices', name: '消息中心', icon: Bell },
        handbook,
        ...(['FINANCE', 'DIRECTOR'].includes(user.value?.role || '') ? [monitor] : []),
      ],
)
const heading = computed(() => nav.value.find((v) => v.id === page.value)?.name)
const open = (r: Row) => ['received', 'pending_human_review'].includes(r.status)
const approved = (r: Row) => ['auto_approved', 'approved'].includes(r.status)
const queue = computed(() =>
  rows.value.filter((r) =>
    !finance.value
      ? open(r)
      : r.status === 'received'
        ? user.value?.role === 'FINANCE'
        : r.status === 'pending_human_review' && r.approval_role === user.value?.role,
  ),
)
const demo = document.documentElement.dataset.demo === 'true'
const day = new Date().toLocaleDateString('zh-CN', {
  year: 'numeric',
  month: 'long',
  day: 'numeric',
  weekday: 'long',
})
const activeRows = computed(() => rows.value.filter(r => r.status !== 'withdrawn'))
const metrics = computed(() => {
  const rs = activeRows.value
  const count = (s: string) => rs.filter((r) => r.status === s).length
  return [
    {
      label: finance.value ? '申请总金额' : '累计报销申请',
      value: money(rs.reduce((n, r) => n + total(r), 0)),
      icon: Wallet,
      key: '',
    },
    finance.value
      ? { label: '待审核', value: count('received'), icon: FileSearch, key: 'received' }
      : { label: '审核中', value: queue.value.length, icon: Clock3, key: 'open' },
    finance.value
      ? {
          label: '待人工复核',
          value: count('pending_human_review'),
          icon: FileClock,
          key: 'pending_human_review',
        }
      : { label: '待补件', value: count('needs_info'), icon: FileClock, key: 'needs_info' },
    { label: '已通过', value: rs.filter(approved).length, icon: CheckCircle2, key: 'pass' },
  ]
})
const home = computed(() => page.value === 'home')
const work = computed(() => page.value === 'queue' || (home.value && finance.value))
const list = computed(() => {
  const a = work.value ? queue.value : rows.value
  return a.filter(
    (r) =>
      (!filter.value ||
        (filter.value === 'pass'
          ? approved(r)
          : filter.value === 'open'
            ? open(r)
            : r.status === filter.value)) &&
      [
        title(r),
        r.claim.employee_id,
        r.claim.claim_id,
        r.claim.department,
        ...r.claim.items.map((i) => i.vendor),
      ]
        .join(' ')
        .toLowerCase()
        .includes(query.value.trim().toLowerCase()),
  )
})
const limit = computed(() => (home.value ? 5 : 8))
const visible = computed(() =>
  list.value.slice((current.value - 1) * limit.value, current.value * limit.value),
)
watch([query, filter], () => (current.value = 1), { flush: 'sync' })
watch(
  list,
  () => (current.value = Math.min(current.value, Math.ceil(list.value.length / limit.value) || 1)),
)
const matches = computed(() =>
  policies.value.filter((p) =>
    (p.title + p.id + p.text).toLowerCase().includes(query.value.trim().toLowerCase()),
  ),
)
function clearFilters() {
  filter.value = ''
  query.value = ''
}
async function confirmLeave() {
  if (!dirty.value) return true
  return ElMessageBox.confirm('尚未提交的费用明细将被清空。', '离开填单页？', {
    confirmButtonText: '离开',
    cancelButtonText: '继续填写',
    closeOnHashChange: false,
  })
    .then(() => true)
    .catch(() => false)
}
// Store navigation only. Claim contents and permissions always come from the signed-in user's rows.
type View = {
  session: string
  index: number
  page: string
  query: string
  filter: string
  current: number
  detail?: string
  revision?: string
  scroll: number
}
const depth = ref(0)
const form = ref<InstanceType<typeof ClaimForm>>()
const details = ref<InstanceType<typeof Details>>()
const directory = ref<InstanceType<typeof Directory>>()
let session = ''
let asking = false
function saveView(push = false) {
  if (!user.value || !session) return
  if (push) depth.value++
  const view: View = {
    session, index: depth.value, page: page.value, query: query.value, filter: filter.value,
    current: current.value, detail: selected.value?.claim.claim_id,
    revision: revision.value?.claim.claim_id, scroll: window.scrollY,
  }
  const hash = '#' + [user.value.username, page.value, view.detail || view.revision]
    .filter((part): part is string => !!part).map(encodeURIComponent).join('/')
  if (push) history.pushState(view, '', hash)
  else history.replaceState(view, '', hash)
}
watch([query, filter, current], () => {
  if (session && history.state?.session === session && history.state.index === depth.value) saveView()
})
function restore(view: View) {
  const find = (id?: string) => rows.value.find(r => r.claim.claim_id === id)
  mobile.value = false
  dirty.value = false
  depth.value = view.index
  page.value = view.page
  filter.value = view.filter
  query.value = view.query
  current.value = Math.min(view.current, Math.ceil(list.value.length / limit.value) || 1)
  selected.value = find(view.detail)
  revision.value = find(view.revision)
  if (view.revision && !['needs_info', 'withdrawn'].includes(revision.value?.status || '')) {
    revision.value = undefined
    page.value = 'all'
    selected.value = find(view.revision)
  }
  nextTick(() => window.scrollTo(0, view.scroll))
}
function valid(view?: View) {
  return view && view.session === session && nav.value.some(n => n.id === view.page)
}
async function onHistory(event: PopStateEvent) {
  if (!user.value || !session) return
  const view = event.state as View
  // Ignore entries left behind by a signed-out account.
  if (!valid(view)) {
    saveView()
    return
  }
  const delta = depth.value - view.index
  if (!delta) return
  const preview = document.querySelector<HTMLDialogElement>('.receipt-dialog[open]')
  if (preview || mobile.value || directory.value?.show || details.value?.busy || form.value?.busy || asking) {
    preview?.close()
    mobile.value = false
    directory.value?.dismiss()
    history.go(delta)
    return
  }
  if (dirty.value) {
    asking = true
    const leave = await confirmLeave()
    asking = false
    if (!valid(view)) return
    if (!leave) {
      history.go(delta)
      return
    }
  }
  restore(view)
}
function back() {
  if (depth.value) history.back()
  else if (selected.value) {
    selected.value = undefined
    saveView()
  }
}
async function go(to: string, f = '', original?: Row) {
  mobile.value = false
  if (form.value?.busy || asking) return
  if (to === page.value && (to === 'new' || (filter.value === f && !query.value && current.value === 1))) return
  if (!(await confirmLeave())) return
  saveView()
  dirty.value = false
  selected.value = undefined
  revision.value = original
  page.value = to
  filter.value = f
  query.value = ''
  current.value = 1
  window.scrollTo(0, 0)
  saveView(true)
}
function openDetail(row: Row) {
  saveView()
  selected.value = row
  saveView(true)
}
function revise(row: Row) {
  go('new', '', row)
}
let generation = 0
async function refresh(notify = false) {
  if (!user.value) return
  const g = ++generation
  pending.value = true
  try {
    const [data, rules, messages] = await Promise.all([
      admin.value ? Promise.resolve([] as Row[]) : api<Row[]>('/claims'),
      api<Policy[]>('/policies'),
      admin.value ? Promise.resolve([] as Notice[]) : api<Notice[]>('/notices').catch(() => null),
    ])
    if (g !== generation) return
    inboxError.value = messages === null
    if (messages) notices.value = messages
    rows.value = data
    policies.value = rules
    disconnected.value = false
    if (selected.value)
      selected.value = data.find((r) => r.claim.claim_id === selected.value?.claim.claim_id)
    if (notify) {
      tick.value++
      ElMessage.success('已刷新工作台')
    }
  } catch (e) {
    if (g === generation) {
      disconnected.value = true
      fail(e)
    }
  } finally {
    if (g === generation) pending.value = false
  }
}
async function login(profile: User, resume = false) {
  user.value = profile
  page.value = admin.value ? 'accounts' : 'home'
  session = (resume && sessionStorage.getItem('cg-view')) || crypto.randomUUID()
  sessionStorage.setItem('cg-view', session)
  depth.value = 0
  const initial = history.state as View
  const returning = resume && valid(initial)
  if (!returning) saveView()
  await refresh()
  if (returning && valid(initial)) restore(initial)
}
function reset() {
  generation++
  session = ''
  depth.value = 0
  sessionStorage.removeItem('cg-view')
  history.replaceState(null, '', '#' + (user.value?.username || 'employee'))
  sessionStorage.removeItem('cg-token')
  user.value = undefined
  revision.value = undefined
  selected.value = undefined
  rows.value = []
  notices.value = []
  inboxError.value = false
  policies.value = []
  dirty.value = false
  mobile.value = false
  page.value = 'home'
  filter.value = ''
  query.value = ''
  current.value = 1
  pending.value = false
}
async function submit(row: Row) {
  dirty.value = false
  ElMessage.success('已提交，等待财务审核')
  // Replace the form so returning from the result cannot resubmit it.
  if (revision.value) {
    rows.value = rows.value.map(r => r.claim.claim_id === row.claim.claim_id ? row : r)
    back()
  } else {
    page.value = 'all'
    selected.value = row
    window.scrollTo(0, 0)
    saveView()
  }
  await refresh()
}
function beforeUnload(e: BeforeUnloadEvent) {
  if (dirty.value) {
    e.preventDefault()
    e.returnValue = true
  }
}
async function readNotice(message: Notice) {
  const currentSession = session
  try {
    if (message.unread) await api('/notices/' + message.id + '/read', {})
    if (currentSession !== session) return
    await refresh()
    if (currentSession !== session || page.value !== 'notices') return
    const row = rows.value.find(r => r.claim.claim_id === message.claim_id)
    if (row) openDetail(row)
    else ElMessage.info('单据已变更，请刷新列表')
  } catch (e) {
    fail(e)
    await refresh()
  }
}
let inboxTimer: number | undefined
async function revisit() {
  if (user.value && !pending.value && !selected.value && page.value !== 'new') await refresh()
}
onMounted(async () => {
  inboxTimer = window.setInterval(async () => {
    if (!user.value || admin.value || document.hidden || pending.value) return
    const before = generation
    try {
      const latest = await api<Notice[]>('/notices')
      if (generation === before) { notices.value = latest; inboxError.value = false }
    } catch { if (generation === before) inboxError.value = true }
  }, 30000)
  history.scrollRestoration = 'manual'
  window.addEventListener('popstate', onHistory)
  window.addEventListener('focus', revisit)
  window.addEventListener('expired', reset)
  window.addEventListener('beforeunload', beforeUnload)
  try {
    if (sessionStorage.getItem('cg-token')) await login(await api<User>('/me'), true)
  } catch (e) {
    fail(e)
  } finally {
    ready.value = true
  }
})
onUnmounted(() => {
  window.clearInterval(inboxTimer)
  window.removeEventListener('popstate', onHistory)
  window.removeEventListener('focus', revisit)
  window.removeEventListener('expired', reset)
  window.removeEventListener('beforeunload', beforeUnload)
})
</script>
<template>
  <div v-if="!ready" class="empty">正在连接工作台…</div>
  <Login v-else-if="!user" @login="login" />
  <div v-else class="shell" :class="{ fold, mobileOpen: mobile }">
    <div v-if="mobile" class="shade" @click="mobile = false"></div>
    <aside>
      <div class="brand"><img src="/mark.svg" /><span>ClaimGuard</span></div>
      <div class="role-label">{{ roleNames[user.role] }}端</div>
      <nav>
        <button
          v-for="n in nav"
          :key="n.id"
          :class="{ chosen: page === n.id }"
          @click="go(n.id)"
          :title="n.name"
        >
          <component :is="n.icon" /><span>{{ n.name }}</span
          ><b v-if="n.id === 'queue' && queue.length">{{ queue.length }}</b>
          <b v-if="n.id === 'notices' && unread">{{ unread > 99 ? '99+' : unread }}</b>
        </button>
      </nav>
      <div class="user">
        <strong>{{ user.name.slice(-1) }}</strong>
        <div>
          <b>{{ user.name }}</b
          ><small>{{ user.department }} · {{ user.id }}</small>
        </div>
      </div>
      <button class="signout" title="退出登录" @click="confirmLeave().then((ok) => ok && reset())">
        <LogOut /><span>退出登录</span>
      </button>
    </aside>
    <main>
      <header>
        <button class="icon mobile" aria-label="打开导航" @click="mobile = true"><Menu /></button>
        <button class="icon desktop" aria-label="折叠导航" @click="fold = !fold">
          <PanelLeftOpen v-if="fold" /><PanelLeftClose v-else />
        </button>
        <button v-if="depth && !selected" class="nav-back" type="button" @click="back" aria-label="返回上一页">
          <ArrowLeft />返回
        </button>
        <span class="crumb-role">{{ roleNames[user.role] }}工作台</span><ChevronRight /><b>{{ heading }}</b>
        <div class="date">
          <span v-if="demo" class="demo-badge">本机演示</span><CalendarDays />{{ day }}
        </div>
        <button
          class="icon refresh"
          aria-label="刷新数据"
          title="刷新数据"
          @click="refresh(true)"
          :disabled="pending"
        >
          <RefreshCw :class="{ spin: pending }" />
        </button>
      </header>
      <div class="body">
        <div v-if="disconnected" class="notice">
          <TriangleAlert />未能获取最新数据，请检查后端连接。<button @click="refresh()">重新加载</button>
        </div>
        <div v-if="inboxError && page === 'notices'" class="notice">消息暂未更新。<button @click="refresh()">重试</button></div>
        <template v-if="home">
          <div class="hero" :class="{ finance }">
            <div>
              <h1>{{ finance ? roleNames[user.role] + '中心' : user.name + '，你好' }}</h1>
              <p>
                {{
                  finance
                    ? '当前有 ' + queue.length + ' 张单据等待处理，请核对费用明细与制度依据。'
                    : '你有 ' +
                      queue.length +
                      ' 张申请正在审核，' +
                      metrics[2].value +
                      ' 张等待补充材料。'
                }}
              </p>
              <button class="btn primary" @click="go(finance ? 'queue' : 'new')">
                <template v-if="finance">进入审核队列<ArrowRight /></template
                ><template v-else><Plus />新建报销</template>
              </button>
            </div>
            <ReviewScene v-if="finance" /><Scene v-else />
          </div>
          <div class="metrics">
            <button
              v-for="(m, i) in metrics"
              :key="m.label"
              class="card metric"
              @click="go('all', m.key)"
            >
              <span class="tile" :class="'color' + i"><component :is="m.icon" /></span>
              <div>
                {{ m.label }}<strong>{{ m.value }}<small v-if="i"> 张</small></strong>
              </div>
            </button>
          </div>
        </template>
        <Directory ref="directory" v-if="page === 'accounts'" :key="tick" :user="user" @expired="reset" />
        <NoticeCenter v-else-if="page === 'notices'" :messages="notices" :finance="finance" @read="readNotice" />
        <Monitor v-else-if="page === 'monitor'" :key="tick" />
        <div v-else-if="page === 'new'">
          <ClaimForm
            ref="form"
            :key="revision?.claim.claim_id"
            :original="revision"
            :user="user"
            :policies="policies"
            @dirty="dirty = $event"
            @submit="submit"
            @cancel="back"
          />
        </div>
        <div v-else-if="page === 'policies'">
          <div class="rowhead">
            <h2>报销制度手册</h2>
            <div class="field search">
              <Search /><input v-model="query" placeholder="搜索制度名称、编号或正文" />
            </div>
          </div>
          <SearchPolicy :query="query" />
          <h3 v-if="query.trim() && matches.length">关键词匹配 · {{ matches.length }} 条</h3>
          <div class="policies">
            <article v-for="p in matches" :key="p.id" class="card">
              <small>{{ p.id }}</small>
              <h3>{{ p.title }}</h3>
              <p>{{ p.text }}</p>
            </article>
          </div>
          <p v-if="!matches.length" style="margin:18px 0;color:#526785;font-size:14px">关键词匹配 · 0 条。没有条款包含完整输入，可缩短关键词或查看上方的智能检索结果。</p>
        </div>
        <div v-else :class="{ overview: home }">
          <div class="card table-card">
            <div class="rowhead">
              <h3>
                {{ home ? (finance ? '待办单据' : '最近申请') : heading
                }}<small v-if="!home">共 {{ list.length }} 张</small>
              </h3>
              <button v-if="home" class="link" @click="go(finance ? 'queue' : 'all')">
                查看全部<ArrowRight />
              </button>
              <button v-else-if="!finance" class="btn primary" @click="go('new')">
                <Plus />新建报销
              </button>
            </div>
            <div v-if="!home" class="filters">
              <div class="field search">
                <Search /><input
                  v-model="query"
                  placeholder="搜索事由、单号、商家或工号"
                  type="search"
                />
              </div>
              <select v-model="filter" aria-label="筛选状态">
                <option value="">全部状态</option>
                <template v-if="!work"
                  ><option value="open">审核中</option>
                  <option value="pass">所有通过</option></template
                >
                <option
                  v-for="k in work ? ['received', 'pending_human_review'] : Object.keys(labels)"
                  :value="k"
                  :key="k"
                >
                  {{ labels[k] }}
                </option>
              </select>
            </div>
            <div class="columns colhead">
              <span>报销事由 / 单号</span><span>{{ finance ? '申请人' : '提交时间' }}</span
              ><span>申请金额</span><span>状态</span><span></span>
            </div>
            <button
              class="columns record"
              v-for="r in visible"
              :key="r.claim.claim_id"
              @click="openDetail(r)"
            >
              <div class="subject">
                <span
                  class="tile"
                  :class="'color' + (Object.keys(cats).indexOf(r.claim.items[0].category) % 5)"
                  ><component :is="cats[r.claim.items[0].category][1]"
                /></span>
                <div>
                  <b>{{ title(r) }}</b
                  ><small>{{ r.claim.claim_id }}</small>
                </div>
              </div>
              <span class="secondary"
                >{{ finance ? r.claim.employee_id : localTime(r.created_at)
                }}<small v-if="finance">{{ r.claim.department }}</small></span
              >
              <strong>{{ money(total(r)) }}</strong
              ><span class="pill" :class="r.status">{{
                r.approval_role
                  ? {
                      MANAGER: '待部门审',
                      DIRECTOR: '待终审',
                      FINANCE: '待财务审',
                      EMPLOYEE: '待补件',
                      ADMIN: '待核对',
                    }[r.approval_role]
                  : r.reviewing ? '智能审核中' : labels[r.status]
              }}</span
              ><ChevronRight />
            </button>
            <div class="empty" v-if="!visible.length">
              <Inbox /><b>{{
                pending
                  ? '正在加载…'
                  : query || filter
                    ? '没有符合条件的单据'
                    : work
                      ? '暂时没有待办单据'
                      : '还没有报销记录'
              }}</b>
              <button v-if="query || filter" class="link" @click="clearFilters">清空筛选</button>
              <button v-else-if="!finance" class="link" @click="go('new')">
                填写第一张报销单<ArrowRight />
              </button>
              <button v-else-if="work" class="link" @click="go('all')">
                查看全部单据<ArrowRight />
              </button>
            </div>
            <div class="pages" v-if="!home && list.length > limit">
              <button :disabled="current === 1" @click="current--"><ArrowLeft /></button> {{ current }} /
              {{ Math.ceil(list.length / limit) }}
              <button :disabled="current * limit >= list.length" @click="current++">
                <ArrowRight />
              </button>
            </div>
          </div>
          <ExpenseChart v-if="home" :rows="activeRows" />
        </div>
      </div>
    </main>
    <Details
      ref="details"
      v-if="selected"
      :key="selected.claim.claim_id"
      :row="selected"
      :finance="finance"
      :user="user"
      @revise="revise"
      :policies="policies"
      @close="back"
      @refresh="refresh()"
    />
  </div>
</template>

