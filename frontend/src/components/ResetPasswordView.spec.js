import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import ResetPasswordView from './ResetPasswordView.vue'
import api from '../api'

vi.mock('../api', () => ({ default: { post: vi.fn() } }))

describe('reset password page', () => {
  let wrapper
  beforeEach(() => vi.resetAllMocks())
  afterEach(() => wrapper.unmount())

  const open = async (path) => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [{ path: '/reset-password', component: ResetPasswordView }]
    })
    await router.push(path)
    wrapper = mount(ResetPasswordView, { attachTo: document.body, global: { plugins: [router] } })
  }
  const submit = async (password, confirm = password) => {
    await wrapper.get('#reset-new-password').setValue(password)
    await wrapper.get('#reset-confirm-password').setValue(confirm)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
  }

  it.each(['/reset-password', '/reset-password?token=', '/reset-password?token=a&token=b'])(
    'shows an invalid-link notice and no form for %s', async (path) => {
      await open(path)
      expect(wrapper.get('[role="alert"]').text()).toContain('重設連結無效')
      expect(wrapper.find('form').exists()).toBe(false)
    })

  it('sends the token from the link with the new password, then offers the login page', async () => {
    api.post.mockResolvedValue({ data: { success: true } })
    await open('/reset-password?token=abc123')
    await submit('new-password')

    expect(api.post).toHaveBeenCalledExactlyOnceWith('/auth/reset-password', { token: 'abc123', newPassword: 'new-password' })
    expect(wrapper.get('[role="status"]').text()).toContain('密碼已重設')
    expect(wrapper.get('[role="status"] a').attributes('href')).toBe('/')
    expect(wrapper.find('form').exists()).toBe(false)
  })

  it('refuses a short or mismatched password without calling the server and focuses the field', async () => {
    await open('/reset-password?token=abc123')
    await submit('short')
    expect(wrapper.get('#reset-new-password-error').text()).toBe('密碼長度至少需 8 碼')
    expect(document.activeElement.id).toBe('reset-new-password')

    await submit('new-password', 'other-password')
    expect(wrapper.get('#reset-confirm-password-error').text()).toBe('兩次輸入的新密碼不一致')
    expect(document.activeElement.id).toBe('reset-confirm-password')
    expect(api.post).not.toHaveBeenCalled()
  })

  it('shows the reason when the link has expired or was already used, and clears it on the next attempt', async () => {
    api.post.mockRejectedValueOnce({ response: { status: 400, data: { message: '重設連結無效或已過期' } } })
    await open('/reset-password?token=expired')
    await submit('new-password')
    expect(wrapper.get('[role="alert"]').text()).toBe('重設連結無效或已過期')
    expect(wrapper.find('[role="status"]').exists()).toBe(false)

    api.post.mockResolvedValueOnce({ data: { success: true } })
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[role="alert"]').exists()).toBe(false)
    expect(wrapper.get('[role="status"]').text()).toContain('密碼已重設')
  })

  it('sends once when the form is submitted twice', async () => {
    let finish
    api.post.mockReturnValue(new Promise((resolve) => { finish = resolve }))
    await open('/reset-password?token=abc123')
    await submit('new-password')
    expect(wrapper.get('button[type="submit"]').attributes('disabled')).toBeDefined()
    await wrapper.get('form').trigger('submit')
    finish({ data: { success: true } })
    await flushPromises()
    expect(api.post).toHaveBeenCalledTimes(1)
  })
})
