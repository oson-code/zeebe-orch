import { enUSIntl, ProConfigProvider, ruRUIntl, uzUZIntl } from '@ant-design/pro-components'
import { App, ConfigProvider, theme } from 'antd'
import enUS from 'antd/locale/en_US'
import ruRU from 'antd/locale/ru_RU'
import uzUZ from 'antd/locale/uz_UZ'
import dayjs from 'dayjs'
import 'dayjs/locale/ru'
import 'dayjs/locale/uz-latn'
import relativeTime from 'dayjs/plugin/relativeTime'
import { useEffect } from 'react'
import { useLanguageStore, useThemeStore } from '~store'

dayjs.extend(relativeTime)

const LOCALES = { en: enUS, ru: ruRU, uz: uzUZ }
const DAYJS = { en: 'en', ru: 'ru', uz: 'uz-latn' }
// ProTable's own words, which otherwise default to Chinese
const INTL = { en: enUSIntl, ru: ruRUIntl, uz: uzUZIntl }

/** Ant Design's theme and language, following the stores. */
export default function Theme({ children }) {
  const { themeMode } = useThemeStore()
  const { language } = useLanguageStore()
  const dark = themeMode === 'dark'
  useEffect(() => {
    dayjs.locale(DAYJS[language] ?? 'en')
    document.documentElement.dataset.theme = themeMode
    document.body.style.background = dark ? '#000000' : '#f5f5f5'
  }, [language, themeMode, dark])
  return (
    <ConfigProvider
      locale={LOCALES[language] ?? enUS}
      theme={{
        algorithm: dark ? theme.darkAlgorithm : theme.defaultAlgorithm,
        token: { colorPrimary: dark ? '#2f8f91' : '#0E5456', borderRadius: 8, fontFamily: 'Inter, system-ui, sans-serif' },
        components: { Layout: { siderBg: dark ? '#1f2026' : '#0E5456', headerBg: dark ? '#141414' : '#ffffff' }, Menu: { darkItemSelectedBg: dark ? '#2f8f91' : 'rgba(255, 255, 255, 0.16)' } },
      }}
    >
      <ProConfigProvider dark={dark} intl={INTL[language] ?? enUSIntl}>
        <App>{children}</App>
      </ProConfigProvider>
    </ConfigProvider>
  )
}
