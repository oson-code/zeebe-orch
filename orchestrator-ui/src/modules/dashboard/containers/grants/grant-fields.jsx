import { Form, Input, Select } from 'antd'
import { useTranslation } from 'react-i18next'

/** A role and what it is limited to. Empty limits mean everything. `prefix` is the place of the grant in the form. */
export default function GrantFields({ roles, prefix = [] }) {
  const { t } = useTranslation()
  const limits = [
    ['environment', 'd.common.environment'],
    ['tenantId', 'd.common.tenant'],
    ['jobTypePattern', 'd.grants.job_types'],
  ]
  return (
    <>
      <Form.Item name={[...prefix, 'role']} label={t('d.common.role')} rules={[{ required: true }]}>
        <Select options={roles.map((role) => ({ value: role, label: `${t(`d.user_role.${role}`)} — ${t(`d.user_role.${role}.text`)}` }))} />
      </Form.Item>
      {limits.map(([name, label]) => (
        <Form.Item key={name} name={[...prefix, name]} label={t(label)} extra={name === 'jobTypePattern' ? t('d.grants.pattern_text') : undefined}>
          <Input placeholder={t('d.common.all')} />
        </Form.Item>
      ))}
    </>
  )
}
