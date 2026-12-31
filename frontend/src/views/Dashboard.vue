<template>
  <div>
    <el-card class="filter">
      <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD"
                      start-placeholder="开始日期" end-placeholder="结束日期" :clearable="false" />
      <el-select v-model="type" style="width: 160px; margin-left: 12px">
        <el-option label="全部类型" value="全部" />
        <el-option label="数转" value="数转" />
      </el-select>
      <el-button type="primary" style="margin-left: 12px" @click="load">查询</el-button>
      <span class="tip">默认当年 1 月 1 日至今；范围上限 1 年</span>
    </el-card>

    <el-row :gutter="16">
      <el-col :span="12">
        <el-card header="业务流程转化进度">
          <div ref="funnelRef" class="chart"></div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card header="数字化等级分布">
          <div ref="levelRef" class="chart"></div>
        </el-card>
      </el-col>
    </el-row>
    <el-row :gutter="16" style="margin-top: 16px">
      <el-col :span="12">
        <el-card header="跟进数据趋势">
          <div ref="trendRef" class="chart"></div>
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card header="完成申报书周期分布">
          <div ref="cycleRef" class="chart"></div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import * as echarts from 'echarts'
import { api } from '../api'
import type { ApiError } from '../api/client'
import { ElMessage } from 'element-plus'

const range = ref<[string, string]>([
  `${new Date().getFullYear()}-01-01`,
  new Date().toISOString().substring(0, 10)
])
const type = ref('数转')

const funnelRef = ref<HTMLElement>()
const levelRef = ref<HTMLElement>()
const trendRef = ref<HTMLElement>()
const cycleRef = ref<HTMLElement>()

function fmtNum(n: number | null | undefined): string {
  if (n === null || n === undefined) return '—'
  const r = Math.round(n * 100) / 100
  return Number.isInteger(r) ? String(r) : r.toFixed(2)
}

async function load() {
  const params: any = { start: range.value?.[0], end: range.value?.[1], type: type.value }
  try {
    // 漏斗
    const funnel = (await api.funnel(params)).data
    const layers = ['初筛（进闸总数）', '其中约深度访谈', '已生成诊断报告', '已生成/上传方案', '已生成/上传申报书']
    const values = [funnel.screening, funnel.interviewGate, funnel.interview, funnel.solution, funnel.declaration]
    const retentions = ['—', fmtNum(funnel.retentionInterview) + '%', fmtNum(funnel.retentionSolution) + '%', fmtNum(funnel.retentionDeclaration) + '%']
    echarts.init(funnelRef.value!).setOption({
      tooltip: { trigger: 'axis', formatter: (ps: any) => `${ps[0].name}<br/>数量：${ps[0].value}<br/>${retentions[ps[0].dataIndex] !== '—' ? '留存率：' + retentions[ps[0].dataIndex] : ''}` },
      grid: { left: 60, right: 20, top: 20, bottom: 30 },
      xAxis: { type: 'category', data: layers, axisLabel: { interval: 0, fontSize: 11 } },
      yAxis: { type: 'value' },
      series: [{ type: 'bar', data: values, itemStyle: { color: '#409eff' },
        label: { show: true, position: 'top' } }]
    }, true)

    // 等级分布
    const levels = (await api.levels(params)).data
    echarts.init(levelRef.value!).setOption({
      tooltip: { trigger: 'item', formatter: (p: any) => `${p.name}：${p.value}（${fmtNum(p.percent)}%）` },
      legend: { bottom: 0 },
      series: [{
        type: 'pie', radius: ['45%', '70%'],
        data: [
          { name: '一级', value: levels['一级'] || 0 },
          { name: '二级', value: levels['二级'] || 0 },
          { name: '三级', value: levels['三级'] || 0 },
          { name: '四级', value: levels['四级'] || 0 },
          { name: '无等级', value: levels.none || 0 }
        ],
        label: { formatter: '{b}：{c}' }
      }]
    }, true)

    // 趋势
    const trend = (await api.trend(params)).data
    const buckets = trend.series.map((s: any) => s.bucket)
    echarts.init(trendRef.value!).setOption({
      tooltip: { trigger: 'axis' },
      legend: { bottom: 0 },
      grid: { left: 50, right: 20, top: 20, bottom: 50 },
      xAxis: { type: 'category', data: buckets },
      yAxis: { type: 'value' },
      series: [
        { name: '新增企业', type: trend.monthly ? 'bar' : 'line', data: trend.series.map((s: any) => s.added) },
        { name: '初筛提交', type: trend.monthly ? 'bar' : 'line', data: trend.series.map((s: any) => s.screened) }
      ]
    }, true)

    // 周期
    const cycle = (await api.cycle(params)).data
    const labels = ['0-7天', '7-15天', '15-30天', '30-60天', '60-90天', '90-120天', '>120天']
    echarts.init(cycleRef.value!).setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: 50, right: 20, top: 20, bottom: 30 },
      xAxis: { type: 'category', data: labels, axisLabel: { interval: 0 } },
      yAxis: { type: 'value' },
      series: [{ type: 'bar', data: labels.map(l => cycle[l] || 0), itemStyle: { color: '#67c23a' },
        label: { show: true, position: 'top' } }]
    }, true)
  } catch (e) {
    const err = e as ApiError
    ElMessage.error(err.code === 'DATE_RANGE_EXCEEDED' ? (err.message || '日期范围超过 1 年')
      : (err.message || '看板加载失败'))
  }
}

onMounted(load)
</script>

<style scoped>
.filter { margin-bottom: 16px; }
.chart { height: 320px; }
.tip { margin-left: 16px; color: #909399; font-size: 12px; }
</style>
