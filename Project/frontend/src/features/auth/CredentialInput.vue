<script setup lang="ts">
import { computed, ref } from 'vue'

const props = defineProps<{ kind?: 'username' | 'account' | 'password' }>()
const model = defineModel<string>({ required: true })
const field = ref<HTMLInputElement>()

function inputError(value: string) {
  if (props.kind === 'username') {
    if (/[^A-Za-z0-9_-]/.test(value)) return '账号只允许英文字母、数字、下划线和连字符'
    if (value.length > 32) return '账号最多 32 位'
  } else if (props.kind === 'account') {
    if (/[^\x21-\x7e]/.test(value)) return '请使用英文输入法输入账号，不支持空格或中文'
    if (value.length > 254) return '账号最多 254 位'
  } else {
    if (/[^\x20-\x7e]/.test(value)) return '密码只允许英文字母、数字、半角符号和空格'
    if (value.length > 72) return '密码最多 72 位'
  }
  return ''
}

function reject(input: HTMLInputElement, error: string) {
  input.setCustomValidity(error + '，请重新输入')
  input.reportValidity()
}

// 单行输入框会自动去掉换行符，先检查原始剪贴板文本。
function checkPaste(event: ClipboardEvent) {
  const error = inputError(event.clipboardData?.getData('text/plain') ?? '')
  if (!error) return
  event.preventDefault()
  reject(event.currentTarget as HTMLInputElement, error)
}

// 使用原生 v-model 等待输入法选词结束，拒绝整次非法编辑，不拼接删减后的密码。
const checked = computed({
  get: () => model.value,
  set(value: string) {
    const error = inputError(value)
    const input = field.value!
    if (error) {
      input.value = model.value
      reject(input, error)
      return
    }
    input.setCustomValidity('')
    model.value = value
  },
})
</script>

<template>
  <input ref="field" v-model="checked" @paste="checkPaste" autocapitalize="none" autocorrect="off" spellcheck="false">
</template>
