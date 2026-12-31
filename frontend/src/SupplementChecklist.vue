<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ArrowRight, ClipboardList, CheckCircle2 } from 'lucide-vue-next'
import { api, type Feedback, type Item, type Material } from './data'

const props = defineProps<{ id: string; items: Item[]; editing?: boolean }>()
const emit = defineEmits<{ locate: [Material] }>()
const feedback = ref<Feedback>()
const failed = ref(false)
const filled = (m: Material) => {
  const value = props.items.find(i => i.item_id === m.item_id)?.[m.field]
  return !!String(value ?? '').trim() && (typeof value !== 'number' || value > 0)
}
async function load() {
  failed.value = false
  try {
    feedback.value = await api<Feedback>('/claims/' + encodeURIComponent(props.id) + '/feedback')
  } catch {
    failed.value = true
  }
}
onMounted(load)
</script>
<template>
  <section class="checklist" aria-label="补件清单">
    <h3><ClipboardList />补件清单</h3>
    <p v-if="failed">暂时无法读取补件要求。<button type="button" class="link" @click="load">重新加载</button></p>
    <p v-else-if="!feedback">正在读取补件要求…</p>
    <template v-else>
      <p v-if="feedback.comment" class="opinion"><b>审批意见</b>　{{ feedback.comment }}</p>
      <div v-for="m in feedback.materials" :key="m.item_id + ':' + m.field" class="material">
        <div>
          <small>{{ m.source === 'model' ? '智能审核提示' : '制度要求' }}</small>
          <p>{{ m.message }}</p>
        </div>
        <button v-if="editing" type="button" class="link" :class="{ filled: filled(m) }" @click="emit('locate', m)">
          <template v-if="filled(m)"><CheckCircle2 />已填写</template>
          <template v-else>去填写<ArrowRight /></template>
        </button>
      </div>
      <template v-if="!feedback.materials?.length">
        <p v-for="message in feedback.requirements" :key="message">{{ message }}</p>
      </template>
    </template>
  </section>
</template>
<style scoped>
.checklist {
  margin: 16px 0;
  background: #fffbf2;
  border: 1px solid #f4dfb6;
  border-radius: 12px;
  padding: 14px 16px;
  overflow-wrap: anywhere;
}
.checklist h3 { font-size: 15px; color: #835115 }
.checklist p { font-size: 14px; color: #453c30; line-height: 1.6; margin: 4px 0 0 }
.checklist .opinion { margin-top: 10px; white-space: pre-line }
.material { margin-top: 12px; padding-top: 10px; border-top: 1px solid #f2e5cb;
  display: flex; flex-wrap: wrap; align-items: center; gap: 10px }
.material > div { flex: 1 1 200px; min-width: 0 }
.material small { color: #94601a }
.material button { display: inline-flex; gap: 4px; align-items: center; padding: 6px 0 }
.material button.filled { color: #077960 }
</style>
