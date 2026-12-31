<template>
  <el-container class="layout">
    <el-aside width="200px" class="aside">
      <div class="logo">数字化咨询助手</div>
      <el-menu :default-active="$route.path" router background-color="#1d2530" text-color="#cfd8e3"
               active-text-color="#409eff" style="border-right: none;">
        <el-menu-item index="/dashboard">📊 数据看板</el-menu-item>
        <el-menu-item index="/enterprises">🏢 我的企业</el-menu-item>
        <el-menu-item index="/policies">📁 政策项目</el-menu-item>
        <el-menu-item index="/assistant">🤖 智能体助手</el-menu-item>
        <el-menu-item index="/knowledge">📚 知识库</el-menu-item>
        <el-menu-item v-if="auth.user?.role === 'ADMIN'" index="/users">👥 用户管理</el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="title">{{ pageTitle }}</div>
        <div class="user">
          <span>{{ auth.user?.displayName }}（{{ auth.user?.orgName }}）</span>
          <el-button link type="danger" @click="logout">退出</el-button>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const pageTitle = computed(() => {
  const map: Record<string, string> = {
    '/dashboard': '数据看板',
    '/enterprises': '我的企业',
    '/policies': '政策项目',
    '/assistant': '智能体助手',
    '/knowledge': '知识库',
    '/users': '用户管理'
  }
  if (route.path.startsWith('/enterprises/')) return '企业-项目详情'
  return map[route.path] || ''
})

async function logout() {
  await auth.logout()
  router.push('/login')
}
</script>

<style scoped>
.layout { height: 100%; }
.aside { background: #1d2530; }
.logo { color: #fff; font-size: 16px; font-weight: 600; padding: 18px 16px; }
.header { display: flex; justify-content: space-between; align-items: center;
  border-bottom: 1px solid #e4e7ed; background: #fff; }
.user { display: flex; gap: 12px; align-items: center; color: #606266; font-size: 14px; }
.main { background: #f5f7fa; }
.title { font-size: 16px; font-weight: 600; color: #303133; }
</style>
