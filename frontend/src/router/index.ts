import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/login', component: () => import('../views/Login.vue') },
    {
      path: '/',
      component: () => import('../layouts/MainLayout.vue'),
      children: [
        { path: '', redirect: '/dashboard' },
        { path: 'dashboard', component: () => import('../views/Dashboard.vue') },
        { path: 'enterprises', component: () => import('../views/Enterprises.vue') },
        { path: 'enterprises/:id', component: () => import('../views/EnterpriseDetail.vue') },
        { path: 'policies', component: () => import('../views/PolicyProjects.vue') },
        { path: 'assistant', component: () => import('../views/Assistant.vue') },
        { path: 'knowledge', component: () => import('../views/Knowledge.vue') },
        { path: 'users', component: () => import('../views/Users.vue') }
      ]
    }
  ]
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.path === '/login') return true
  if (!auth.loaded) {
    await auth.fetchMe()
  }
  if (!auth.user) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  return true
})

export default router
