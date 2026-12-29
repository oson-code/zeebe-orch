import { Button, Form, Input, Select } from 'antd'
import { keyBy, mapValues } from 'lodash'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import SimpleTable from '~components/simple-table'
import { useDeleteQuery, useGetQuery, usePostQuery } from '~hooks/api'
import { useFormDialog } from '~hooks/use-form-dialog'
import GrantFields from './grant-fields.jsx'

const PEOPLE = ['ADMIN', 'OPERATOR', 'VIEWER']
const TYPES = ['USER', 'OIDC_SUBJECT', 'OIDC_ROLE']

/** Empty text means no limit. */
export const withoutBlanks = (values) => mapValues(values, (value) => value || null)

function PrincipalField({ users }) {
  const { t } = useTranslation()
  const type = Form.useWatch('principalType')
  return (
    <Form.Item name="principalId" label={t(`d.principal.${type ?? 'USER'}`)} rules={[{ required: true }]}>
      {type === 'USER' ? <Select showSearch optionFilterProp="label" options={users.map(({ id, username }) => ({ value: id, label: username }))} /> : <Input />}
    </Form.Item>
  )
}

export default function Grants() {
  const { t } = useTranslation()
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.grants, queryProps: { queryKey: [KEYS.grants] } })
  const { data: users = [] } = useGetQuery({ url: ENDPOINTS.users, queryProps: { queryKey: [KEYS.users] } })
  const { data: tokens = [] } = useGetQuery({ url: ENDPOINTS.tokens, queryProps: { queryKey: [KEYS.tokens] } })
  const { mutateAsync, isPending } = usePostQuery({ queryKeys: [KEYS.grants] })
  const { mutate: remove } = useDeleteQuery({ queryKeys: [KEYS.grants] })
  const names = { ...mapValues(keyBy(users, 'id'), 'username'), ...mapValues(keyBy(tokens, 'id'), 'name') }
  const [dialog, open] = useFormDialog({
    title: t('d.grants.create'),
    saving: isPending,
    save: (attributes) => mutateAsync({ url: ENDPOINTS.grants, attributes: withoutBlanks(attributes) }),
    children: (
      <>
        <Form.Item name="principalType" label={t('d.grants.who')} rules={[{ required: true }]}>
          <Select options={TYPES.map((type) => ({ value: type, label: t(`d.principal.${type}`) }))} />
        </Form.Item>
        <PrincipalField users={users} />
        <GrantFields roles={PEOPLE} />
      </>
    ),
  })
  const limit = (value) => value ?? t('d.common.all')
  return (
    <>
      <Button type="primary" className="!mb-4" onClick={() => open({ principalType: 'USER' })}>
        {t('d.grants.create')}
      </Button>
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        columns={[
          { title: t('d.grants.who'), dataIndex: 'principalId', render: (id, { principalType }) => `${t(`d.principal.${principalType}`)}: ${names[id] ?? id}` },
          { title: t('d.common.role'), dataIndex: 'role', render: (role) => t(`d.user_role.${role}`) },
          { title: t('d.common.environment'), dataIndex: 'environment', render: limit },
          { title: t('d.common.tenant'), dataIndex: 'tenantId', render: limit },
          { title: t('d.grants.job_types'), dataIndex: 'jobTypePattern', render: limit },
          {
            key: 'actions',
            render: (_, { id }) => (
              <ConfirmButton danger question={t('d.grants.delete_question')} onConfirm={() => remove({ url: ENDPOINTS.grant(id) })}>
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
