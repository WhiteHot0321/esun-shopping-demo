import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import AuthPanel from './AuthPanel.vue'
import api from '../api'
import { createToasts, TOAST_KEY } from '../composables/toast'

vi.mock('../api', () => ({ default: { post: vi.fn() } }))

// Sign-in and registration are covered through the whole app in App.spec.js; this file covers "forgot password".
describe('forgot password', () => {
  let wrapper, toast
  const button = (text) => wrapper.findAll('button').find((item) => item.text() === text)
  const toasts = () => toast.items.map((item) => item.text)
  const submit = async (email) => {
    await wrapper.get('#forgot-email').setValue(email)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
  }

  beforeEach(async () => {
    vi.resetAllMocks()
    localStorage.clear()
    toast = createToasts()
    wrapper = mount(AuthPanel, {
      attachTo: document.body, global: { plugins: [createPinia()], provide: { [TOAST_KEY]: toast } }
    })
    await wrapper.get('#auth-email').setValue('typed@example.com')
    await button('忘記密碼？').trigger('click')
  })
  afterEach(() => wrapper.unmount())

  it('carries over the email typed on the sign-in form without complaining yet', () => {
    expect(wrapper.get('#auth-title').text()).toBe('忘記密碼')
    expect(wrapper.get('#forgot-email').element.value).toBe('typed@example.com')
    expect(wrapper.find('#forgot-email-error').exists()).toBe(false)
  })

  it('validates the email before calling the server and focuses the field', async () => {
    await submit('')
    expect(wrapper.get('#forgot-email-error').text()).toBe('請輸入 Email')
    await submit('not-an-email')
    expect(wrapper.get('#forgot-email-error').text()).toBe('Email 格式不正確')
    expect(document.activeElement.id).toBe('forgot-email')
    expect(api.post).not.toHaveBeenCalled()
  })

  it('answers without revealing whether the account exists and returns to sign-in', async () => {
    api.post.mockResolvedValue({ data: { success: true } })
    await submit('someone@example.com')
    expect(api.post).toHaveBeenCalledExactlyOnceWith('/auth/forgot-password', { email: 'someone@example.com' })
    expect(toasts()).toEqual(['若該 Email 已註冊，重設密碼的連結將會寄出'])
    expect(wrapper.get('#auth-title').text()).toBe('登入後即可結帳')
  })

  it('stays on the form after a failure so the member can try again', async () => {
    api.post.mockRejectedValue({ response: { status: 500, data: { message: '系統忙碌中' } } })
    await submit('someone@example.com')
    expect(toasts()).toEqual(['系統忙碌中'])
    expect(wrapper.get('#forgot-email').element.value).toBe('someone@example.com')
    expect(button('寄送重設連結').attributes('disabled')).toBeUndefined()
  })

  it('sends once when submitted twice, and goes back to sign-in on request', async () => {
    let finish
    api.post.mockReturnValue(new Promise((resolve) => { finish = resolve }))
    await submit('someone@example.com')
    await wrapper.get('form').trigger('submit')
    expect(button('返回登入').attributes('disabled')).toBeDefined()
    finish({ data: { success: true } })
    await flushPromises()
    expect(api.post).toHaveBeenCalledTimes(1)

    await button('忘記密碼？').trigger('click')
    await button('返回登入').trigger('click')
    expect(wrapper.find('#forgot-email').exists()).toBe(false)
  })
})
