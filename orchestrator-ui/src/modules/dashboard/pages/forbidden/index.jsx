import { Result } from 'antd'
import { useTranslation } from 'react-i18next'

export default function Index() {
  const { t } = useTranslation()
  return <Result status="403" title={t('d.forbidden.title')} subTitle={t('d.forbidden.text')} />
}
