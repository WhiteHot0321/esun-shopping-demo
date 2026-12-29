import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AxiosError } from 'axios'
import api from './api'
import { errorText } from './format'
import { createToasts } from './composables/toast'

// Real api.js with only the transport replaced, so the interceptors under test are the shipped ones.
const originalAdapter = api.defaults.adapter
const expired = vi.fn()

// The request goes out now (with the token stored now); its 401 comes back when the returned function is called.
const pendingRequest = async () => {
  let respond
  api.defaults.adapter = config => new Promise((_, reject) => {
    respond = () => reject(new AxiosError('401', AxiosError.ERR_BAD_REQUEST, config, null,
      { data: {}, status: 401, statusText: '401', headers: {}, config }))
  })
  const settled = api.get('/orders').catch(() => {})
  await vi.waitFor(() => expect(respond).toBeTypeOf('function'))
  return () => { respond(); return settled }
}

beforeEach(() => {
  localStorage.clear()
  expired.mockClear()
  window.addEventListener('auth-expired', expired)
})
afterEach(() => {
  window.removeEventListener('auth-expired', expired)
  api.defaults.adapter = originalAdapter
  localStorage.clear()
})

describe('401 handling', () => {
  it('ends the session when the rejected token is the stored one', async () => {
    localStorage.setItem('accessToken', 'current')
    await (await pendingRequest())()
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(expired).toHaveBeenCalledTimes(1)
  })

  it('leaves the announcement of an expired session to App, but not other 401s', async () => {
    const failure = async () => {
      api.defaults.adapter = async config => { throw new AxiosError('401', AxiosError.ERR_BAD_REQUEST, config, null,
        { data: { message: '後端訊息' }, status: 401, statusText: '401', headers: {}, config }) }
      return api.get('/orders').catch(error => error)
    }
    const toast = createToasts()
    localStorage.setItem('accessToken', 'current')
    toast.error(errorText(await failure()))
    expect(toast.items).toHaveLength(0)
    // No token was sent, e.g. a wrong password at sign-in: the backend message is the only explanation.
    toast.error(errorText(await failure()))
    expect(toast.items.map(item => item.text)).toEqual(['後端訊息'])
    toast.clear()
  })

  it('keeps a newer token when a request sent with the previous one is rejected late', async () => {
    localStorage.setItem('accessToken', 'before-password-change')
    const respond = await pendingRequest()
    localStorage.setItem('accessToken', 'after-password-change')
    localStorage.setItem('authenticatedEmail', 'member@example.com')
    await respond()
    expect(localStorage.getItem('accessToken')).toBe('after-password-change')
    expect(localStorage.getItem('authenticatedEmail')).toBe('member@example.com')
    expect(expired).not.toHaveBeenCalled()
  })

  it('still ends the session in this tab when another tab has already removed the token', async () => {
    localStorage.setItem('accessToken', 'current')
    const respond = await pendingRequest()
    localStorage.clear()
    await respond()
    expect(expired).toHaveBeenCalledTimes(1)
  })
})
