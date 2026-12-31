<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import { api, fail } from './data'
import { Image as ImageIcon } from 'lucide-vue-next'
type Info = { id: string; item_id: string; revision: number }
const props = defineProps<{ path: string }>()
const files = ref<Info[]>([]),
  preview = ref(''),
  selected = ref(''),
  dialog = ref<HTMLDialogElement>()
const base = props.path + '/receipts'
onMounted(async () => {
  try {
    files.value = await api<Info[]>(base)
  } catch (e) {
    fail(e)
  }
})
function release() {
  if (preview.value) URL.revokeObjectURL(preview.value)
  preview.value = ''
}
onUnmounted(release)
async function open(f: Info) {
  try {
    const res = await fetch('/api' + base + '/' + f.id, {
      headers: { Authorization: 'Bearer ' + sessionStorage.getItem('cg-token') },
    })
    if (!res.ok) throw new Error('附件读取失败，请刷新或重新登录')
    const blob = await res.blob()
    if (!dialog.value) return
    release()
    preview.value = URL.createObjectURL(blob)
    selected.value = '明细 ' + f.item_id + ' · ' + (f.revision ? '补件版本 ' + f.revision : '首次提交')
    dialog.value.showModal()
  } catch (e) {
    fail(e)
  }
}
</script>
<template>
  <div v-if="files.length" class="card block">
    <h3><ImageIcon />票据附件</h3>
    <button v-for="f in files" :key="f.id" class="btn wide" @click="open(f)">
      查看明细 {{ f.item_id }} · {{ f.revision ? '补件版本 ' + f.revision : '首次提交' }}
    </button>
    <dialog ref="dialog" @close="release" class="receipt-dialog">
      <div class="rowhead">
        <b>{{ selected }}</b
        ><button class="btn" @click="dialog?.close()">关闭预览</button>
      </div>
      <img :src="preview || undefined" alt="票据原图" />
    </dialog>
  </div>
</template>
