import { Button, Form, Input, Space, Switch, Tag } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import SimpleTable from '~components/simple-table'
import { useGetQuery, usePostQuery, usePutQuery } from '~hooks/api'
import { useFormDialog } from '~hooks/use-form-dialog'

const MIN_PASSWORD = 12

export default function Users() {
  const { t } = useTranslation()
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.users, queryProps: { queryKey: [KEYS.users] } })
  const { mutateAsync: create, isPending: creating } = usePostQuery({ queryKeys: [KEYS.users] })
  const { mutateAsync: update, isPending: updating } = usePutQuery({ queryKeys: [KEYS.users] })
  const password = (required) => (
    <Form.Item name="password" label={t('d.sign_in.password')} extra={required ? t('d.users.password_text', { count: MIN_PASSWORD }) : t('d.users.password_keep')} rules={[{ required, min: MIN_PASSWORD }]}>
      <Input.Password autoComplete="new-password" />
    </Form.Item>
  )
  const displayName = (
    <Form.Item name="displayName" label={t('d.common.name')}>
      <Input />
    </Form.Item>
  )
  const [createDialog, openCreate] = useFormDialog({
    title: t('d.users.create'),
    saving: creating,
    save: (attributes) => create({ url: ENDPOINTS.users, attributes }),
    children: (
      <>
        <Form.Item name="username" label={t('d.sign_in.username')} rules={[{ required: true }]}>
          <Input autoComplete="off" />
        </Form.Item>
        {displayName}
        {password(true)}
      </>
    ),
  })
  const [editDialog, openEdit] = useFormDialog({
    title: t('d.users.edit'),
    saving: updating,
    save: ({ id, password: changed, ...attributes }) => update({ url: ENDPOINTS.user(id), attributes: { ...attributes, password: changed || null } }),
    children: (
      <>
        <Form.Item name="id" hidden>
          <Input />
        </Form.Item>
        {displayName}
        <Form.Item name="enabled" label={t('d.users.enabled')} valuePropName="checked">
          <Switch />
        </Form.Item>
        {password(false)}
      </>
    ),
  })
  return (
    <>
      <Button type="primary" className="!mb-4" onClick={() => openCreate()}>
        {t('d.users.create')}
      </Button>
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        columns={[
          { title: t('d.sign_in.username'), dataIndex: 'username' },
          { title: t('d.common.name'), dataIndex: 'displayName' },
          {
            title: t('d.common.state'),
            key: 'state',
            render: (_, { enabled, locked }) => (
              <Space>
                <Tag color={enabled ? 'green' : 'default'}>{t(enabled ? 'd.users.enabled' : 'd.users.disabled')}</Tag>
                {locked && <Tag color="orange">{t('d.users.locked')}</Tag>}
              </Space>
            ),
          },
          {
            key: 'actions',
            render: (_, { id, displayName: name, enabled }) => (
              <Button size="small" onClick={() => openEdit({ id, displayName: name, enabled })}>
                {t('d.common.edit')}
              </Button>
            ),
          },
        ]}
      />
      {createDialog}
      {editDialog}
    </>
  )
}
