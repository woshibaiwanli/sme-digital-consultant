import { defineStore } from 'pinia'
import { api } from '../api'

export const useAuthStore = defineStore('auth', {
  state: () => ({
    user: null as any,
    loaded: false
  }),
  actions: {
    async fetchMe() {
      try {
        const r = await api.me()
        this.user = r.data
        this.loaded = true
      } catch (e) {
        this.user = null
        this.loaded = true
      }
    },
    async login(username: string, password: string) {
      const r = await api.login(username, password)
      this.user = r.data
      this.loaded = true
    },
    async logout() {
      try { await api.logout() } catch (e) { /* ignore */ }
      this.user = null
    }
  }
})
