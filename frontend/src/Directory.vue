<script setup lang="ts">
import { ref, onMounted, computed } from 'vue'
import { ElDrawer, ElMessage } from 'element-plus'
import { UserPlus, Search, PencilLine, ShieldCheck } from 'lucide-vue-next'
import { api, fail, roleNames, type User } from './data'
const props = defineProps<{ user: User }>()
const emit = defineEmits<{ expired: [] }>()
type Gap = { role: User['role']; department: string; pending: number }
const gaps = ref<Gap[]>([])
const coverageLoaded = ref(false)
function replaceStaff(gap: Gap) {
  edit()
  item.value.role = gap.role
  item.value.department = gap.department || '财务部'
}
const users = ref<User[]>([]),
  query = ref(''),
  busy = ref(false),
  show = ref(false)
const initial = (): User => ({
  id: '',
  username: '',
  name: '',
  department: '',
  role: 'EMPLOYEE',
  revision: 0,
  active: true,
})
const item = ref(initial()),
  password = ref('')
const filtered = computed(() =>
  users.value.filter((u) =>
    [u.id, u.name, u.department, u.username, roleNames[u.role]]
      .join(' ')
      .toLowerCase()
      .includes(query.value.trim().toLowerCase()),
  ),
)
async function load() {
  try {
    coverageLoaded.value = false
    users.value = await api<User[]>('/admin/accounts')
    gaps.value = await api<Gap[]>('/admin/coverage')
    coverageLoaded.value = true
  } catch (e) {
    fail(e)
  }
}
function edit(u?: User) {
  item.value = u ? { ...u } : initial()
  password.value = ''
  show.value = true
}
async function save() {
  if (busy.value) return
  busy.value = true
  try {
    const u = item.value
    await api('/admin/accounts' + (u.id ? '/' + u.id : ''), { ...u, password: password.value })
    show.value = false
    if (u.id === props.user.id) {
      emit('expired')
      return
    }
    ElMessage.success('账号已保存')
    await load()
  } catch (e) {
    fail(e)
  } finally {
    busy.value = false
  }
}
function dismiss() {
  if (!busy.value) show.value = false
}
defineExpose({ show, dismiss })
onMounted(load)
</script>
<template>
  <div>
    <div class="rowhead">
      <h2>组织与账号</h2>
      <button class="btn primary" @click="edit()"><UserPlus />新增账号</button>
    </div>
    <p>维护成员的部门、角色和登录权限。修改后，该成员需要重新登录。</p>
    <section class="card block coverage">
      <div class="rowhead"><h3><ShieldCheck />审批岗位检查</h3><button class="link" @click="load">重新检查</button></div>
      <p v-if="!coverageLoaded">正在核对审批岗位，如加载失败可重新检查。</p>
      <p v-else-if="!gaps.length">当前待处理单据均有可用的审核人员。</p>
      <template v-else>
        <p>以下待办暂无合资格的处理人。可启用原岗位成员或新增接替人，原审批顺序保持不变。</p>
        <div v-for="g in gaps" :key="g.role + g.department" class="gap">
          <div><b>{{ g.department || '全公司' }} · {{ roleNames[g.role] }}</b><small>有 {{ g.pending }} 张申请等待处理</small></div>
          <button class="btn" @click="replaceStaff(g)">补配人员</button>
        </div>
      </template>
    </section>
    <div class="card block">
      <div class="rowhead">
        <h3>
          <ShieldCheck />成员目录 <small>{{ filtered.length }} 人</small>
        </h3>
        <div class="field search">
          <Search /><input placeholder="搜索成员、部门或角色" v-model="query" />
        </div>
      </div>
      <button v-for="u in filtered" :key="u.id" class="account-row" @click="edit(u)">
        <span class="tile color0">{{ u.name.slice(-1) }}</span>
        <div>
          <b>{{ u.name }}</b> <small>{{ u.username }}</small
          ><small>{{ u.id }}</small>
        </div>
        <div>
          {{ u.department }}<small>{{ roleNames[u.role] }}</small>
        </div>
        <span class="pill" :class="u.active ? 'approved' : 'rejected'">{{
          u.active ? '启用' : '停用'
        }}</span
        ><PencilLine />
      </button>
    </div>
    <ElDrawer v-model="show" :title="item.id ? '编辑账号' : '新增账号'" size="min(460px,100vw)">
      <form @submit.prevent="save">
        <label
          >登录名<input
            required
            pattern="[a-z][a-z0-9._\-]{2,47}"
            placeholder="小写字母开头，3–48 个字符"
            :disabled="!!item.id"
            v-model.trim="item.username"
        /></label>
        <label>姓名<input required maxlength="64" v-model.trim="item.name" /></label>
        <label
          >所在部门<input required maxlength="128" v-model.trim="item.department" list="departments"
        /></label>
        <datalist id="departments">
          <option v-for="d in [...new Set(users.map((u) => u.department))]" :key="d" :value="d" />
        </datalist>
        <label
          >权限角色<select v-model="item.role">
            <option v-for="(v, k) in roleNames" :value="k" :key="k">{{ v }}</option>
          </select></label
        >
        <label
          >账号状态<select v-model="item.active">
            <option :value="true">启用</option>
            <option :value="false">停用</option>
          </select></label
        >
        <label
          >{{ item.id ? '重置密码（留空保留原密码）' : '初始密码'
          }}<input
            :required="!item.id"
            minlength="8"
            maxlength="72"
            type="password"
            autocomplete="new-password"
            v-model="password"
            placeholder="至少 8 个字符"
        /></label>
        <button class="btn primary wide" :disabled="busy">保存账号</button>
      </form>
    </ElDrawer>
  </div>
</template>

<style scoped>
.coverage{margin-top:18px}
.coverage p{font-size:14px;margin:7px 0 0;color:#526680}
.gap{display:flex;align-items:center;justify-content:space-between;flex-wrap:wrap;gap:10px;margin-top:12px;background:#fff7e8;padding:14px 16px;border-radius:10px;color:#854710}
.gap small{display:block;margin-top:4px}
</style>
