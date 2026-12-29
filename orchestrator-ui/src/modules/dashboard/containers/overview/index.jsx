import { Alert, Card, Col, Row, Statistic, Tag, Typography } from 'antd'
import { countBy } from 'lodash'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { ENDPOINTS, KEYS, LIVE_MS } from '@/config.js'
import PageHeader from '~components/page-header'
import SimpleTable from '~components/simple-table'
import StateTag from '~components/state-tag'
import TimeAgo from '~components/time-ago'
import { useGetQuery } from '~hooks/api'
import { useSystem } from '~hooks/use-system'

const COUNTED = ['HELD', 'QUARANTINED', 'CLAIMED', 'PUBLISHED']
const WARNING = { HELD: '#d48806', QUARANTINED: '#cf1322' }

function JobCount({ state }) {
  const { t } = useTranslation()
  const { data } = useGetQuery({ url: ENDPOINTS.dispatches, params: { state, pageSize: 1 }, queryProps: { queryKey: [KEYS.dispatches, 'count', state], refetchInterval: LIVE_MS } })
  const count = data?.totalElements
  return (
    <Link to={`/dashboard/jobs?state=${state}`}>
      <Card size="small" hoverable>
        <Statistic title={t(`d.overview.count.${state}`)} value={count ?? '—'} valueStyle={count > 0 && WARNING[state] ? { color: WARNING[state] } : undefined} />
      </Card>
    </Link>
  )
}

export default function Overview() {
  const { t } = useTranslation()
  const system = useSystem({ refetchInterval: LIVE_MS * 2 })
  const { data: held } = useGetQuery({ url: ENDPOINTS.dispatches, params: { state: 'HELD', pageSize: 5 }, queryProps: { queryKey: [KEYS.dispatches, 'held'], refetchInterval: LIVE_MS } })
  const { data: workers = [] } = useGetQuery({ url: ENDPOINTS.workers, queryProps: { queryKey: [KEYS.workers], refetchInterval: LIVE_MS } })
  const states = Object.entries(countBy(workers, 'state'))
  const broken = system.transports.filter((transport) => !transport.healthy)
  return (
    <>
      <PageHeader title={t('d.menu.overview')} />
      {broken.length > 0 && <Alert type="error" showIcon className="!mb-4" message={t('d.overview.broker_down', { names: broken.map(({ name }) => name).join(', ') })} />}
      <Row gutter={[16, 16]}>
        {COUNTED.map((state) => (
          <Col key={state} xs={12} lg={6}>
            <JobCount state={state} />
          </Col>
        ))}
        <Col xs={24} xl={16}>
          <Card title={t('d.overview.held')} size="small" extra={<Link to="/dashboard/jobs?state=HELD">{t('d.common.all')}</Link>}>
            <Typography.Paragraph type="secondary">{t('d.overview.held_text')}</Typography.Paragraph>
            <SimpleTable
              size="small"
              tableLayout="fixed"
              scroll={undefined}
              dataSource={held?.content ?? []}
              locale={{ emptyText: t('d.overview.nothing_held') }}
              columns={[
                { title: t('d.common.job_type'), dataIndex: 'jobType', width: '25%', ellipsis: true, render: (type, { id }) => <Link to={`/dashboard/jobs?id=${id}`}>{type}</Link> },
                { title: t('d.jobs.reason'), dataIndex: 'holdReason', ellipsis: true },
                { title: t('d.jobs.created'), dataIndex: 'createdAt', width: 140, render: (value) => <TimeAgo value={value} /> },
              ]}
            />
          </Card>
        </Col>
        <Col xs={24} xl={8}>
          <div className="flex flex-col gap-4">
            <Card title={t('d.menu.workers')} size="small">
              {states.length === 0 ? <Typography.Text type="secondary">{t('d.workers.none')}</Typography.Text> : null}
              {states.map(([state, count]) => (
                <div key={state} className="flex justify-between py-1">
                  <StateTag state={state} />
                  <span>{count}</span>
                </div>
              ))}
            </Card>
            <Card title={t('d.overview.brokers')} size="small">
              {system.transports.map(({ name, healthy, standard }) => (
                <div key={name} className="flex justify-between py-1">
                  <span>
                    {name} {standard && <Tag>{t('d.overview.standard')}</Tag>}
                  </span>
                  <Tag color={healthy ? 'green' : 'red'}>{t(healthy ? 'd.overview.healthy' : 'd.overview.unreachable')}</Tag>
                </div>
              ))}
            </Card>
            <Card title={t('d.overview.environments')} size="small">
              {system.environments.map(({ name, operateUrl }) => (
                <div key={name} className="flex justify-between py-1">
                  <span>{name}</span>
                  {operateUrl && (
                    <a href={operateUrl} target="_blank" rel="noreferrer">
                      Operate
                    </a>
                  )}
                </div>
              ))}
            </Card>
          </div>
        </Col>
      </Row>
    </>
  )
}
