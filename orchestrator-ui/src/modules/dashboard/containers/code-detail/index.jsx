import { Button, Space, Spin, Tag, Typography } from 'antd'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useParams } from 'react-router-dom'
import { ENDPOINTS, KEYS, ROLES } from '@/config.js'
import PageHeader from '~components/page-header'
import PoolState from '~components/pool-state'
import SimpleTable from '~components/simple-table'
import StateTag from '~components/state-tag'
import TimeAgo from '~components/time-ago'
import { useGetQuery } from '~hooks/api'
import { useRole } from '~hooks/use-role'
import { LANGUAGES } from '../code'
import VersionEditor from '../version-editor'
import VersionView from '../version-view'

const BUILDING = ['PENDING', 'BUILDING']
const BUILD_POLL_MS = 1_500
const RUN_POLL_MS = 5_000

/** One worker with its versions. A version never changes, so editing makes a new one. */
export default function CodeDetail() {
  const { t } = useTranslation()
  const { id } = useParams()
  const operator = useRole(ROLES.operator)
  const [draft, setDraft] = useState(null)
  const [shown, setShown] = useState(null)
  const { data: workers } = useGetQuery({ url: ENDPOINTS.managedWorkers, queryProps: { queryKey: [KEYS.managedWorkers] } })
  const { data: versions } = useGetQuery({
    url: ENDPOINTS.versions(id),
    queryProps: { queryKey: [KEYS.versions, id], refetchInterval: ({ state }) => (state.data?.some(({ buildStatus }) => BUILDING.includes(buildStatus)) ? BUILD_POLL_MS : RUN_POLL_MS) },
  })
  const worker = workers?.find((candidate) => candidate.id === id)
  if (!worker || !versions) {
    return <Spin className="!mt-20 !block" />
  }
  const writing = draft ?? (operator && versions.length === 0 ? {} : null)
  return (
    <>
      <PageHeader
        title={
          <Space>
            <Link to="/dashboard/code">{t('d.menu.code')}</Link>/<span>{worker.name}</span>
            <Tag>{LANGUAGES[worker.language]}</Tag>
          </Space>
        }
        description={`${worker.jobType} · ${worker.environment} / ${worker.tenantId}`}
      />
      {writing ? (
        <VersionEditor worker={worker} base={writing} onClose={() => setDraft(null)} />
      ) : (
        <SimpleTable
          dataSource={versions}
          onRow={(version) => ({ onClick: () => setShown(version.id), className: 'cursor-pointer' })}
          columns={[
            {
              title: t('d.code.version'),
              dataIndex: 'versionNumber',
              render: (number, version) => (
                <Button type="link" size="small" onClick={() => setShown(version.id)}>
                  v{number}
                </Button>
              ),
            },
            { title: t('d.code.build'), dataIndex: 'buildStatus', render: (status) => <StateTag state={status} /> },
            {
              title: t('d.code.running'),
              dataIndex: 'pool',
              render: (pool) =>
                pool ? (
                  <Space>
                    <PoolState state={pool.desiredState} />
                    <Typography.Text type="secondary">{t('d.code.worker_count', { count: pool.workers })}</Typography.Text>
                  </Space>
                ) : (
                  t('d.code.not_deployed')
                ),
            },
            { title: t('d.common.created_by'), dataIndex: 'createdBy' },
            { title: t('d.jobs.created'), dataIndex: 'createdAt', render: (value) => <TimeAgo value={value} /> },
          ]}
        />
      )}
      <VersionView
        id={shown}
        worker={worker}
        others={versions.some(({ pool }) => pool?.desiredState === 'RUNNING')}
        onClose={() => setShown(null)}
        onEdit={(version) => {
          setShown(null)
          setDraft(version)
        }}
      />
    </>
  )
}
