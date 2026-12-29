import { Button, DatePicker, Form, Input, Select, Switch, Typography } from 'antd'
import dayjs from 'dayjs'
import { keyBy, pick } from 'lodash'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, LIVE_MS, ROLES } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import SimpleTable from '~components/simple-table'
import TimeAgo from '~components/time-ago'
import { useDeleteQuery, useGetQuery, usePostQuery } from '~hooks/api'
import { useFormDialog } from '~hooks/use-form-dialog'
import { useRole } from '~hooks/use-role'
import { poolName } from '../pools/pool-name.js'

export default function Overrides() {
  const { t } = useTranslation()
  const operator = useRole(ROLES.operator)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.overrides, queryProps: { queryKey: [KEYS.overrides], refetchInterval: LIVE_MS } })
  const { data: pools = [] } = useGetQuery({ url: ENDPOINTS.pools, queryProps: { queryKey: [KEYS.pools] } })
  const { mutateAsync, isPending } = usePostQuery({ queryKeys: [KEYS.overrides] })
  const { mutate: remove } = useDeleteQuery({ queryKeys: [KEYS.overrides] })
  const byId = keyBy(pools, 'id')
  const [dialog, open] = useFormDialog({
    title: t('d.overrides.create'),
    saving: isPending,
    save: ({ poolId, expiresAt, processInstanceKey, ...rest }) =>
      mutateAsync({
        url: ENDPOINTS.overrides,
        attributes: { ...rest, ...pick(byId[poolId], ['environment', 'tenantId', 'jobType']), poolId, processInstanceKey: processInstanceKey || null, expiresAt: expiresAt.toISOString() },
      }),
    children: (
      <>
        <Form.Item name="poolId" label={t('d.pools.pool')} rules={[{ required: true }]}>
          <Select showSearch optionFilterProp="label" options={pools.map((pool) => ({ value: pool.id, label: `${pool.jobType}: ${poolName(pool)}` }))} />
        </Form.Item>
        <Form.Item name="processInstanceKey" label={t('d.jobs.process_instance')} extra={t('d.overrides.instance_text')}>
          <Input />
        </Form.Item>
        <Form.Item name="expiresAt" label={t('d.overrides.until')} rules={[{ required: true }]}>
          <DatePicker showTime disabledDate={(day) => day.isBefore(dayjs(), 'day')} />
        </Form.Item>
        <Form.Item name="strict" label={t('d.overrides.strict')} extra={t('d.overrides.strict_text')} valuePropName="checked">
          <Switch />
        </Form.Item>
        <Form.Item name="reason" label={t('d.decision.reason')} rules={[{ required: true }]}>
          <Input />
        </Form.Item>
      </>
    ),
  })
  return (
    <>
      <Typography.Paragraph type="secondary">{t('d.overrides.text')}</Typography.Paragraph>
      {operator && (
        <Button type="primary" className="!mb-4" onClick={() => open({ expiresAt: dayjs().add(1, 'hour'), strict: false })}>
          {t('d.overrides.create')}
        </Button>
      )}
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        locale={{ emptyText: t('d.overrides.none') }}
        columns={[
          { title: t('d.common.job_type'), dataIndex: 'jobType' },
          { title: t('d.jobs.process_instance'), dataIndex: 'processInstanceKey', render: (key) => key ?? t('d.common.all') },
          { title: t('d.pools.pool'), dataIndex: 'poolId', render: (id) => poolName(byId[id]) ?? id },
          { title: t('d.decision.reason'), dataIndex: 'reason' },
          { title: t('d.common.created_by'), dataIndex: 'createdBy' },
          { title: t('d.overrides.until'), dataIndex: 'expiresAt', render: (value) => <TimeAgo value={value} /> },
          {
            key: 'actions',
            render: (_, { id }) =>
              operator && (
                <ConfirmButton danger question={t('d.overrides.delete_question')} onConfirm={() => remove({ url: ENDPOINTS.override(id) })}>
                  {t('d.common.delete')}
                </ConfirmButton>
              ),
          },
        ]}
      />
      {dialog}
    </>
  )
}
