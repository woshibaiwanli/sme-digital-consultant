<template>
  <div>
    <el-card>
      <div class="toolbar">
        <el-input v-model="searchQ" placeholder="检索测试：输入关键词（如 设备联网 / 申报材料）"
                  style="width: 340px" clearable @keyup.enter="doSearch" />
        <el-button type="primary" :disabled="!searchQ" @click="doSearch">检索测试</el-button>
        <el-button type="success" @click="addVisible = true">新增知识文档</el-button>
        <span class="tip">文档入库后自动切块存储到 kb_document / kb_chunk，智能体 kb_search 工具与检索测试共用同一检索</span>
      </div>

      <el-alert v-if="searchDone" :closable="true" type="info" style="margin-bottom: 12px"
                :title="`检索「${lastQ}」命中 ${hits.length} 条`">
        <div v-for="h in hits" :key="h.chunkId" class="hit">
          <div class="hit-head">
            <b>{{ h.title }}</b>
            <el-tag size="small" effect="plain">{{ h.category || '通用' }}</el-tag>
            <span class="score">score {{ h.score }}</span>
          </div>
          <div class="hit-snippet">{{ h.snippet }}</div>
        </div>
        <div v-if="!hits.length" style="color: #909399">未命中：可换关键词，或先新增知识文档</div>
      </el-alert>

      <el-table :data="docs" v-loading="loading" empty-text="暂无知识文档">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="title" label="标题" min-width="220" />
        <el-table-column prop="category" label="分类" width="110" />
        <el-table-column label="来源" width="80">
          <template #default="{ row }">{{ row.source === 'FILE' ? '文件' : '录入' }}</template>
        </el-table-column>
        <el-table-column prop="chunkCount" label="切块数" width="80" />
        <el-table-column prop="status" label="状态" width="90" />
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-popconfirm title="删除后其切块一并删除，确定？" @confirm="remove(row)">
              <template #reference>
                <el-button link type="danger" size="small">删除</el-button>
              </template>
            </el-popconfirm>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="addVisible" title="新增知识文档" width="620">
      <el-tabs v-model="mode">
        <el-tab-pane label="手动录入" name="text">
          <el-form label-width="70px">
            <el-form-item label="标题"><el-input v-model="form.title" placeholder="如：2027年设备联网改造要求" /></el-form-item>
            <el-form-item label="分类"><el-input v-model="form.category" placeholder="如：政策 / 指标 / 流程（可空）" /></el-form-item>
            <el-form-item label="内容">
              <el-input v-model="form.content" type="textarea" :rows="8" placeholder="粘贴政策原文或说明文字，入库后自动切块" />
            </el-form-item>
          </el-form>
        </el-tab-pane>
        <el-tab-pane label="上传文件" name="file">
          <el-form label-width="70px">
            <el-form-item label="标题"><el-input v-model="form.title" placeholder="可留空，默认用文件名" /></el-form-item>
            <el-form-item label="分类"><el-input v-model="form.category" placeholder="可空" /></el-form-item>
            <el-form-item label="文件">
              <el-upload :auto-upload="false" :limit="1" accept=".txt,.md,.docx"
                         :file-list="fileList" :on-change="onFileChange" :on-remove="() => (pickedFile = null)">
                <el-button>选择 txt / md / docx 文件（≤10MB）</el-button>
              </el-upload>
            </el-form-item>
          </el-form>
        </el-tab-pane>
      </el-tabs>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitAdd">入库</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api } from '../api'
import type { ApiError } from '../api/client'
import { ElMessage } from 'element-plus'

const docs = ref<any[]>([])
const loading = ref(false)
const searchQ = ref('')
const lastQ = ref('')
const hits = ref<any[]>([])
const searchDone = ref(false)

const addVisible = ref(false)
const mode = ref('text')
const saving = ref(false)
const form = ref({ title: '', category: '', content: '' })
const pickedFile = ref<File | null>(null)
const fileList = ref<any[]>([])

function fmt(t?: string) {
  return t ? String(t).replace('T', ' ').substring(0, 19) : ''
}

async function load() {
  loading.value = true
  try {
    const r = await api.kbDocuments()
    docs.value = r.data
  } finally {
    loading.value = false
  }
}

async function doSearch() {
  const q = searchQ.value.trim()
  if (!q) return
  try {
    const r = await api.kbSearch(q, 5)
    lastQ.value = q
    hits.value = r.data.hits || []
    searchDone.value = true
  } catch (e) {
    ElMessage.error((e as ApiError).message || '检索失败')
  }
}

function onFileChange(file: any) {
  pickedFile.value = file.raw
  fileList.value = [file]
}

async function submitAdd() {
  saving.value = true
  try {
    if (mode.value === 'text') {
      if (!form.value.title.trim() || !form.value.content.trim()) {
        ElMessage.warning('请填写标题与内容')
        return
      }
      await api.kbAddText({ title: form.value.title, category: form.value.category, content: form.value.content })
    } else {
      if (!pickedFile.value) {
        ElMessage.warning('请选择文件')
        return
      }
      await api.kbUpload(pickedFile.value, form.value.title, form.value.category)
    }
    ElMessage.success('已入库并完成切块')
    addVisible.value = false
    form.value = { title: '', category: '', content: '' }
    pickedFile.value = null
    fileList.value = []
    await load()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '入库失败')
  } finally {
    saving.value = false
  }
}

async function remove(row: any) {
  try {
    await api.kbDelete(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error((e as ApiError).message || '删除失败')
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar { display: flex; gap: 10px; align-items: center; margin-bottom: 12px; flex-wrap: wrap; }
.tip { color: #909399; font-size: 12px; }
.hit { padding: 6px 0; border-bottom: 1px dashed #e4e7ed; }
.hit-head { display: flex; gap: 8px; align-items: center; }
.hit-head .score { color: #909399; font-size: 12px; margin-left: auto; }
.hit-snippet { color: #606266; font-size: 13px; margin-top: 4px; white-space: pre-wrap; }
</style>
