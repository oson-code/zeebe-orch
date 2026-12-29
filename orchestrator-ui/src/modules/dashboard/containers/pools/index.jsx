import { Button, Space, Tag } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, LIVE_MS, ROLES } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import PoolState from '~components/pool-state'
import SimpleTable from '~components/simple-table'
import { useGetQuery, usePostQuery } from '~hooks/api'
import { useRole } from '~hooks/use-role'

export default function Pools() {
  const { t } = useTranslation()
  const operator = useRole(ROLES.operator)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.pools, queryProps: { queryKey: [KEYS.pools], refetchInterval: LIVE_MS } })
  const { mutate } = usePostQuery({ queryKeys: [KEYS.pools, KEYS.workers] })
  return (
    <SimpleTable
      loading={isLoading}
      dataSource={data}
      locale={{ emptyText: t('d.pools.none') }}
      columns={[
        { title: t('d.common.job_type'), dataIndex: 'jobType' },
        { title: t('d.common.environment'), dataIndex: 'environment', render: (environment, { tenantId }) => `${environment} / ${tenantId}` },
        { title: t('d.pools.channel'), key: 'channel', render: (_, { transport, destination }) => `${transport} · ${destination}` },
        { title: t('d.pools.kind'), dataIndex: 'kind', render: (kind, { versionNumber }) => (versionNumber ? `${t(`d.pool_kind.${kind}`)} · v${versionNumber}` : t(`d.pool_kind.${kind}`)) },
        { title: t('d.common.state'), dataIndex: 'desiredState', render: (state) => <PoolState state={state} /> },
        {
          title: t('d.menu.workers'),
          dataIndex: 'workers',
          render: (workers, { available, desiredState }) => (
            <Space>
              {workers.length}
              {desiredState === 'RUNNING' && !available && <Tag color="orange">{t('d.pools.unavailable')}</Tag>}
            </Space>
          ),
        },
        {
          key: 'actions',
          render: (_, { id, desiredState }) =>
            operator &&
            (desiredState === 'RUNNING' ? (
              <ConfirmButton question={t('d.pools.drain_question')} onConfirm={() => mutate({ url: ENDPOINTS.drainPool(id) })}>
                {t('d.workers.drain')}
              </ConfirmButton>
            ) : (
              <Button size="small" onClick={() => mutate({ url: ENDPOINTS.resumePool(id) })}>
                {t('d.pools.resume')}
              </Button>
            )),
        },
      ]}
    />
  )
}
