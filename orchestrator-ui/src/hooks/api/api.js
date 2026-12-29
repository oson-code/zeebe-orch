import axios from 'axios'
import { BASE_URL } from '@/config.js'
import { useUserStore } from '~store'

const UNAUTHENTICATED = 401

/** The one Axios instance. The session cookie goes along by itself, and the header proves that the call comes from this page. */
export const api = axios.create({
  baseURL: BASE_URL,
  withCredentials: true,
  withXSRFToken: true,
  xsrfCookieName: 'XSRF-TOKEN',
  xsrfHeaderName: 'X-XSRF-TOKEN',
  // {id: ['a', 'b']} becomes id=a&id=b
  paramsSerializer: { indexes: null },
})

api.interceptors.response.use(undefined, (error) => {
  if (error.response?.status === UNAUTHENTICATED) {
    // the session ended, so the sign-in page takes over
    useUserStore.getState().clearUser()
  }
  return Promise.reject(error)
})
