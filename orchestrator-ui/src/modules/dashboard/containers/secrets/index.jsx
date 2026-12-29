import { App, Button, Form, Input } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS, ROLES } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import PageHeader from '~components/page-header'
import SimpleTable from '~components/simple-table'
import TimeAgo from '~components/time-ago'
import { useDeleteQuery, useGetQuery, usePostQuery, usePutQuery } from '~hooks/api'
import { useFormDialog } from '~hooks/use-form-dialog'
import { useRoleEverywhere } from '~hooks/use-role'

/** Secrets can be replaced here but never read. */
export default function Secrets() {
  const { t } = useTranslation()
  const { message } = App.useApp()
  const admin = useRoleEverywhere(ROLES.admin)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.secrets, queryProps: { queryKey: [KEYS.secrets] } })
  const { mutateAsync, isPending } = usePutQuery({ queryKeys: [KEYS.secrets] })
  const { mutate: reencrypt } = usePostQuery({ queryKeys: [KEYS.secrets] })
  const { mutate: remove } = useDeleteQuery({ queryKeys: [KEYS.secrets] })
  const [dialog, open] = useFormDialog({
    title: t('d.secrets.save'),
    saving: isPending,
    save: (attributes) => mutateAsync({ url: ENDPOINTS.secrets, attributes }),
    children: (
      <>
        <Form.Item name="tenantId" label={t('d.common.tenant')} rules={[{ required: true }]}>
          <Input />
        </Form.Item>
        <Form.Item name="name" label={t('d.common.name')} rules={[{ required: true }]}>
          <Input />
        </Form.Item>
        <Form.Item name="value" label={t('d.common.value')} extra={t('d.secrets.value_text')} rules={[{ required: true }]}>
          <Input.Password autoComplete="new-password" />
        </Form.Item>
      </>
    ),
  })
  return (
    <>
      <PageHeader
        title={t('d.menu.secrets')}
        description={t('d.secrets.text')}
        extra={
          <>
            {admin && (
              <ConfirmButton
                size="middle"
                question={t('d.secrets.reencrypt_question')}
                onConfirm={() => reencrypt({ url: ENDPOINTS.reencrypt }, { onSuccess: ({ count }) => void message.success(t('d.secrets.reencrypted', { count })) })}
              >
                {t('d.secrets.reencrypt')}
              </ConfirmButton>
            )}
            <Button type="primary" onClick={() => open({ tenantId: '<default>' })}>
              {t('d.secrets.add')}
            </Button>
          </>
        }
      />
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        locale={{ emptyText: t('d.secrets.none') }}
        columns={[
          { title: t('d.common.name'), dataIndex: 'name' },
          { title: t('d.common.tenant'), dataIndex: 'tenantId' },
          { title: t('d.secrets.key'), dataIndex: 'keyId' },
          { title: t('d.common.updated_by'), dataIndex: 'updatedBy' },
          { title: t('d.common.updated'), dataIndex: 'updatedAt', render: (value) => <TimeAgo value={value} /> },
          {
            key: 'actions',
            render: (_, { id, name, tenantId }) => (
              <div className="flex gap-2">
                <Button size="small" onClick={() => open({ name, tenantId })}>
                  {t('d.secrets.replace')}
                </Button>
                <ConfirmButton danger question={t('d.secrets.delete_question')} onConfirm={() => remove({ url: ENDPOINTS.secret(id) })}>
                  {t('d.common.delete')}
                </ConfirmButton>
              </div>
            ),
          },
        ]}
      />
      {dialog}
    </>
  )
}
