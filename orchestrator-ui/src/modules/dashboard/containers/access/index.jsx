import { Tabs } from 'antd'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import PageHeader from '~components/page-header'
import Grants from '../grants'
import Tokens from '../tokens'
import Users from '../users'

export default function Access() {
  const { t } = useTranslation()
  const [search, setSearch] = useSearchParams()
  return (
    <>
      <PageHeader title={t('d.menu.access')} description={t('d.access.text')} />
      <Tabs
        activeKey={search.get('tab') ?? 'users'}
        onChange={(tab) => setSearch({ tab }, { replace: true })}
        items={[
          { key: 'users', label: t('d.users.title'), children: <Users /> },
          { key: 'grants', label: t('d.grants.title'), children: <Grants /> },
          { key: 'tokens', label: t('d.tokens.title'), children: <Tokens /> },
        ]}
      />
    </>
  )
}
