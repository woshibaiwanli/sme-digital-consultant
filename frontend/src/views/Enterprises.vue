<template>
  <div>
    <el-card>
      <div class="toolbar">
        <el-select v-model="filterStatus" placeholder="状态" clearable style="width: 150px">
          <el-option v-for="(label, code) in STATUS_LABELS" :key="code" :label="label" :value="code" />
        </el-select>
        <el-input v-model="q" placeholder="企业名称 / 信用代码" clearable style="width: 220px" />
        <el-button type="primary" @click="load">查询</el-button>
        <el-button type="success" @click="createVisible = true">新增企业项目</el-button>
      </div>
      <el-table :data="items" v-loading="loading">
        <el-table-column prop="enterpriseName" label="企业名称" min-width="200" />
        <el-table-column prop="policyName" label="政策项目" min-width="160" />
        <el-table-column prop="industry" label="行业" width="100" />
        <el-table-column label="当前进度" width="140">
          <template #default="{ row }">
            <StatusTag :status="row.status" :conclusion="row.screeningConclusion" />
          </template>
        </el-table-column>
        <el-table-column prop="diagnosisLevel" label="诊断等级" width="90" />
        <el-table-column prop="surveyDate" label="调研日期" width="110" />
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" @click="$router.push(`/enterprises/${row.id}`)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination v-model:current-page="page" :page-size="size" :total="total"
                     layout="total, prev, pager, next" @current-change="load" style="margin-top: 12px" />
    </el-card>

    <el-dialog v-model="createVisible" title="新增企业项目" width="480">
      <el-form label-width="90px">
        <el-form-item label="企业名称">
          <el-input v-model="newName" placeholder="已存在同名企业则直接关联" />
        </el-form-item>
        <el-form-item label="政策项目">
          <el-select v-model="newPolicy" style="width: 100%">
            <el-option v-for="p in policies" :key="p.id" :label="p.name" :value="p.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!newName || !newPolicy" @click="create">创建</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, STATUS_LABELS, type EpListItem, type Policy } from '../api'
import type { ApiError } from '../api/client'
import { ElMessage } from 'element-plus'
import StatusTag from '../components/StatusTag.vue'

const items = ref<EpListItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const loading = ref(false)
const filterStatus = ref('')
const q = ref('')
const policies = ref<Policy[]>([])
const createVisible = ref(false)
const newName = ref('')
const newPolicy = ref<number>()
const router = useRouter()

async function load() {
  loading.value = true
  try {
    const r = await api.listEps({ status: filterStatus.value, q: q.value, page: page.value - 1, size: size.value })
    items.value = r.data.items
    total.value = Number(r.data.total)
  } finally {
    loading.value = false
  }
}

async function loadPolicies() {
  const r = await api.policies()
  policies.value = r.data
}

async function create() {
  try {
    const r = await api.createEp({ enterpriseName: newName.value, policyProjectId: newPolicy.value })
    createVisible.value = false
    newName.value = ''
    ElMessage.success('创建成功')
    router.push(`/enterprises/${r.data.id}`)
  } catch (e) {
    ElMessage.error((e as ApiError).message || '创建失败')
  }
}

onMounted(() => { load(); loadPolicies() })
</script>

<style scoped>
.toolbar { display: flex; gap: 12px; margin-bottom: 12px; }
</style>
