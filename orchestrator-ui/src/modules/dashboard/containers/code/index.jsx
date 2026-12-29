import { Button, Form, Input, Radio, Tag } from 'antd'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router-dom'
import { ENDPOINTS, KEYS, ROLES } from '@/config.js'
import PageHeader from '~components/page-header'
import SimpleTable from '~components/simple-table'
import TimeAgo from '~components/time-ago'
import ScopeFields, { DEFAULT_SCOPE } from '~containers/scope-fields'
import { useGetQuery, usePostQuery } from '~hooks/api'
import { useFormDialog } from '~hooks/use-form-dialog'
import { useRole } from '~hooks/use-role'

export const LANGUAGES = { JAVASCRIPT: 'JavaScript', SCALA: 'Scala' }

/** Workers written here instead of in a program of their own. */
export default function Code() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const operator = useRole(ROLES.operator)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.managedWorkers, queryProps: { queryKey: [KEYS.managedWorkers] } })
  const { mutateAsync, isPending } = usePostQuery({ queryKeys: [KEYS.managedWorkers] })
  const [dialog, open] = useFormDialog({
    title: t('d.code.create'),
    okText: t('d.code.start_writing'),
    saving: isPending,
    save: async (attributes) => {
      const { id } = await mutateAsync({ url: ENDPOINTS.managedWorkers, attributes })
      navigate(`/dashboard/code/${id}`)
    },
    children: (
      <>
        <Form.Item name="name" label={t('d.common.name')} rules={[{ required: true }]}>
          <Input />
        </Form.Item>
        <Form.Item name="language" label={t('d.code.language')} rules={[{ required: true }]}>
          <Radio.Group optionType="button" options={Object.entries(LANGUAGES).map(([value, label]) => ({ value, label }))} />
        </Form.Item>
        <ScopeFields />
        <Form.Item name="description" label={t('d.common.description')}>
          <Input />
        </Form.Item>
      </>
    ),
  })
  return (
    <>
      <PageHeader
        title={t('d.menu.code')}
        description={t('d.code.text')}
        extra={
          operator && (
            <Button type="primary" onClick={() => open({ ...DEFAULT_SCOPE, language: 'JAVASCRIPT' })}>
              {t('d.code.create')}
            </Button>
          )
        }
      />
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        locale={{ emptyText: t('d.code.none') }}
        columns={[
          { title: t('d.common.name'), dataIndex: 'name', render: (name, { id }) => <Link to={`/dashboard/code/${id}`}>{name}</Link> },
          { title: t('d.common.job_type'), dataIndex: 'jobType' },
          { title: t('d.common.environment'), dataIndex: 'environment', render: (environment, { tenantId }) => `${environment} / ${tenantId}` },
          { title: t('d.code.language'), dataIndex: 'language', render: (language) => <Tag>{LANGUAGES[language]}</Tag> },
          { title: t('d.code.latest'), dataIndex: 'latestVersion', render: (version) => (version > 0 ? `v${version}` : '—') },
          { title: t('d.common.created_by'), dataIndex: 'createdBy' },
          { title: t('d.jobs.created'), dataIndex: 'createdAt', render: (value) => <TimeAgo value={value} /> },
        ]}
      />
      {dialog}
    </>
  )
}
