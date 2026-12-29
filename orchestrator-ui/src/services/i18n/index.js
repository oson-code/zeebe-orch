import i18n from 'i18next'
import HttpBackend from 'i18next-http-backend'
import { initReactI18next } from 'react-i18next'
import { BASE_URL } from '@/config.js'
import { useLanguageStore } from '~store'

void i18n
  .use(HttpBackend)
  .use(initReactI18next)
  .init({
    lng: useLanguageStore.getState().language,
    fallbackLng: 'en',
    ns: ['dashboard'],
    defaultNS: 'dashboard',
    keySeparator: false,
    nsSeparator: false,
    interpolation: { escapeValue: false },
    backend: { loadPath: `${BASE_URL}/v1/translations?locale={{lng}}&namespace={{ns}}` },
    react: { useSuspense: true },
  })

useLanguageStore.subscribe(({ language }) => {
  if (language !== i18n.language) {
    void i18n.changeLanguage(language)
  }
  document.documentElement.lang = language
})

export default i18n
