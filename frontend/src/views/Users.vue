<template>
  <el-card>
    <el-table :data="items">
      <el-table-column prop="id" label="ID" width="70" />
      <el-table-column prop="username" label="用户名" width="140" />
      <el-table-column prop="displayName" label="姓名" width="140" />
      <el-table-column prop="role" label="角色" width="180">
        <template #default="{ row }">{{ roleLabel(row.role) }}</template>
      </el-table-column>
      <el-table-column prop="orgName" label="组织" min-width="160" />
    </el-table>
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import client from '../api/client'
import type { ApiError } from '../api/client'
import { ElMessage } from 'element-plus'

const items = ref<any[]>([])

function roleLabel(r: string) {
  return {
    ADMIN: '系统管理员',
    CUSTOMER_MANAGER: '客户经理',
    SOLUTION_MANAGER: '解决方案经理',
    PROJECT_MANAGER: '项目经理'
  }[r] || r
}

onMounted(async () => {
  try {
    const r = await client.get('/users')
    items.value = r.data
  } catch (e) {
    const err = e as ApiError
    if (err.status !== 403) {
      ElMessage.error(err.message || '加载失败')
    }
  }
})
</script>
