<template>
  <el-table :data="files" size="small" empty-text="暂无文件">
    <el-table-column label="文件" min-width="200">
      <template #default="{ row }">
        {{ row.fileName }}
        <el-tag v-if="row.current" type="success" size="small" effect="plain" style="margin-left: 6px">当前有效版本</el-tag>
        <el-tag v-else type="info" size="small" effect="plain" style="margin-left: 6px">历史版本</el-tag>
        <el-tooltip v-if="row.missingReason" content="文件缺失，待补齐"><el-tag type="danger" size="small" style="margin-left: 4px">文件缺失</el-tag></el-tooltip>
      </template>
    </el-table-column>
    <el-table-column label="来源" width="90">
      <template #default="{ row }">{{ row.source === 'generated' ? '系统生成' : '上传' }}</template>
    </el-table-column>
    <el-table-column label="大小" width="100">
      <template #default="{ row }">{{ (row.sizeBytes / 1024).toFixed(0) }} KB</template>
    </el-table-column>
    <el-table-column label="生效时间" width="160">
      <template #default="{ row }">{{ fmt(row.effectiveAt) }}</template>
    </el-table-column>
    <el-table-column label="操作" width="170">
      <template #default="{ row }">
        <el-button link type="primary" size="small" @click="$emit('preview', row)"
                   :disabled="!isDocx(row)">预览</el-button>
        <el-button link type="primary" size="small" @click="$emit('download', row)">下载</el-button>
        <el-popconfirm title="删除文件可能使进度回退，确定删除？" @confirm="$emit('remove', row)">
          <template #reference>
            <el-button link type="danger" size="small">删除</el-button>
          </template>
        </el-popconfirm>
      </template>
    </el-table-column>
  </el-table>
</template>

<script setup lang="ts">
import type { FileItem } from '../api'

defineProps<{ files: FileItem[] }>()
defineEmits(['preview', 'download', 'remove'])

function fmt(t?: string) {
  return t ? String(t).replace('T', ' ').substring(0, 19) : ''
}
function isDocx(f: FileItem) {
  return (f.fileName || '').toLowerCase().endsWith('.docx') || (f.mime || '').includes('wordprocessingml')
}
</script>
