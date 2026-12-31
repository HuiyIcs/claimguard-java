<script setup lang="ts">
import { computed, ref } from 'vue'
import { Bell, ChevronRight, MailOpen, Mail, Inbox, Search } from 'lucide-vue-next'
import { localTime, type Notice } from './data'
const props = defineProps<{ messages: Notice[]; finance: boolean }>()
const emit = defineEmits<{ read: [Notice] }>()
const onlyUnread = ref(false)
const query = ref('')
const limit = ref(12)
const unread = computed(() => props.messages.filter(m => m.unread).length)
const filtered = computed(() => props.messages.filter(m => (!onlyUnread.value || m.unread)
  && (m.claim_id + m.title).toLowerCase().includes(query.value.trim().toLowerCase())))
</script>
<template>
  <section class="inbox-view">
    <div class="head">
      <span class="tile color0"><Bell /></span>
      <div><h2>{{ finance ? '待办提醒' : '报销动态' }}</h2>
        <p>{{ finance ? '只显示当前由你所在岗位处理的单据，移交后自动移出。' : '每条消息对应一次处理记录，点击可查看单据的最新进度。' }}</p>
      </div>
    </div>
    <div class="card">
      <div class="tools">
        <div class="switch">
          <button :aria-pressed="!onlyUnread" @click="onlyUnread = false">全部 {{ messages.length }}</button>
          <button :aria-pressed="onlyUnread" @click="onlyUnread = true">未读 {{ unread }}</button>
        </div>
        <div class="field search"><Search /><input v-model="query" placeholder="搜索单号或消息" /></div>
      </div>
      <button v-for="message in filtered.slice(0,limit)" :key="message.id" class="mail-row"
              :class="{ unread: message.unread }" @click="emit('read', message)">
        <span class="envelope"><Mail v-if="message.unread" /><MailOpen v-else /></span>
        <span class="subject"><b>{{ message.title }}</b><small>{{ message.claim_id }}</small></span>
        <span class="stamp">{{ localTime(message.created_at) }}</span>
        <ChevronRight />
      </button>
      <div v-if="!filtered.length" class="empty"><Inbox /><b>{{ query ? '没有匹配的消息' : onlyUnread ? '未读消息已清空' : '暂时没有消息' }}</b></div>
      <button v-if="filtered.length > limit" class="more link" @click="limit += 12">加载更多</button>
    </div>
  </section>
</template>
<style scoped>
.inbox-view {max-width:1080px;margin:auto}
.head,.tools,.switch,.mail-row,.envelope {display:flex;align-items:center}
.head {gap:16px;margin:5px 0 22px}
.head p{margin:5px 0 0;font-size:14px;color:#637690}
.tools {justify-content:space-between;gap:14px;flex-wrap:wrap;padding:20px}
.switch {padding:4px;border-radius:10px;background:#eff3fa}
.switch button {font-size:14px;border-radius:7px;padding:7px 15px;color:#526780}
.switch [aria-pressed=true] {color:#185bc4;background:white;box-shadow:0 2px 6px #152b5012;font-weight:600}
.mail-row{gap:18px;padding:18px 22px;border-top:1px solid var(--line);width:100%;text-align:left;color:#73849b}
.envelope{position:relative;justify-content:center;flex:none;border-radius:12px;width:42px;height:42px;background:#f1f4f8}
.subject{display:grid;gap:6px;margin-right:auto;min-width:0;overflow-wrap:anywhere}
.subject b{font-size:15px;font-weight:500;color:#425778}
.subject small,.stamp{font-size:13px;color:#647790}
.unread .envelope{background:#e4efff;color:#2266df}
.unread .envelope:after{content:'';position:absolute;right:0;top:0;width:9px;height:9px;border:2px solid white;border-radius:50%;background:#2266df}
.unread .subject b{font-weight:650;color:#142e52}
.mail-row:hover{background:#f7faff}
.more{display:block;margin:18px auto}
@media(max-width:640px){
  .head{align-items:flex-start;gap:10px}.head p{font-size:13px}
  .tools{padding:14px}.tools .search{width:100%}
  .mail-row{display:grid;grid-template-columns:auto minmax(0,1fr) auto;gap:6px 12px;padding:15px 13px}
  .envelope{grid-row:span 2;width:36px;height:36px}.stamp{grid-column:2;font-size:12px}
  .mail-row>svg{grid-column:3;grid-row:1/3}.subject b{font-size:14px}
}
</style>
