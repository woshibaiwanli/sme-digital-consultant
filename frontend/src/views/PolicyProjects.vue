<template>
  <el-card>
    <div class="toolbar">
      <el-button type="success" @click="createVisible = true">新建政策项目</el-button>
    </div>
    <el-table :data="items">
      <el-table-column prop="code" label="编号" width="130" />
      <el-table-column prop="name" label="名称" min-width="200" />
      <el-table-column prop="type" label="类型" width="90" />
      <el-table-column prop="region" label="区域" width="140" />
      <el-table-column prop="startDate" label="开始日期" width="110" />
      <el-table-column prop="endDate" label="结束日期" width="110" />
      <el-table-column prop="description" label="说明" min-width="180" />
    </el-table>
  </el-card>

  <el-dialog v-model="createVisible" title="新建政策项目" width="520">
    <el-form label-width="80px">
      <el-form-item label="编号"><el-input v-model="form.code" /></el-form-item>
      <el-form-item label="名称"><el-input v-model="form.name" /></el-form-item>
      <el-form-item label="类型">
        <el-select v-model="form.type" style="width: 100%">
          <el-option label="数转" value="数转" />
        </el-select>
      </el-form-item>
      <el-form-item label="区域"><el-input v-model="form.region" /></el-form-item>
      <el-form-item label="说明"><el-input v-model="form.description" type="textarea" /></el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="createVisible = false">取消</el-button>
      <el-button type="primary" :disabled="!form.code || !form.name" @click="create">创建</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, type Policy } from '../api'
import type { ApiError } from '../api/client'
import { ElMessage } from 'element-plus'

const items = ref<Policy[]>([])
const createVisible = ref(false)
const form = ref<any>({ type: '数转' })

async function load() {
  const r = await api.policies()
  items.value = r.data
}

async function create() {
  try {
    await api.createPolicy(form.value)
    ElMessage.success('已创建')
    createVisible.value = false
    form.value = { type: '数转' }
    await load()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '创建失败')
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar { margin-bottom: 12px; }
</style>
