import { Select } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import { useGetQuery } from '~hooks/api'
import { useLanguageStore } from '~store'

export default function LanguagePicker() {
  const { t } = useTranslation()
  const { language, setLanguage } = useLanguageStore()
  const { data = [] } = useGetQuery({ url: ENDPOINTS.languages, queryProps: { queryKey: [KEYS.languages], staleTime: Infinity } })
  return <Select size="small" variant="borderless" className="min-w-28" aria-label={t('d.header.language')} value={language} onChange={setLanguage} options={data.map(({ code, nativeName }) => ({ value: code, label: nativeName }))} />
}
