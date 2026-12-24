import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ChangePasswordPanel from './ChangePasswordPanel.vue'
import api from '../api'
import { createToasts, TOAST_KEY } from '../composables/toast'
import { useAuthStore } from '../stores/auth'

vi.mock('../api', () => ({ default: { post: vi.fn() } }))

describe('change password panel', () => {
  let wrapper, toast, auth
  beforeEach(() => {
    vi.resetAllMocks()
    localStorage.clear()
    const pinia = createPinia()
    setActivePinia(pinia)
    auth = useAuthStore()
    auth.setSession('old-token', 'seller@example.com', 'SELLER')
    toast = createToasts()
    wrapper = mount(ChangePasswordPanel, { global: { plugins: [pinia], provide: { [TOAST_KEY]: toast } } })
  })
  afterEach(() => wrapper.unmount())

  const submit = async () => {
    await wrapper.get('#current-password').setValue('old-password')
    await wrapper.get('#new-password').setValue('new-password')
    await wrapper.get('#confirm-password').setValue('new-password')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
  }

  it('continues the session with the new token, because the change revoked the old one', async () => {
    api.post.mockResolvedValue({ data: { data: { token: 'new-token', email: 'seller@example.com', role: 'SELLER' } } })
    await submit()
    expect(localStorage.getItem('accessToken')).toBe('new-token')
    expect(auth.token).toBe('new-token')
    expect(auth.role).toBe('SELLER')
    expect(wrapper.emitted('close')).toHaveLength(1)
  })

  it('keeps the current session when the change is refused', async () => {
    api.post.mockRejectedValue({ response: { status: 400, data: { message: '目前密碼錯誤' } } })
    await submit()
    expect(localStorage.getItem('accessToken')).toBe('old-token')
    expect(toast.items.map((item) => item.text)).toContain('目前密碼錯誤')
    expect(wrapper.emitted('close')).toBeUndefined()
  })
})
