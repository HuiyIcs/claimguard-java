<script setup lang="ts">
import { ref, computed } from 'vue'
import { FileImage, ScanText, Trash2 } from 'lucide-vue-next'
import { api, type Item } from './data'
const props = defineProps<{ item: Item }>()
const busy = ref(false),
  text = ref(''),
  warning = ref('')
const clean = computed(() => text.value.normalize('NFKC').replace(/[ \t]/g, ''))
const number = computed(
  () =>
    clean.value.match(
      /(?:发票号码|收据编号|票据编号|编号|号码|invoice(?:no\.?)?|receipt(?:no\.?)?)[:#-]?([A-Z0-9-]{4,64})/i,
    )?.[1],
)
const amount = computed(() =>
  clean.value
    .match(/(?:价税合计|金额|合计|total|人民币|¥)[:¥￥元]*(\d[\d,]*\.\d{2})/i)?.[1]
    ?.replaceAll(',', ''),
)
function clear() {
  props.item.picture = undefined
  text.value = ''
  warning.value = ''
}
function choose(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  input.value = ''
  clear()
  if (file.size > 2097152 || !['image/jpeg', 'image/png'].includes(file.type)) {
    warning.value = '请选择 2 MB 以内的 PNG 或 JPEG 照片'
    return
  }
  const reader = new FileReader()
  reader.onload = () => {
    props.item.picture = String(reader.result)
  }
  reader.onerror = () => (warning.value = '读取失败，请重新选择')
  reader.readAsDataURL(file)
}
async function scan() {
  busy.value = true
  warning.value = ''
  try {
    const result = await api<{ text: string }>('/ocr', { content: props.item.picture?.split(',')[1] })
    text.value = result.text
    if (!text.value) warning.value = '没有识别到文字，请手动填写或更换清晰图片。'
  } catch {
    warning.value = '本机识别暂不可用，原图仍可提交，请手动填写。'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <div class="receipt">
    <label v-if="!item.picture" class="drop"
      ><FileImage />添加票据图片 <small>PNG / JPG · 单张 ≤ 2 MB</small
      ><input type="file" accept="image/jpeg,image/png" @change="choose" aria-label="上传票据"
    /></label>
    <template v-else>
      <div class="receipt-tools">
        <img :src="item.picture" alt="已选票据" />
        <button class="btn" type="button" :disabled="busy" @click="scan">
          <ScanText />{{ busy ? '识别中…' : '识别票据' }}
        </button>
        <button class="link danger" type="button" :disabled="busy" @click="clear"><Trash2 />移除</button>
      </div>
      <template v-if="text">
        <p>请核对原图，再点选要填入的字段。</p>
        <div class="receipt-tools">
          <button v-if="number" type="button" class="link" @click="item.receipt_id = number">
            填入编号 {{ number }}
          </button>
          <button v-if="amount" type="button" class="link" @click="item.amount = Number(amount)">
            填入金额 ¥{{ amount }}
          </button>
        </div>
        <details :open="!number && !amount">
          <summary>识别原文</summary>
          <pre>{{ text }}</pre>
        </details>
      </template>
    </template>
    <p v-if="warning" class="notice">{{ warning }}</p>
  </div>
</template>
