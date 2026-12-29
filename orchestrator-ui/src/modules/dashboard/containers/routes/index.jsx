import { Tabs } from 'antd'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import PageHeader from '~components/page-header'
import Overrides from '../overrides'
import Pools from '../pools'
import RouteList from '../route-list'

export default function Routes() {
  const { t } = useTranslation()
  const [search, setSearch] = useSearchParams()
  return (
    <>
      <PageHeader title={t('d.menu.routes')} description={t('d.routes.text')} />
      <Tabs
        activeKey={search.get('tab') ?? 'routes'}
        onChange={(tab) => setSearch({ tab }, { replace: true })}
        items={[
          { key: 'routes', label: t('d.menu.routes'), children: <RouteList /> },
          { key: 'pools', label: t('d.pools.title'), children: <Pools /> },
          { key: 'overrides', label: t('d.overrides.title'), children: <Overrides /> },
        ]}
      />
    </>
  )
}
