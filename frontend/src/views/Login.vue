<template>
  <div class="login-page">
    <section class="brand-panel">
      <div class="brand-top">
        <div class="brand-mark">
          <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.8"
               stroke-linecap="round" stroke-linejoin="round">
            <path d="M12 3l1.9 5.1L19 10l-5.1 1.9L12 17l-1.9-5.1L5 10l5.1-1.9L12 3z" />
            <path d="M19 15l.8 2.2L22 18l-2.2.8L19 21l-.8-2.2L16 18l2.2-.8L19 15z" />
          </svg>
        </div>
        <span class="brand-name">智改数转 · 咨询智能体</span>
      </div>

      <div class="brand-hero">
        <h1>把企业数字化转型咨询的<br />整条流程交给一个对话。</h1>
        <p>
          以 Agent 作为统一入口：查知识、建项目、处理初筛与评测、生成报告与申报书、看数据，
          都用一句话说明需求。
        </p>
      </div>

      <ul class="brand-points">
        <li>
          <span class="dot"></span>
          <div>
            <b>一个入口，全流程操作</b>
            <span>四步流程（初筛 → 深度访谈 → 解决方案 → 申报书）全部由智能体调用工具完成</span>
          </div>
        </li>
        <li>
          <span class="dot"></span>
          <div>
            <b>确定性计算，可追溯</b>
            <span>评分、状态、看板口径由代码计算；每一步推理与工具调用都落库可回看</span>
          </div>
        </li>
        <li>
          <span class="dot"></span>
          <div>
            <b>知识库与业务数据联动</b>
            <span>政策口径、评测指标、企业项目与看板数据统一检索与引用</span>
          </div>
        </li>
      </ul>

      <div class="brand-foot">面向中小企业数字化转型咨询团队 · 内部工作台</div>
    </section>

    <section class="form-panel">
      <div class="form-card">
        <div class="form-head">
          <h2>登录工作台</h2>
          <p>使用内部账号登录，进入你的智能体对话空间</p>
        </div>

        <form @submit.prevent="submit">
          <label class="field">
            <span class="field-label">用户名</span>
            <input v-model.trim="username" class="field-input" name="username" autocomplete="username"
                   placeholder="请输入用户名" data-test="username" :disabled="loading" />
          </label>
          <label class="field">
            <span class="field-label">密码</span>
            <input v-model="password" class="field-input" type="password" name="password"
                   autocomplete="current-password" placeholder="请输入密码" :disabled="loading" />
          </label>

          <div v-if="errMsg" class="form-error" role="alert">{{ errMsg }}</div>

          <button class="btn btn-primary submit-btn" type="submit" :disabled="loading">
            <span v-if="loading" class="spinner"></span>
            {{ loading ? '正在登录…' : '登 录' }}
          </button>
        </form>

        <div class="demo-box">
          <div class="demo-title">演示账号（点击填入）</div>
          <div class="demo-list">
            <button v-for="a in demoAccounts" :key="a.username" type="button" class="demo-item"
                    @click="fill(a.username, a.password)">
              <span class="demo-role">{{ a.role }}</span>
              <span class="demo-user">{{ a.username }}</span>
            </button>
          </div>
        </div>
      </div>
      <div class="copy">© {{ year }} 中小企业数字化转型咨询助手</div>
    </section>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import type { ApiError } from '../api/client'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const username = ref('')
const password = ref('')
const loading = ref(false)
const errMsg = ref('')
const year = new Date().getFullYear()

const demoAccounts = [
  { role: '项目经理', username: 'zhangpm', password: 'zhang123' },
  { role: '客户经理', username: 'wangmgr', password: 'wang123' },
  { role: '解决方案经理', username: 'lisol', password: 'li123' },
  { role: '系统管理员', username: 'admin', password: 'admin123' }
]

function fill(u: string, p: string) {
  username.value = u
  password.value = p
  errMsg.value = ''
}

async function submit() {
  if (!username.value || !password.value) {
    errMsg.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  errMsg.value = ''
  try {
    await auth.login(username.value, password.value)
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    router.push(redirect || '/')
  } catch (e) {
    const err = e as ApiError
    errMsg.value = err.code === 'AUTH_LOGIN_FAILED'
      ? '用户名或密码错误，请重新输入'
      : (err.message || '登录失败，请稍后重试')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100%;
  display: grid;
  grid-template-columns: minmax(420px, 1.08fr) minmax(420px, 1fr);
  background: #fff;
}

/* ---------------- 左侧品牌区 ---------------- */
.brand-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 48px 56px;
  color: #e2e8f0;
  background:
    radial-gradient(1200px 500px at -10% -10%, rgba(59, 130, 246, 0.35), transparent 60%),
    radial-gradient(900px 500px at 110% 110%, rgba(16, 185, 129, 0.22), transparent 55%),
    linear-gradient(150deg, #0b1220 0%, #101d36 55%, #0f2a4a 100%);
  overflow: hidden;
}
.brand-panel::after {
  content: '';
  position: absolute;
  inset: 0;
  background-image:
    linear-gradient(rgba(148, 163, 184, 0.08) 1px, transparent 1px),
    linear-gradient(90deg, rgba(148, 163, 184, 0.08) 1px, transparent 1px);
  background-size: 44px 44px;
  mask-image: radial-gradient(circle at 30% 30%, #000 0%, transparent 72%);
  pointer-events: none;
}
.brand-top {
  display: flex;
  align-items: center;
  gap: 10px;
  position: relative;
  z-index: 1;
}
.brand-mark {
  width: 38px;
  height: 38px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 11px;
  background: linear-gradient(135deg, #3b82f6, #1d4ed8);
  color: #fff;
  box-shadow: 0 10px 26px -10px rgba(59, 130, 246, 0.9);
}
.brand-name {
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.3px;
  color: #f1f5f9;
}
.brand-hero {
  margin-top: auto;
  position: relative;
  z-index: 1;
  max-width: 560px;
}
.brand-hero h1 {
  margin: 0 0 16px;
  font-size: 34px;
  line-height: 1.35;
  letter-spacing: 0.5px;
  color: #fff;
  font-weight: 650;
}
.brand-hero p {
  margin: 0;
  color: #b6c2d4;
  font-size: 14.5px;
  line-height: 1.8;
}
.brand-points {
  list-style: none;
  margin: 40px 0 0;
  padding: 0;
  display: grid;
  gap: 16px;
  position: relative;
  z-index: 1;
  max-width: 560px;
}
.brand-points li {
  display: flex;
  gap: 12px;
  align-items: flex-start;
}
.brand-points .dot {
  flex: 0 0 auto;
  width: 8px;
  height: 8px;
  margin-top: 7px;
  border-radius: 999px;
  background: #38bdf8;
  box-shadow: 0 0 0 4px rgba(56, 189, 248, 0.16);
}
.brand-points b {
  display: block;
  font-size: 13.5px;
  font-weight: 600;
  color: #e2e8f0;
  margin-bottom: 2px;
}
.brand-points span {
  font-size: 12.5px;
  color: #94a3b8;
  line-height: 1.6;
}
.brand-foot {
  margin-top: auto;
  padding-top: 36px;
  font-size: 12px;
  color: #7b8aa0;
  position: relative;
  z-index: 1;
}

/* ---------------- 右侧登录区 ---------------- */
.form-panel {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 32px;
  background: #fff;
}
.form-card {
  width: 100%;
  max-width: 380px;
}
.form-head h2 {
  margin: 0 0 6px;
  font-size: 24px;
  font-weight: 650;
  color: var(--ink-900);
}
.form-head p {
  margin: 0 0 28px;
  color: var(--ink-500);
  font-size: 13.5px;
}
.field {
  display: block;
  margin-bottom: 16px;
}
.field-label {
  display: block;
  margin-bottom: 6px;
  font-size: 13px;
  font-weight: 500;
  color: var(--ink-700);
}
.field-input {
  width: 100%;
  height: 42px;
  padding: 0 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  font-size: 14px;
  color: var(--ink-900);
  background: #fff;
  outline: none;
  transition: border-color 0.15s, box-shadow 0.15s;
}
.field-input::placeholder {
  color: var(--ink-400);
}
.field-input:focus {
  border-color: var(--brand-500);
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.15);
}
.field-input:disabled {
  background: #f8fafc;
}
.form-error {
  margin: 2px 0 14px;
  padding: 9px 12px;
  border-radius: 9px;
  background: var(--err-50);
  color: var(--err-600);
  font-size: 13px;
  border: 1px solid #fecaca;
}
.submit-btn {
  width: 100%;
  height: 42px;
  margin-top: 6px;
  font-size: 14px;
  font-weight: 600;
  border-radius: 10px;
}
.spinner {
  width: 14px;
  height: 14px;
  border: 2px solid rgba(255, 255, 255, 0.45);
  border-top-color: #fff;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}
.demo-box {
  margin-top: 26px;
  padding-top: 18px;
  border-top: 1px dashed var(--line);
}
.demo-title {
  font-size: 12px;
  color: var(--ink-400);
  margin-bottom: 8px;
}
.demo-list {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}
.demo-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 7px 10px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #f8fafc;
  cursor: pointer;
  transition: all 0.15s;
  text-align: left;
}
.demo-item:hover {
  border-color: var(--brand-500);
  background: var(--brand-50);
}
.demo-role {
  font-size: 12px;
  color: var(--ink-600);
}
.demo-user {
  font-size: 12px;
  color: var(--ink-400);
  font-family: var(--font-mono);
}
.copy {
  margin-top: 34px;
  color: var(--ink-400);
  font-size: 12px;
}

@media (max-width: 960px) {
  .login-page {
    grid-template-columns: 1fr;
  }
  .brand-panel {
    display: none;
  }
  .form-panel {
    min-height: 100vh;
  }
}
</style>
