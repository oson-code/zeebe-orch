import { Form, Input, Select } from 'antd'
import { useTranslation } from 'react-i18next'
import { useSystem } from '~hooks/use-system'

/** The environment, tenant and job type that something belongs to. */
export default function ScopeFields({ withJobType = true }) {
  const { t } = useTranslation()
  const { environments } = useSystem()
  return (
    <>
      <Form.Item name="environment" label={t('d.common.environment')} rules={[{ required: true }]}>
        <Select options={environments.map(({ name }) => ({ value: name }))} />
      </Form.Item>
      <Form.Item name="tenantId" label={t('d.common.tenant')} rules={[{ required: true }]}>
        <Input />
      </Form.Item>
      {withJobType && (
        <Form.Item name="jobType" label={t('d.common.job_type')} rules={[{ required: true }]}>
          <Input />
        </Form.Item>
      )}
    </>
  )
}

export const DEFAULT_SCOPE = { environment: 'default', tenantId: '<default>' }
