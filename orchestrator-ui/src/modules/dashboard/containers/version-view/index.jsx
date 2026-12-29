import { App, Button, Descriptions, Drawer, InputNumber, Popover, Skeleton, Space, Tag, Typography } from 'antd'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, ROLES } from '@/config.js'
import CodeEditor from '~components/code-editor'
import JsonView from '~components/json-view'
import StateTag from '~components/state-tag'
import { useGetQuery, usePostQuery } from '~hooks/api'
import { useRole } from '~hooks/use-role'
import { FULL_WEIGHT, toBasisPoints } from '~utils'

const CHANGES = [KEYS.versions, KEYS.pools, KEYS.routes]
const BUILD_POLL_MS = 1_500

/** Deploys at once when nothing else runs, and otherwise asks for the share of jobs that the version gets first. */
function DeployButton({ version, others }) {
  const { t } = useTranslation()
  const { message } = App.useApp()
  const [percent, setPercent] = useState(10)
  const { mutate, isPending } = usePostQuery({ queryKeys: CHANGES })
  const deploy = (weightBp) => mutate({ url: ENDPOINTS.deploy(version.id), attributes: { weightBp } }, { onSuccess: () => void message.success(t('d.code.deployed')) })
  if (!others) {
    return (
      <Button type="primary" loading={isPending} onClick={() => deploy(FULL_WEIGHT)}>
        {t('d.code.deploy')}
      </Button>
    )
  }
  return (
    <Popover
      trigger="click"
      title={t('d.code.share_question')}
      content={
        <Space direction="vertical">
          <InputNumber min={0} max={100} precision={2} addonAfter="%" value={percent} onChange={setPercent} aria-label={t('d.routes.share')} />
          <Typography.Text type="secondary">{t('d.code.share_text')}</Typography.Text>
          <Button type="primary" loading={isPending} onClick={() => deploy(toBasisPoints(percent ?? 0))}>
            {t('d.code.deploy')}
          </Button>
        </Space>
      }
    >
      <Button type="primary">{t('d.code.deploy')}</Button>
    </Popover>
  )
}

const tags = (values) => (values.length === 0 ? '—' : values.map((value) => <Tag key={value}>{value}</Tag>))

export default function VersionView({ id, worker, others, onClose, onEdit }) {
  const { t } = useTranslation()
  const operator = useRole(ROLES.operator)
  const { data: version } = useGetQuery({
    url: ENDPOINTS.version(id),
    queryProps: { queryKey: [KEYS.versions, 'one', id], enabled: !!id, refetchInterval: ({ state }) => (['PENDING', 'BUILDING'].includes(state.data?.buildStatus) ? BUILD_POLL_MS : false) },
  })
  const { mutate: rebuild, isPending } = usePostQuery({ queryKeys: CHANGES })
  return (
    <Drawer
      open={!!id}
      onClose={onClose}
      width={Math.min(900, window.innerWidth)}
      title={version && `${worker.name} v${version.versionNumber}`}
      extra={
        version &&
        operator && (
          <Space>
            <Button onClick={() => onEdit(version)}>{t('d.code.new_from_this')}</Button>
            {version.buildStatus === 'FAILED' && (
              <Button loading={isPending} onClick={() => rebuild({ url: ENDPOINTS.rebuild(id) })}>
                {t('d.code.rebuild')}
              </Button>
            )}
            {version.buildStatus === 'READY' && !version.pool && <DeployButton version={version} others={others} />}
          </Space>
        )
      }
    >
      {!version && <Skeleton active />}
      {version && (
        <Space direction="vertical" size="large" className="w-full">
          <Space>
            <StateTag state={version.buildStatus} />
            {version.pool && <Typography.Text type="secondary">{t('d.code.worker_count', { count: version.pool.workers })}</Typography.Text>}
          </Space>
          {version.buildLog && (
            <section>
              <Typography.Title level={5}>{t('d.code.build_log')}</Typography.Title>
              <JsonView value={version.buildLog} />
            </section>
          )}
          <CodeEditor readOnly language={worker.language} value={version.sourceCode ?? ''} label={t('d.code.source')} />
          <Descriptions
            size="small"
            bordered
            column={1}
            items={[
              { key: 'libraries', label: t('d.code.libraries'), children: tags(Object.entries(version.libraries).map(([name, number]) => `${name} ${number}`)) },
              { key: 'broker', label: t('d.code.broker'), children: version.transport },
              { key: 'hosts', label: t('d.code.hosts'), children: tags(version.egressAllowlist) },
              { key: 'permissions', label: t('d.code.permissions'), children: tags(version.camundaPermissions) },
              { key: 'secrets', label: t('d.menu.secrets'), children: tags(Object.keys(version.secrets)) },
              ...Object.entries(version.limits).map(([name, value]) => ({ key: name, label: t(`d.limit.${name}`), children: value })),
            ]}
          />
        </Space>
      )}
    </Drawer>
  )
}
