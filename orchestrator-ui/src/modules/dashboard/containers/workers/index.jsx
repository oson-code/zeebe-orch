import { Space, Tag, Typography } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, LIVE_MS, ROLES } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import PageHeader from '~components/page-header'
import SimpleTable from '~components/simple-table'
import StateTag from '~components/state-tag'
import TimeAgo from '~components/time-ago'
import { useGetQuery, usePostQuery } from '~hooks/api'
import { useRole } from '~hooks/use-role'

const DRAINABLE = ['REGISTERED', 'ACTIVE', 'DEGRADED']

export default function Workers() {
  const { t } = useTranslation()
  const operator = useRole(ROLES.operator)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.workers, queryProps: { queryKey: [KEYS.workers], refetchInterval: LIVE_MS } })
  const { mutate } = usePostQuery({ queryKeys: [KEYS.workers, KEYS.pools] })
  return (
    <>
      <PageHeader title={t('d.menu.workers')} description={t('d.workers.text')} />
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        locale={{ emptyText: t('d.workers.none') }}
        columns={[
          { title: t('d.common.name'), dataIndex: 'id', render: (id) => <Typography.Text strong>{id}</Typography.Text> },
          {
            title: t('d.common.state'),
            dataIndex: 'state',
            render: (state, { drainReason }) => (
              <Space direction="vertical" size={0}>
                <StateTag state={state} />
                {drainReason && <Typography.Text type="secondary">{t(`d.drain.${drainReason}`, drainReason)}</Typography.Text>}
              </Space>
            ),
          },
          { title: t('d.workers.in_flight'), dataIndex: 'inFlight', align: 'right' },
          {
            title: t('d.workers.jobs'),
            dataIndex: 'pools',
            render: (pools) => (
              <Space size={[4, 4]} wrap className="max-w-md">
                {pools.map(({ poolId, jobType, transport }) => (
                  <Tag key={poolId}>
                    {jobType} · {transport}
                  </Tag>
                ))}
              </Space>
            ),
          },
          { title: t('d.workers.owner'), dataIndex: 'owner' },
          { title: t('d.workers.last_seen'), dataIndex: 'lastHeartbeatAt', render: (value) => <TimeAgo value={value} /> },
          {
            key: 'actions',
            render: (_, { id, state }) =>
              operator &&
              state !== 'EVICTED' && (
                <Space>
                  {DRAINABLE.includes(state) && (
                    <ConfirmButton question={t('d.workers.drain_question')} onConfirm={() => mutate({ url: ENDPOINTS.drainWorker(id) })}>
                      {t('d.workers.drain')}
                    </ConfirmButton>
                  )}
                  <ConfirmButton danger question={t('d.workers.evict_question')} onConfirm={() => mutate({ url: ENDPOINTS.evictWorker(id) })}>
                    {t('d.workers.evict')}
                  </ConfirmButton>
                </Space>
              ),
          },
        ]}
      />
    </>
  )
}
