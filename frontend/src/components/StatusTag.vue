<template>
  <div class="status-tag">
    <el-tag :type="tagType" effect="plain">{{ label }}</el-tag>
    <el-tag v-if="passedOn" type="info" effect="plain" style="margin-left: 4px">暂不跟进</el-tag>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { STATUS_LABELS } from '../api'

const props = defineProps<{ status: string; conclusion?: string }>()

const label = computed(() => STATUS_LABELS[props.status] || props.status)
const tagType = computed(() => {
  switch (props.status) {
    case 'DECLARED': return 'success'
    case 'TO_DECLARATION': return 'primary'
    case 'TO_SOLUTION': return 'warning'
    case 'TO_INTERVIEW': return 'warning'
    default: return 'info'
  }
})
const passedOn = computed(() => props.conclusion === 'PASS_ON')
</script>
