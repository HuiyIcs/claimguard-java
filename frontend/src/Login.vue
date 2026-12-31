<script setup lang="ts">
import { ref } from 'vue'
import {
  ArrowRight,
  BriefcaseBusiness,
  UserRound,
  LockKeyhole,
  Eye,
  EyeOff,
  ShieldCheck,
} from 'lucide-vue-next'
import { api, fail, type User } from './data'
import Scene from './Scene.vue'
const emit = defineEmits<{ login: [User] }>()
const demo = document.documentElement.dataset.demo === 'true'
const presetHash = location.hash.split('/')[0]
const account = ref(''),
  password = ref(''),
  visible = ref(false),
  loading = ref(false)
function preset(f: boolean) {
  account.value = f ? 'finance' : 'employee'
  password.value = f ? 'Review-2026' : 'Claim-2026'
  visible.value = false
}
const demos = [
  ['employee', '员工 · 林晓', 'Claim-2026'],
  ['finance', '财务审核 · 陈清', 'Review-2026'],
  ['manager', '研发部主管 · 方宁', 'Manager-2026'],
  ['director', '财务负责人 · 周芮', 'Director-2026'],
  ['admin', '系统管理员', 'Admin-2026'],
  ['colleague', '市场部员工 · 周远', 'Other-2026'],
  ['marketing', '市场部主管 · 叶楠', 'Market-2026'],
]
function choose(id: string) {
  const a = demos.find((r) => r[0] === id)
  if (a) {
    account.value = a[0]
    password.value = a[2]
    visible.value = false
  }
}
if (demo) choose(demos.find((r) => '#' + r[0] === presetHash)?.[0] || 'employee')
async function login() {
  loading.value = true
  try {
    const result = await api<{ token: string; profile: User }>('/login', {
      username: account.value.trim(),
      password: password.value,
    })
    sessionStorage.setItem('cg-token', result.token)
    emit('login', result.profile)
  } catch (e) {
    fail(e)
  } finally {
    loading.value = false
  }
}
</script>
<template>
  <div class="login">
    <div class="poster">
      <div class="brand"><img src="/mark.svg" />ClaimGuard</div>
      <div class="pitch">
        <div class="kicker">EXPENSE MANAGEMENT</div>
        <h1>每一笔费用，<br />都有据可查。</h1>
        <p>从员工提交到财务复核，清晰记录报销全过程。</p>
        <Scene />
      </div>
      <span class="secure"><ShieldCheck :size="17" /> 角色权限控制　·　操作全程留痕</span>
    </div>
    <div class="entry">
      <form @submit.prevent="login">
        <div class="brand mobile"><img src="/mark.svg" />ClaimGuard</div>
        <h2>登录工作台</h2>
        <p>{{ demo ? '选择本机演示身份，体验对应的工作流程。' : '请使用你的工作账号登录。' }}</p>
        <div v-if="demo" class="roles">
          <button type="button" :class="{ active: account === 'employee' }" @click="preset(false)">
            <UserRound />员工报销
          </button>
          <button type="button" :class="{ active: account === 'finance' }" @click="preset(true)">
            <BriefcaseBusiness />财务审核
          </button>
        </div>
        <label v-if="demo"
          >演示身份<select
            aria-label="演示身份"
            :value="account"
            @change="choose(($event.target as HTMLSelectElement).value)"
          >
            <option v-for="d in demos" :key="d[0]" :value="d[0]">{{ d[1] }}</option>
          </select></label
        >
        <label
          >工作账号
          <div class="field">
            <UserRound /><input
              required
              autocomplete="username"
              placeholder="请输入账号"
              v-model="account"
            /></div
        ></label>
        <label
          >登录密码
          <div class="field">
            <LockKeyhole /><input
              :type="visible ? 'text' : 'password'"
              required
              autocomplete="current-password"
              v-model="password"
              placeholder="请输入密码"
            />
            <button type="button" class="icon" aria-label="显示或隐藏密码" @click="visible = !visible">
              <Eye v-if="!visible" /><EyeOff v-else />
            </button></div
        ></label>
        <button class="btn primary wide" :disabled="loading">
          {{ loading ? '登录中…' : '进入工作台' }}<ArrowRight />
        </button>
        <small v-if="demo">本机演示环境 · 请使用虚构的单据与票据信息</small>
      </form>
    </div>
  </div>
</template>
