import { Alert, Button, Descriptions, Drawer, Skeleton, Space, Timeline, Typography } from 'antd'
import { isEmpty } from 'lodash'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, LIVE_MS, ROLES } from '@/config.js'
import JsonView from '~components/json-view'
import SimpleTable from '~components/simple-table'
import StateTag from '~components/state-tag'
import TimeAgo from '~components/time-ago'
import { useGetQuery } from '~hooks/api'
import { useRole } from '~hooks/use-role'
import { useSystem } from '~hooks/use-system'
import { fillAddress, formatTime } from '~utils'
import Decision from '../decision'

function Section({ title, children }) {
  return (
    <section>
      <Typography.Title level={5}>{title}</Typography.Title>
      {children}
    </section>
  )
}

function Links({ run }) {
  const { t } = useTranslation()
  const { traceUrl, logsUrl, environments } = useSystem()
  const operateUrl = environments.find(({ name }) => name === run.environment)?.operateUrl
  const links = [
    traceUrl && run.traceId && { label: t('d.jobs.trace'), href: fillAddress(traceUrl, run) },
    logsUrl && run.traceId && { label: t('d.jobs.logs'), href: fillAddress(logsUrl, run) },
    operateUrl && run.processInstanceKey && { label: 'Operate', href: `${operateUrl}/processes/${run.processInstanceKey}` },
  ].filter(Boolean)
  return (
    <Space wrap>
      {links.map(({ label, href }) => (
        <Button key={label} size="small" href={href} target="_blank" rel="noreferrer">
          {label}
        </Button>
      ))}
    </Space>
  )
}

/** One run with everything that is known about it, and the decision when it waits for one. */
export default function JobDetail({ id, onClose, onOpen, onChanged }) {
  const { t } = useTranslation()
  const operator = useRole(ROLES.operator)
  const { data } = useGetQuery({ url: ENDPOINTS.dispatch(id), queryProps: { queryKey: [KEYS.dispatches, id], enabled: !!id, refetchInterval: LIVE_MS } })
  const run = data?.run
  // null for people who may not see process data
  const answers = data?.answers ?? {}
  return (
    <Drawer open={!!id} onClose={onClose} width={Math.min(760, window.innerWidth)} title={run?.jobType} extra={run && <StateTag state={run.state} />}>
      {!data && <Skeleton active />}
      {data && (
        <Space direction="vertical" size="large" className="w-full">
          {run.state === 'HELD' && <Alert type="warning" showIcon message={t('d.jobs.why_held')} description={run.holdReason} />}
          {run.state === 'QUARANTINED' && <Alert type="error" showIcon message={t('d.jobs.quarantined')} />}
          {operator && run.state === 'HELD' && <Decision run={run} answers={answers} onDone={onChanged} />}
          <Descriptions
            size="small"
            bordered
            column={1}
            items={[
              { key: 'process', label: t('d.jobs.process'), children: `${run.bpmnProcessId ?? '—'} / ${run.elementId ?? '—'}` },
              { key: 'instance', label: t('d.jobs.process_instance'), children: <Typography.Text copyable>{run.processInstanceKey}</Typography.Text> },
              { key: 'key', label: t('d.jobs.job_key'), children: <Typography.Text copyable>{run.jobKey}</Typography.Text> },
              { key: 'kind', label: t('d.jobs.kind'), children: t(`d.kind.${run.jobKind}`) },
              { key: 'scope', label: t('d.common.environment'), children: `${run.environment} / ${run.tenantId}` },
              { key: 'worker', label: t('d.jobs.worker'), children: run.workerId ?? '—' },
              { key: 'created', label: t('d.jobs.created'), children: formatTime(run.createdAt) },
              { key: 'claimed', label: t('d.jobs.claimed'), children: formatTime(run.claimedAt) || '—' },
              { key: 'finished', label: t('d.jobs.finished'), children: formatTime(run.finishedAt) || '—' },
            ]}
          />
          <Links run={run} />
          {data.steps.length > 0 && (
            <Section title={t('d.jobs.steps')}>
              <Timeline
                items={data.steps.map((step) => ({
                  color: step.doneAt ? 'green' : 'orange',
                  children: (
                    <Space>
                      <Typography.Text code>{step.name}</Typography.Text>
                      <StateTag state={step.state} />
                      <TimeAgo value={step.doneAt ?? step.startedAt} />
                    </Space>
                  ),
                }))}
              />
            </Section>
          )}
          {answers.type && (
            <Section title={t('d.jobs.answer', { type: t(`d.answer.${answers.type}`, answers.type) })}>{answers.payload && <JsonView value={answers.payload} />}</Section>
          )}
          {!isEmpty(answers.lateAnswer) && (
            <Section title={t('d.jobs.late_answer')}>
              <JsonView value={answers.lateAnswer} />
            </Section>
          )}
          {data.commands.length > 0 && (
            <Section title={t('d.jobs.commands')}>
              <SimpleTable
                rowKey={(command) => `${command.kind}-${command.createdAt}`}
                size="small"
                dataSource={data.commands}
                columns={[
                  { title: t('d.jobs.command'), dataIndex: 'kind', render: (kind) => t(`d.command.${kind}`) },
                  { title: t('d.common.state'), dataIndex: 'state', render: (state) => <StateTag state={state} /> },
                  { title: t('d.jobs.attempts'), dataIndex: 'attempts' },
                  { title: t('d.jobs.last_error'), dataIndex: 'lastError' },
                ]}
              />
            </Section>
          )}
          {data.runs.length > 1 && (
            <Section title={t('d.jobs.runs')}>
              <SimpleTable
                size="small"
                dataSource={data.runs}
                rowClassName={(row) => (row.id === id ? 'font-semibold' : '')}
                columns={[
                  { title: t('d.jobs.attempt'), dataIndex: 'attempt', render: (attempt, row) => <Button type="link" size="small" onClick={() => onOpen(row.id)}>{attempt}</Button> },
                  { title: t('d.common.state'), dataIndex: 'state', render: (state) => <StateTag state={state} /> },
                  { title: t('d.jobs.worker'), dataIndex: 'workerId' },
                  { title: t('d.jobs.created'), dataIndex: 'createdAt', render: (value) => <TimeAgo value={value} /> },
                ]}
              />
            </Section>
          )}
        </Space>
      )}
    </Drawer>
  )
}
