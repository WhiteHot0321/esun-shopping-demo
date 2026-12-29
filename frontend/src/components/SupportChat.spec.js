import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { AxiosError } from 'axios'
import SupportChat from './SupportChat.vue'
import api from '../api'

// These tests go through the real api.js instance (request interceptor that attaches the JWT, response
// interceptor that clears it on 401) and only replace axios's transport, so they check what actually
// goes over the wire rather than what a mocked askSupport() was called with.
const originalAdapter = api.defaults.adapter
let adapter
let wrapper

const ok = (config, data) => ({ data: { success: true, data }, status: 200, statusText: 'OK', headers: {}, config })
const fail = (config, status, body) => {
  const response = { data: body, status, statusText: String(status), headers: {}, config }
  return new AxiosError(`Request failed with status code ${status}`, AxiosError.ERR_BAD_REQUEST, config, null, response)
}
const sentAuthorization = (call = 0) => adapter.mock.calls[call][0].headers.get('Authorization')

const mountChat = async ({ token } = {}) => {
  localStorage.clear()
  if (token) {
    localStorage.setItem('accessToken', token)
    localStorage.setItem('authenticatedEmail', 'member@example.com')
    localStorage.setItem('authenticatedRole', 'BUYER')
  }
  wrapper = mount(SupportChat, { attachTo: document.body, global: { plugins: [createPinia()] } })
  await wrapper.get('.support__launcher').trigger('click')
  await flushPromises()
}
const ask = async (text) => {
  await wrapper.get('#support-question').setValue(text)
  await wrapper.get('form.support__form').trigger('submit')
  await flushPromises()
}

beforeEach(() => {
  adapter = vi.fn()
  api.defaults.adapter = adapter
})
afterEach(() => {
  wrapper?.unmount()
  api.defaults.adapter = originalAdapter
  localStorage.clear()
})

describe('SupportChat', () => {
  it('sends the stored JWT as a Bearer token when signed in and shows the order answer', async () => {
    const answer = '您的訂單 Ms123 目前狀態：已出貨（已付款），總金額 2380 元。\n出貨時間：12/02 09:00。'
    adapter.mockImplementation(async (config) => ok(config, { answer, sources: [] }))
    await mountChat({ token: 'jwt-member' })

    await ask('我的訂單 Ms123 到哪了？')

    expect(adapter).toHaveBeenCalledTimes(1)
    const config = adapter.mock.calls[0][0]
    expect(config.method).toBe('post')
    expect(config.url).toBe('/support/ask')
    expect(JSON.parse(config.data)).toEqual({ question: '我的訂單 Ms123 到哪了？' })
    expect(sentAuthorization()).toBe('Bearer jwt-member')
    // The order details live in the model's text (R2 puts no order entries in `sources`); line breaks are kept.
    const bubble = wrapper.get('.bubble--assistant')
    expect(bubble.find('p').element.textContent).toBe(answer)
    expect(bubble.find('.bubble__sources').exists()).toBe(false)
  })

  it('on 401 clears the stored session, fires auth-expired and asks the user to sign in again', async () => {
    adapter.mockImplementation(async (config) => {
      throw fail(config, 401, { success: false, message: 'Unauthorized' })
    })
    const expired = vi.fn()
    window.addEventListener('auth-expired', expired)
    await mountChat({ token: 'jwt-expired' })

    await ask('我最近的訂單狀態？')
    window.removeEventListener('auth-expired', expired)

    expect(sentAuthorization()).toBe('Bearer jwt-expired')
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(localStorage.getItem('authenticatedEmail')).toBeNull()
    expect(localStorage.getItem('authenticatedRole')).toBeNull()
    expect(expired).toHaveBeenCalledTimes(1)
    const error = wrapper.get('.bubble--error')
    expect(error.text()).toContain('登入已失效，請重新登入')
    // A retry would go out anonymously, so none is offered.
    expect(error.find('button').exists()).toBe(false)
  })

  it('sends no Authorization header when signed out and still answers policy questions', async () => {
    adapter.mockImplementation(async (config) => ok(config, {
      answer: '退款會在收到退貨後 5-7 個工作天內完成。',
      sources: [
        { sourceType: 'policy', sourceId: 'returns-3', title: '退換貨政策（範例）｜退款時間', similarity: 0.82 },
        { sourceType: 'faq', sourceId: '1', title: '如何退貨？', similarity: 0.71 },
        { sourceType: 'product', sourceId: 'P001', title: 'Tea', similarity: 0.4 }
      ]
    }))
    await mountChat()

    await ask('退款要多久？')

    expect(adapter).toHaveBeenCalledTimes(1)
    expect(sentAuthorization()).toBeUndefined()
    expect(wrapper.get('.bubble--assistant p').text()).toContain('5-7 個工作天')
    const labels = wrapper.findAll('.bubble__sources .badge').map(b => b.text())
    expect(labels).toEqual(['政策', 'FAQ', '商品'])
  })

  it('drops Markdown bold markers but keeps other asterisks', async () => {
    adapter.mockImplementation(async (config) => ok(config, { answer: '共 **2 件**，總計 **NT$300**。尺寸 3*5', sources: [] }))
    await mountChat()
    await ask('多少錢？')
    expect(wrapper.get('.bubble--assistant p').text()).toBe('共 2 件，總計 NT$300。尺寸 3*5')
  })

  it('offers the order sample and order wording only when signed in', async () => {
    await mountChat()
    expect(wrapper.findAll('.chip').map(c => c.text())).not.toContain('我最近的訂單狀態？')
    expect(wrapper.get('.support__head .muted').text()).toContain('查詢訂單請先登入')
    wrapper.unmount()

    await mountChat({ token: 'jwt-member' })
    expect(wrapper.findAll('.chip').map(c => c.text())).toContain('我最近的訂單狀態？')
    expect(wrapper.get('.support__head .muted').text()).toContain('您的訂單')
  })

  it('keeps the server message and a retry button for other errors, without touching the session', async () => {
    adapter.mockImplementation(async (config) => {
      throw fail(config, 503, { success: false, message: 'AI 服務暫時無法使用' })
    })
    await mountChat({ token: 'jwt-member' })

    await ask('有哪些付款方式？')

    expect(localStorage.getItem('accessToken')).toBe('jwt-member')
    const error = wrapper.get('.bubble--error')
    expect(error.text()).toContain('AI 服務暫時無法使用')
    expect(error.find('button').text()).toBe('重新詢問')
  })
})
