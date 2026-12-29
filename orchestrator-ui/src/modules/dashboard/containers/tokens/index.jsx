import { Alert, Button, DatePicker, Form, Input, Modal, Tag, Typography } from 'antd'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import ConfirmButton from '~components/confirm-button'
import SimpleTable from '~components/simple-table'
import TimeAgo from '~components/time-ago'
import { useDeleteQuery, useGetQuery, usePostQuery } from '~hooks/api'
import { useFormDialog } from '~hooks/use-form-dialog'
import { withoutBlanks } from '../grants'
import GrantFields from '../grants/grant-fields.jsx'

const PROGRAMS = ['WORKER', 'RUNTIME', 'VIEWER', 'OPERATOR', 'ADMIN']

export default function Tokens() {
  const { t } = useTranslation()
  const [created, setCreated] = useState(null)
  const { data, isLoading } = useGetQuery({ url: ENDPOINTS.tokens, queryProps: { queryKey: [KEYS.tokens] } })
  const { mutateAsync, isPending } = usePostQuery({ queryKeys: [KEYS.tokens, KEYS.grants] })
  const { mutate: revoke } = useDeleteQuery({ queryKeys: [KEYS.tokens] })
  const [dialog, open] = useFormDialog({
    title: t('d.tokens.create'),
    saving: isPending,
    save: async ({ name, expiresAt, grant }) => {
      const { token } = await mutateAsync({ url: ENDPOINTS.tokens, attributes: { name, expiresAt: expiresAt?.toISOString() ?? null, grants: [withoutBlanks(grant)] } })
      setCreated(token)
    },
    children: (
      <>
        <Form.Item name="name" label={t('d.common.name')} rules={[{ required: true }]}>
          <Input />
        </Form.Item>
        <GrantFields roles={PROGRAMS} prefix={['grant']} />
        <Form.Item name="expiresAt" label={t('d.tokens.expires')} extra={t('d.tokens.expires_text')}>
          <DatePicker showTime />
        </Form.Item>
      </>
    ),
  })
  return (
    <>
      <Button type="primary" className="!mb-4" onClick={() => open({ grant: { role: 'WORKER' } })}>
        {t('d.tokens.create')}
      </Button>
      <SimpleTable
        loading={isLoading}
        dataSource={data}
        columns={[
          { title: t('d.common.name'), dataIndex: 'name' },
          { title: t('d.tokens.prefix'), dataIndex: 'prefix', render: (prefix) => <Typography.Text code>{prefix}…</Typography.Text> },
          { title: t('d.tokens.last_used'), dataIndex: 'lastUsedAt', render: (value) => <TimeAgo value={value} /> },
          { title: t('d.tokens.expires'), dataIndex: 'expiresAt', render: (value) => (value ? <TimeAgo value={value} /> : t('d.tokens.never')) },
          { title: t('d.common.created_by'), dataIndex: 'createdBy' },
          {
            key: 'actions',
            render: (_, { id, revokedAt }) =>
              revokedAt ? (
                <Tag>{t('d.tokens.revoked')}</Tag>
              ) : (
                <ConfirmButton danger question={t('d.tokens.revoke_question')} onConfirm={() => revoke({ url: ENDPOINTS.token(id) })}>
                  {t('d.tokens.revoke')}
                </ConfirmButton>
              ),
          },
        ]}
      />
      {dialog}
      <Modal open={!!created} title={t('d.tokens.created')} footer={null} onCancel={() => setCreated(null)} destroyOnHidden>
        <Alert type="warning" showIcon className="!mb-4" message={t('d.tokens.created_text')} />
        <Typography.Paragraph copyable code className="break-all">
          {created}
        </Typography.Paragraph>
      </Modal>
    </>
  )
}
