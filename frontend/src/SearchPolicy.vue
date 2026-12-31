<script setup lang="ts">
import { ref, watch } from 'vue'
import { Sparkles } from 'lucide-vue-next'
import { api, fail } from './data'
const props = defineProps<{ query: string }>()
type Match = { mode: string; hits: { policy_id: string; title: string; text: string }[] }
const result = ref<Match>(),
  busy = ref(false)
watch(
  () => props.query,
  () => (result.value = undefined),
)
async function run() {
  const q = props.query
  busy.value = true
  try {
    const r = await api<Match>('/search?q=' + encodeURIComponent(q))
    if (props.query === q) result.value = r
  } catch (e) {
    fail(e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="card block semantic">
    <div class="rowhead">
      <h3><Sparkles />智能检索 · 相关条款</h3>
      <button :disabled="busy || !query.trim()" @click="run" class="btn primary">
        {{ busy ? '正在检索…' : '智能检索' }}
      </button>
    </div>
    <p v-if="!result">
      在上方输入问题，例如“出差住两晚能报多少”，点击智能检索。下方同时保留关键词匹配结果。
    </p>
    <template v-else>
      <p>
        {{
          result.mode === 'hybrid'
            ? 'BM25 与本地向量检索融合排序'
            : result.mode === 'bm25_fallback'
              ? '向量模型不可用，本次使用 BM25'
              : '本次使用 BM25'
        }}
        · {{ result.hits.length }} 条
      </p>
      <details v-for="(p, i) in result.hits" :key="p.policy_id" :open="i === 0">
        <summary>
          {{ i + 1 }}　{{ p.title }}　<small>{{ p.policy_id }}</small>
        </summary>
        {{ p.text }}
      </details>
    </template>
  </div>
</template>

