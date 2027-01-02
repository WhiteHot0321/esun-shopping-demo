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
    wrapper = mount(ChangePasswordPanel, { attachTo: document.body, global: { plugins: [pinia], provide: { [TOAST_KEY]: toast } } })
  })
  afterEach(() => wrapper.unmount())

  const submit = async (current = 'old-password', next = 'new-password', confirm = next) => {
    await wrapper.get('#current-password').setValue(current)
    await wrapper.get('#new-password').setValue(next)
    await wrapper.get('#confirm-password').setValue(confirm)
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
    // only the field that was wrong is cleared
    expect(wrapper.get('#current-password').element.value).toBe('')
    expect(wrapper.get('#new-password').element.value).toBe('new-password')
    expect(document.activeElement.id).toBe('current-password')
  })

  it.each([
    ['', 'new-password', 'new-password', 'current-password', '請輸入目前密碼'],
    ['old-password', 'short', 'short', 'new-password', '密碼長度至少需 8 碼'],
    ['old-password', 'new-password', 'other-password', 'confirm-password', '兩次輸入的新密碼不一致']
  ])('refuses %j / %j / %j before calling the server and focuses %s', async (current, next, confirm, field, message) => {
    await submit(current, next, confirm)
    expect(wrapper.get(`#${field}-error`).text()).toBe(message)
    expect(wrapper.findAll('.field__error')).toHaveLength(1)
    expect(document.activeElement.id).toBe(field)
    expect(api.post).not.toHaveBeenCalled()
  })

  it('sends only the current and new password, once', async () => {
    let finish
    api.post.mockReturnValue(new Promise((resolve) => { finish = resolve }))
    await submit()
    await wrapper.get('form').trigger('submit')
    finish({ data: { data: { token: 'new-token', email: 'seller@example.com', role: 'SELLER' } } })
    await flushPromises()
    expect(api.post).toHaveBeenCalledExactlyOnceWith('/auth/change-password',
      { currentPassword: 'old-password', newPassword: 'new-password' })
  })
})
