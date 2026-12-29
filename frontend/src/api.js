import axios from 'axios'

// Base URL comes from Vite env (frontend/.env, git-ignored) with a
// localhost fallback so the app still runs with no .env present.
const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api',
  headers: {
    'Content-Type': 'application/json'
  }
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem('accessToken')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

api.interceptors.response.use(
  (response) => response,
  (error) => {
    // Changing the password replaces the token. A request sent with the previous one can be rejected after that,
    // and must not end the session that holds the newer token.
    const token = localStorage.getItem('accessToken')
    const replaced = token && error.config?.headers?.Authorization !== `Bearer ${token}`
    if (error.response?.status === 401 && !replaced) {
      localStorage.removeItem('accessToken')
      localStorage.removeItem('authenticatedEmail')
      localStorage.removeItem('authenticatedRole')
      // App announces the expiry once; errorText() stays silent for the request that ran into it.
      if (error.config?.headers?.Authorization) error.sessionExpired = true
      window.dispatchEvent(new Event('auth-expired'))
    }
    return Promise.reject(error)
  }
)

export default api
