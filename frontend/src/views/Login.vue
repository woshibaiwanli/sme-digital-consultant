<template>
  <div class="login-page">
    <el-card class="login-card">
      <h2>中小企业数字化转型咨询助手</h2>
      <p class="sub">（演示环境 · 数据均为虚构）</p>
      <el-form @submit.prevent="submit">
        <el-form-item>
          <el-input v-model="username" placeholder="用户名" data-test="username" />
        </el-form-item>
        <el-form-item>
          <el-input v-model="password" type="password" placeholder="密码" show-password />
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="loading" style="width: 100%">
          登 录
        </el-button>
      </el-form>
      <el-alert v-if="errMsg" :title="errMsg" type="error" style="margin-top: 12px" :closable="false" />
      <p class="hint">演示账号：admin/admin123 · wangmgr/wang123 · lisol/li123 · zhangpm/zhang123</p>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import type { ApiError } from '../api/client'

const username = ref('')
const password = ref('')
const loading = ref(false)
const errMsg = ref('')
const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

async function submit() {
  loading.value = true
  errMsg.value = ''
  try {
    await auth.login(username.value, password.value)
    router.push((route.query.redirect as string) || '/enterprises')
  } catch (e) {
    const err = e as ApiError
    errMsg.value = err.code === 'AUTH_LOGIN_FAILED' ? '用户名或密码错误' : (err.message || '登录失败')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page { height: 100%; display: flex; align-items: center; justify-content: center; background: #f0f2f5; }
.login-card { width: 380px; }
.sub { color: #909399; font-size: 12px; margin-top: -8px; }
.hint { color: #c0c4cc; font-size: 12px; margin-top: 16px; }
h2 { margin-bottom: 4px; }
</style>
