<template>
  <el-alert v-if="task && (task.status === 'pending' || task.status === 'running')"
            type="info" :closable="false" style="margin-top: 12px">
    任务执行中：{{ task.stage || '排队中' }}（{{ task.progress }}%）—— 提交后可离开本页，稍后回来查看结果
  </el-alert>
  <el-alert v-else-if="task && task.status === 'failed'" type="error" :closable="false" style="margin-top: 12px">
    <div>任务失败（{{ task.errorCode || 'UNKNOWN' }}）：{{ task.errorMsg || '请稍后重试' }}</div>
    <div v-if="task.retryable" style="margin-top: 6px">
      <el-button size="small" type="danger" plain @click="$emit('retry')">重试</el-button>
    </div>
    <div v-else style="margin-top: 6px; color: #909399">该失败不支持重试，请按提示修正后重新操作</div>
  </el-alert>
</template>

<script setup lang="ts">
import type { Task } from '../api'

defineProps<{ task: Task }>()
defineEmits(['retry'])
</script>
