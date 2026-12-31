<template>
  <div v-if="d">
    <el-card class="head">
      <div class="head-row">
        <div>
          <h3 style="margin: 0">{{ d.enterprise?.name }}</h3>
          <span class="sub">{{ d.policy?.name }} ｜ 调研日期：{{ d.surveyDate || '—' }}
            ｜ 现有系统：{{ d.existingSystem || '—' }}</span>
        </div>
        <StatusTag :status="d.status" :conclusion="d.conclusion" />
      </div>
      <el-steps :active="stepIndex" align-center style="margin-top: 16px">
        <el-step title="初筛" />
        <el-step title="深度访谈" />
        <el-step title="解决方案" />
        <el-step title="申报书" />
      </el-steps>
    </el-card>

    <el-alert v-if="d.conclusionEffective === 'PASS_ON'" type="warning" :closable="false"
              title="初筛结论为“暂不跟进”，流程已终止，仅可查看初筛信息" style="margin-top: 12px" />

    <el-card style="margin-top: 12px">
      <el-tabs v-model="tab">
        <!-- ===== 初筛 ===== -->
        <el-tab-pane label="初筛" name="screening">
          <el-upload :show-file-list="false" accept=".doc,.docx" :before-upload="f => uploadScreening(f)">
            <el-button type="primary">上传初筛调研表（doc/docx，≤20MB）</el-button>
          </el-upload>
          <TaskBanner v-if="activeTask" :task="activeTask" @retry="retryTask" />
          <el-alert v-if="screenErrors.length" type="warning" :closable="false" style="margin-top: 12px"
                    :title="`AI 识别完成：共 ${screenFieldCount} 个字段，${screenErrors.length} 条错误`">
            <div v-for="e in screenErrors" :key="e.field">· {{ e.label }}：{{ e.reason }}</div>
          </el-alert>
          <el-form label-width="110px" style="margin-top: 16px; max-width: 640px">
            <el-form-item label="企业名称"><el-input v-model="form.name" /></el-form-item>
            <el-form-item label="注册地址"><el-input v-model="form.address" /></el-form-item>
            <el-form-item label="员工人数"><el-input v-model="form.employees" /></el-form-item>
            <el-form-item label="年产值区间"><el-input v-model="form.yearOutput" /></el-form-item>
            <el-form-item label="行业类型"><el-input v-model="form.industry" /></el-form-item>
            <el-form-item label="调研日期"><el-input v-model="form.surveyDate" placeholder="yyyy-MM-dd" /></el-form-item>
            <el-form-item label="数字化阶段"><el-input v-model="form.digitalStage" /></el-form-item>
            <el-form-item label="改造意愿度"><el-input v-model="form.willingness" /></el-form-item>
            <el-form-item label="现有数字化系统"><el-input v-model="form.systems" /></el-form-item>
            <el-form-item label="优先级"><el-input v-model="form.priority" /></el-form-item>
            <el-form-item label="初筛结论">
              <el-radio-group v-model="form.conclusion">
                <el-radio value="约深度访谈">约深度访谈</el-radio>
                <el-radio value="暂不跟进">暂不跟进</el-radio>
              </el-radio-group>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="saveScreening">保存修正结果</el-button>
              <span class="hint">AI 识别结果均可人工修正，保存后覆盖 AI 值并留痕</span>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <!-- ===== 深度访谈 ===== -->
        <el-tab-pane label="深度访谈" name="interview" :disabled="d.conclusionEffective === 'PASS_ON'">
          <el-space wrap>
            <el-upload :show-file-list="false" accept=".xlsx" :before-upload="f => uploadSurvey(f)">
              <el-button type="primary">上传评测调研表（xlsx，≤20MB）</el-button>
            </el-upload>
            <el-button type="success" :disabled="!d.latestSurvey" @click="genReport">生成诊断报告</el-button>
          </el-space>
          <TaskBanner v-if="activeTask" :task="activeTask" @retry="retryTask" />
          <el-descriptions v-if="d.latestSurvey" :column="3" border style="margin-top: 16px" title="评测得分">
            <el-descriptions-item label="总分">{{ d.latestSurvey.totalScore }}</el-descriptions-item>
            <el-descriptions-item label="等级">{{ d.latestSurvey.level }}</el-descriptions-item>
            <el-descriptions-item label="规则版本">{{ d.latestSurvey.ruleVersion }}</el-descriptions-item>
            <el-descriptions-item v-for="dim in dims" :key="dim.code" :label="dim.name">
              {{ dim.score }} / {{ dim.fullScore }}
            </el-descriptions-item>
          </el-descriptions>
          <h4 style="margin-top: 16px">诊断报告文件</h4>
          <FileTable :files="d.stages.interview?.filter(f => f.kind === 'report') || []"
                     @preview="preview" @download="download" @remove="remove" />
        </el-tab-pane>

        <!-- ===== 解决方案 ===== -->
        <el-tab-pane label="解决方案" name="solution" :disabled="d.conclusionEffective === 'PASS_ON'">
          <el-space wrap>
            <el-tooltip :disabled="d.canGenerateSolution" content="需完成深度访谈且诊断等级低于二级">
              <el-button type="success" :disabled="!d.canGenerateSolution" @click="genSolution">智能生成方案</el-button>
            </el-tooltip>
            <el-upload :show-file-list="false" accept=".doc,.docx,.pdf" :before-upload="f => uploadSolution(f)">
              <el-button type="primary">上传方案（doc/docx/pdf，≤20MB）</el-button>
            </el-upload>
          </el-space>
          <TaskBanner v-if="activeTask" :task="activeTask" @retry="retryTask" />
          <h4 style="margin-top: 16px">方案文件</h4>
          <FileTable :files="d.stages.solution || []" @preview="preview" @download="download" @remove="remove" />
        </el-tab-pane>

        <!-- ===== 申报书 ===== -->
        <el-tab-pane label="申报书" name="declaration" :disabled="d.conclusionEffective === 'PASS_ON'">
          <el-form inline>
            <el-form-item label="统一社会信用代码">
              <el-input v-model="creditCode" style="width: 260px" placeholder="1–30 位字母或数字，必填" />
            </el-form-item>
            <el-form-item>
              <el-button @click="saveCredit">保存</el-button>
            </el-form-item>
          </el-form>
          <el-space wrap>
            <el-button type="success" :disabled="!d.canEnterDeclaration" @click="genDeclaration">
              系统填充 + AI 生成申报书
            </el-button>
            <el-upload :show-file-list="false" accept=".pdf,.doc,.docx,.ppt,.pptx"
                       :auto-upload="false" :on-change="onAttachSelect" :file-list="attachFiles">
              <el-button type="primary">添加附件（pdf/doc/docx/ppt/pptx，单个≤50MB）</el-button>
            </el-upload>
            <el-button :disabled="!attachFiles.length" @click="uploadAttach">
              上传 {{ attachFiles.length }} 个附件（上限 5 个，不含生成稿）
            </el-button>
          </el-space>
          <TaskBanner v-if="activeTask" :task="activeTask" @retry="retryTask" />
          <h4 style="margin-top: 16px">申报书文件（生成稿与附件）</h4>
          <FileTable :files="d.stages.declaration || []" @preview="preview" @download="download" @remove="remove" />
        </el-tab-pane>
      </el-tabs>
    </el-card>

    <el-dialog v-model="previewVisible" title="文档预览" width="80%" top="4vh">
      <div ref="previewBox" class="preview-box" v-loading="previewLoading"></div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { api, type EpDetail, type FileItem, type Task } from '../api'
import type { ApiError } from '../api/client'
import { ElMessage, ElMessageBox } from 'element-plus'
import StatusTag from '../components/StatusTag.vue'
import FileTable from '../components/FileTable.vue'
import TaskBanner from '../components/TaskBanner.vue'
import { renderAsync } from 'docx-preview'

const route = useRoute()
const epId = Number(route.params.id)
const d = ref<EpDetail | null>(null)
const tab = ref('screening')
const activeTask = ref<Task | null>(null)
const form = ref<any>({})
const screenErrors = ref<any[]>([])
const screenFieldCount = ref(0)
const creditCode = ref('')
const attachFiles = ref<any[]>([])
const previewVisible = ref(false)
const previewLoading = ref(false)
const previewBox = ref<HTMLElement>()

const dims = computed(() => d.value?.latestSurvey?.detail?.dims || [])
const stepIndex = computed(() => {
  switch (d.value?.status) {
    case 'DECLARED': return 4
    case 'TO_DECLARATION': return 3
    case 'TO_SOLUTION': return 2
    case 'TO_INTERVIEW': return 1
    default: return 0
  }
})

async function load() {
  const r = await api.epDetail(epId)
  d.value = r.data
  creditCode.value = d.value.enterprise?.creditCode || ''
  const extract = d.value.screeningExtract
  if (extract?.fields) {
    form.value = { ...extract.fields }
    screenErrors.value = extract.errors || []
    screenFieldCount.value = Object.keys(extract.fields).length
  }
}

// ---- 上传与任务 ----
async function uploadScreening(file: File) {
  await runWithTask(() => api.uploadScreening(epId, file))
  return false
}
async function uploadSurvey(file: File) {
  await runWithTask(() => api.uploadSurvey(epId, file))
  return false
}
async function uploadSolution(file: File) {
  try {
    await api.uploadSolution(epId, file)
    ElMessage.success('方案已上传')
    await load()
  } catch (e) { showErr(e) }
  return false
}

function onAttachSelect(file: any) {
  attachFiles.value.push(file.raw)
  return false
}

async function uploadAttach() {
  if (attachFiles.value.length > 5) {
    ElMessage.error('文件数量已达上限，不可再传（最多 5 个附件）')
    return
  }
  try {
    await api.uploadDeclarationFiles(epId, attachFiles.value)
    ElMessage.success('附件上传成功')
    attachFiles.value = []
    await load()
  } catch (e) { showErr(e) }
}

async function runWithTask(call: () => Promise<any>) {
  try {
    const r = await call()
    activeTask.value = { id: r.data.taskId, status: 'pending', progress: 0 } as Task
    pollTask(r.data.taskId)
  } catch (e) { showErr(e) }
}

let timer: any = null
async function pollTask(id: number) {
  clearTimeout(timer)
  try {
    const r = await api.task(id)
    activeTask.value = r.data
    if (r.data.status === 'pending' || r.data.status === 'running') {
      timer = setTimeout(() => pollTask(id), 2000)
    } else if (r.data.status === 'succeeded') {
      ElMessage.success('任务完成')
      activeTask.value = null
      await load()
    } else if (r.data.status === 'failed') {
      // 失败原因可回看：Banner 展示错误码与原因 + 重试按钮
    }
  } catch (e) { /* 轮询失败静默重试 */ }
}

async function retryTask() {
  if (!activeTask.value) return
  try {
    const r = await api.retryTask(activeTask.value.id)
    ElMessage.success('已重新提交')
    activeTask.value = { id: r.data.taskId, status: 'pending', progress: 0 } as Task
    pollTask(r.data.taskId)
  } catch (e) { showErr(e) }
}

// ---- 各环节动作 ----
async function saveScreening() {
  try {
    await api.applyScreening(epId, form.value)
    ElMessage.success('初筛信息已保存')
    await load()
  } catch (e) { showErr(e) }
}

async function genReport() {
  await runWithTask(() => api.generateReport(epId))
}
async function genSolution() {
  await runWithTask(() => api.generateSolution(epId))
}
async function genDeclaration() {
  await runWithTask(() => api.generateDeclaration(epId))
}

async function saveCredit() {
  try {
    await ElMessageBox.confirm(
      '统一社会信用代码会回写企业主档，并影响该企业所有关联项目与已生成的申报材料，请确认是否继续？',
      '保存信用代码', { type: 'warning' })
    await api.setCreditCode(epId, creditCode.value)
    ElMessage.success('已保存')
    await load()
  } catch (e) { if ((e as any) !== 'cancel') showErr(e) }
}

// ---- 文件 ----
async function download(f: FileItem) {
  window.open(api.fileUrl(epId, f.id), '_blank')
}

async function preview(f: FileItem) {
  previewVisible.value = true
  previewLoading.value = true
  try {
    const resp = await fetch(api.fileUrl(epId, f.id, true))
    const blob = await resp.blob()
    previewBox.value!.innerHTML = ''
    await renderAsync(blob, previewBox.value)
  } catch (e) {
    ElMessage.error('预览失败，请下载后查看')
  } finally {
    previewLoading.value = false
  }
}

async function remove(f: FileItem) {
  try {
    await api.deleteFile(epId, f.id)
    ElMessage.success('已删除；进度将按剩余有效文件自动推导')
    await load()
  } catch (e) { showErr(e) }
}

function showErr(e: unknown) {
  const err = e as ApiError
  if (err.status === 200 || err.code === 'AI_SCOPE_UNSUPPORTED') return
  const extra = err.detail?.reason === 'NO_REPORT' ? '（请先完成深度访谈生成诊断报告）' : ''
  ElMessage.error((err.message || '操作失败') + extra)
}

onMounted(load)
</script>

<style scoped>
.head-row { display: flex; justify-content: space-between; align-items: center; }
.sub { color: #909399; font-size: 13px; }
.hint { color: #c0c4cc; font-size: 12px; margin-left: 12px; }
.preview-box { max-height: 70vh; overflow: auto; }
</style>
