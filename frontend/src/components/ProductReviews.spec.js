import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import ProductReviews from './ProductReviews.vue'
import api from '../api'
import { createToasts, TOAST_KEY } from '../composables/toast'

vi.mock('../api', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn(), delete: vi.fn() } }))

const review = (overrides = {}) => ({ id: 1, reviewerName: '小明', rating: 5, content: '好喝', visibility: 'VISIBLE', ...overrides })
let toast
const mountReviews = async (sellerReviews) => {
  api.get.mockImplementation((url) => url === '/seller/reviews'
    ? sellerReviews()
    : Promise.resolve({ data: { data: { averageRating: 5, reviewCount: 1, reviews: [review()] } } }))
  toast = createToasts()
  const wrapper = mount(ProductReviews, {
    props: { product: { productId: 'P1', productName: 'Tea' }, authenticated: true, role: 'SELLER' },
    global: { provide: { [TOAST_KEY]: toast } }
  })
  await flushPromises()
  return wrapper
}
const moderation = (wrapper) => wrapper.findAll('button').map((item) => item.text()).filter((text) => ['隱藏', '恢復'].includes(text))

beforeEach(() => vi.resetAllMocks())

describe('ProductReviews for sellers', () => {
  it('shows the public reviews of another seller\'s product, with no error and no moderation', async () => {
    const wrapper = await mountReviews(() => Promise.reject({ response: { status: 403, data: { message: '無權管理此商品的評論' } } }))
    expect(wrapper.text()).toContain('好喝')
    expect(toast.items).toHaveLength(0)
    expect(moderation(wrapper)).toEqual([])
  })

  it('moderates the seller\'s own product, hidden reviews included', async () => {
    const wrapper = await mountReviews(() => Promise.resolve({ data: { data: [review(), review({ id: 2, visibility: 'HIDDEN' })] } }))
    expect(moderation(wrapper)).toEqual(['隱藏', '恢復'])
  })

  it('ignores a slow answer for the previous product', async () => {
    let answerOwn
    api.get.mockImplementation((url, { params }) => {
      if (url !== '/seller/reviews') return Promise.resolve({ data: { data: { averageRating: 5, reviewCount: 1, reviews: [review()] } } })
      if (params.productId === 'P1') return new Promise((resolve) => { answerOwn = resolve })
      return Promise.reject({ response: { status: 403, data: {} } })
    })
    toast = createToasts()
    const wrapper = mount(ProductReviews, {
      props: { product: { productId: 'P1', productName: 'Own' }, authenticated: true, role: 'SELLER' },
      global: { provide: { [TOAST_KEY]: toast } }
    })
    await flushPromises()
    await wrapper.setProps({ product: { productId: 'P2', productName: 'Other' } })
    await flushPromises()
    answerOwn({ data: { data: [review({ content: 'P1 的隱藏評論', visibility: 'HIDDEN' })] } })
    await flushPromises()
    expect(moderation(wrapper)).toEqual([])
    expect(wrapper.text()).not.toContain('P1 的隱藏評論')
  })

  it('still reports other failures', async () => {
    const wrapper = await mountReviews(() => Promise.reject({ response: { status: 500, data: { message: '系統忙碌' } } }))
    expect(toast.items.map((item) => item.text)).toEqual(['系統忙碌'])
    expect(moderation(wrapper)).toEqual([])
  })
})
