import api from './api'

export async function askSupport(question) {
  const response = await api.post('/support/ask', { question })
  return response.data.data // { answer, sources }
}

// Whether this deployment offers the assistant at all (LLM_PROVIDER=none turns it off).
export async function fetchSupportEnabled() {
  const response = await api.get('/support/status')
  return response.data.data?.enabled === true
}
