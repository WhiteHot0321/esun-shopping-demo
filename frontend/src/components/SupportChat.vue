<template>
  <div class="support">
    <button v-if="!open" type="button" class="support__launcher" aria-controls="support-panel" :aria-expanded="open"
      @click="toggle(true)">
      <span aria-hidden="true">💬</span> AI 客服
    </button>

    <section v-else id="support-panel" class="support__panel" role="dialog" aria-labelledby="support-title"
      @keydown.esc="toggle(false)">
      <header class="support__head">
        <div>
          <h2 id="support-title">AI 客服</h2>
          <p class="muted">{{ auth.isAuthenticated ? '回答根據商品、FAQ、購物政策與您的訂單' : '回答根據商品、FAQ 與購物政策；查詢訂單請先登入' }}</p>
        </div>
        <button type="button" class="icon-button" aria-label="關閉客服視窗" @click="toggle(false)">×</button>
      </header>

      <div ref="log" class="support__log" aria-live="polite">
        <div v-if="!messages.length" class="support__intro">
          <p>您好！可以問我商品或購物相關問題，例如：</p>
          <div class="chips">
            <button v-for="sample in samples" :key="sample" type="button" class="chip" :disabled="loading"
              @click="ask(sample)">{{ sample }}</button>
          </div>
        </div>

        <div v-for="message in messages" :key="message.id" class="bubble" :class="`bubble--${message.role}`">
          <p>{{ message.text }}</p>
          <ul v-if="message.sources?.length" class="bubble__sources">
            <li v-for="(source, index) in message.sources" :key="index">
              <span class="badge badge--muted">{{ sourceLabel(source.sourceType) }}</span>
              {{ source.title }}
            </li>
          </ul>
          <button v-if="message.retry" type="button" class="link-button" :disabled="loading"
            @click="ask(message.retry)">重新詢問</button>
        </div>

        <div v-if="loading" class="bubble bubble--assistant bubble--typing" aria-label="客服回覆中">
          <span></span><span></span><span></span>
        </div>
      </div>

      <form class="support__form" @submit.prevent="ask(question)">
        <label class="visually-hidden" for="support-question">輸入問題</label>
        <input id="support-question" ref="input" v-model="question" placeholder="請輸入您的問題" maxlength="500"
          autocomplete="off" :disabled="loading" />
        <button type="submit" class="btn btn--primary" :disabled="loading || !question.trim()">送出</button>
      </form>
    </section>
  </div>
</template>

<script setup>
import { computed, nextTick, ref } from 'vue'
import { askSupport } from '../supportApi'
import { useAuthStore } from '../stores/auth'

// The JWT is attached by api.js's request interceptor whenever one is stored, which is what lets the
// backend offer the order tools; a 401 is handled there too (token cleared, `auth-expired` fired).
const auth = useAuthStore()

// Samples map to seeded FAQ entries (04_faq.sql) so first-time users get a grounded answer.
// The order sample is only offered when signed in: anonymous callers are told to log in instead.
const baseSamples = ['怎麼申請退換貨？', '有哪些付款方式？', '出貨後多久會到？']
const samples = computed(() => auth.isAuthenticated ? [...baseSamples, '我最近的訂單狀態？'] : baseSamples)
const sourceLabels = { product: '商品', faq: 'FAQ', policy: '政策' }
const sourceLabel = (type) => sourceLabels[type] || '資料'
const open = ref(false)
const question = ref('')
const messages = ref([])
const loading = ref(false)
const log = ref(null)
const input = ref(null)
let nextId = 1

// Answers are shown as plain text, but the model sometimes marks bold with Markdown.
const plainText = (text) => (text || '').replace(/\*\*([^*\n]+)\*\*/g, '$1')

const scrollToEnd = async () => {
  await nextTick()
  if (log.value) log.value.scrollTop = log.value.scrollHeight
}

const toggle = async (next) => {
  open.value = next
  if (next) {
    await nextTick()
    input.value?.focus()
  }
}

const push = (message) => {
  messages.value.push({ id: nextId++, ...message })
  scrollToEnd()
}

const ask = async (text) => {
  const trimmed = (text || '').trim()
  if (!trimmed || loading.value) return
  push({ role: 'user', text: trimmed })
  question.value = ''
  loading.value = true
  scrollToEnd()
  try {
    const result = await askSupport(trimmed)
    push({ role: 'assistant', text: plainText(result.answer), sources: result.sources || [] })
  } catch (err) {
    if (err.response?.status === 401) {
      // The stored token was rejected and api.js has already cleared it. No retry button: a retry would
      // silently go out anonymously, so ask the user to sign in again instead.
      push({ role: 'error', text: '登入已失效，請重新登入後再詢問。' })
    } else {
      push({
        role: 'error',
        text: err.response?.data?.message || '客服服務暫時無法回應，請稍後再試',
        retry: trimmed
      })
    }
  } finally {
    loading.value = false
    await nextTick()
    input.value?.focus()
  }
}
</script>
