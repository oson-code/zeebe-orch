import { Button, Progress, Space, Tag, Tooltip, Typography } from 'antd'
import { keyBy } from 'lodash'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, LIVE_MS, ROLES } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import SimpleTable from '~components/simple-table'
import { useDeleteQuery, useGetQuery } from '~hooks/api'
import { useRole } from '~hooks/use-role'
import { toPercent } from '~utils'
import { poolName } from '../pools/pool-name.js'
import RouteEditor from '../route-editor'

const COLORS = { PRIMARY: '#0E5456', CANARY: '#d48806', FALLBACK: '#8c8c8c', SHADOW: '#8c8c8c' }
const WEIGHTED = ['PRIMARY', 'CANARY']

function Targets({ targets, pools }) {
  const { t } = useTranslation()
  if (targets.length === 0) {
    return <Tag color="red">{t('d.routes.no_targets')}</Tag>
  }
  return targets.map(({ poolId, role, weightBp }) => (
    <div key={`${poolId}-${role}`} className="flex w-80 items-center gap-2">
      <Tag>{t(`d.role.${role}`)}</Tag>
      <Tooltip title={pools[poolId]?.destination ?? poolId}>
        <span className="min-w-0 flex-1 truncate">{poolName(pools[poolId]) ?? poolId}</span>
      </Tooltip>
      {WEIGHTED.includes(role) && <Progress className="!w-24" size="small" percent={toPercent(weightBp)} strokeColor={COLORS[role]} format={(percent) => `${percent}%`} status="normal" />}
    </div>
  ))
}

export default function RouteList() {
  const { t } = useTranslation()
  const operator = useRole(ROLES.operator)
  const [edited, setEdited] = useState(null)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.routes, queryProps: { queryKey: [KEYS.routes], refetchInterval: LIVE_MS } })
  const { data: pools } = useGetQuery({ url: ENDPOINTS.pools, queryProps: { queryKey: [KEYS.pools] } })
  const { mutate: remove } = useDeleteQuery({ queryKeys: [KEYS.routes] })
  return (
    <>
      {operator && (
        <Button type="primary" className="!mb-4" onClick={() => setEdited({})}>
          {t('d.routes.create')}
        </Button>
      )}
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        locale={{ emptyText: t('d.routes.none') }}
        columns={[
          {
            title: t('d.common.job_type'),
            dataIndex: 'jobType',
            render: (jobType, { headerMatchers }) => (
              <Space direction="vertical" size={2}>
                <Typography.Text strong>{jobType}</Typography.Text>
                {Object.entries(headerMatchers).map(([name, value]) => (
                  <Tag key={name}>
                    {name} = {value}
                  </Tag>
                ))}
              </Space>
            ),
          },
          { title: t('d.common.environment'), dataIndex: 'environment', render: (environment, { tenantId }) => `${environment} / ${tenantId}` },
          { title: t('d.routes.targets'), dataIndex: 'targets', render: (targets) => <Targets targets={targets} pools={keyBy(pools, 'id')} /> },
          { title: t('d.routes.when_unknown'), dataIndex: ['settings', 'rerunPolicy'], render: (policy) => <Tag color={policy === 'RERUN' ? 'orange' : 'green'}>{t(`d.policy.${policy}`)}</Tag> },
          { title: t('d.routes.guardrail'), dataIndex: ['guardrail', 'enabled'], render: (enabled) => (enabled ? <Tag color="green">{t('d.common.on')}</Tag> : t('d.common.off')) },
          {
            key: 'actions',
            render: (_, route) =>
              operator && (
                <Space>
                  <Button size="small" onClick={() => setEdited(route)}>
                    {t('d.common.edit')}
                  </Button>
                  <ConfirmButton danger question={t('d.routes.delete_question')} onConfirm={() => remove({ url: ENDPOINTS.route(route.id) })}>
                    {t('d.common.delete')}
                  </ConfirmButton>
                </Space>
              ),
          },
        ]}
      />
      <RouteEditor route={edited} pools={pools ?? []} onClose={() => setEdited(null)} />
    </>
  )
}
