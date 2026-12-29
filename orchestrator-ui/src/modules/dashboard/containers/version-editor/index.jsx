import { Button, Card, Col, Form, InputNumber, Row, Select, Space } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import CodeEditor from '~components/code-editor'
import PairsInput from '~components/pairs-input'
import { useGetQuery, usePostQuery } from '~hooks/api'
import { useSystem } from '~hooks/use-system'
import { fromPairs, toPairs } from '~utils'
import { DEFAULT_LIMITS, EXAMPLES, LIBRARY_EXAMPLES } from './examples.js'

const LIMITS = Object.keys(DEFAULT_LIMITS)

/** Writes a new version. `base` is the version it starts from, or {}. */
export default function VersionEditor({ worker, base, onClose }) {
  const { t } = useTranslation()
  const [form] = Form.useForm()
  const { data: secrets = [] } = useGetQuery({ url: ENDPOINTS.secrets, queryProps: { queryKey: [KEYS.secrets] } })
  const { transports } = useSystem()
  const { mutateAsync, isPending } = usePostQuery({ queryKeys: [KEYS.versions, KEYS.managedWorkers] })
  const save = async ({ libraries, secrets: chosen, ...rest }) => {
    try {
      await mutateAsync({ url: ENDPOINTS.versions(worker.id), attributes: { ...rest, libraries: fromPairs(libraries), secrets: fromPairs(chosen) } })
      onClose()
    } catch {
      // the hook has shown the reason, and what was typed stays
    }
  }
  return (
    <Form
      form={form}
      layout="vertical"
      onFinish={save}
      initialValues={{
        sourceCode: base.sourceCode ?? EXAMPLES[worker.language],
        libraries: toPairs(base.libraries),
        transport: base.transport,
        limits: base.limits ?? DEFAULT_LIMITS,
        egressAllowlist: base.egressAllowlist ?? [],
        camundaPermissions: base.camundaPermissions ?? [],
        secrets: toPairs(base.secrets),
      }}
    >
      <Row gutter={[16, 16]}>
        <Col xs={24} xl={15}>
          <Card size="small" title={t('d.code.source')}>
            <Form.Item name="sourceCode" noStyle rules={[{ required: true }]}>
              <CodeEditor language={worker.language} label={t('d.code.source')} />
            </Form.Item>
          </Card>
        </Col>
        <Col xs={24} xl={9}>
          <Card size="small" title={t('d.code.surroundings')}>
            <PairsInput name="libraries" label={t('d.code.libraries')} extra={t(`d.code.libraries_text.${worker.language}`)} namePlaceholder={LIBRARY_EXAMPLES[worker.language].name} valuePlaceholder={LIBRARY_EXAMPLES[worker.language].version} />
            <Form.Item name="transport" label={t('d.code.broker')} extra={t('d.code.broker_text')}>
              <Select allowClear placeholder={transports.find(({ standard }) => standard)?.name} options={transports.map(({ name }) => ({ value: name, label: name }))} />
            </Form.Item>
            <PairsInput
              name="secrets"
              label={t('d.menu.secrets')}
              extra={t('d.code.secrets_text')}
              namePlaceholder="API_KEY"
              renderValue={
                <Select className="!min-w-40 flex-1" aria-label={t('d.menu.secrets')} options={secrets.filter(({ tenantId }) => tenantId === worker.tenantId).map(({ id, name }) => ({ value: id, label: name }))} />
              }
            />
            <Form.Item name="egressAllowlist" label={t('d.code.hosts')} extra={t('d.code.hosts_text')}>
              <Select mode="tags" open={false} suffixIcon={null} placeholder="api.example.com" />
            </Form.Item>
            <Form.Item name="camundaPermissions" label={t('d.code.permissions')} extra={t('d.code.permissions_text')}>
              <Select mode="tags" open={false} suffixIcon={null} placeholder="POST /messages/publication" />
            </Form.Item>
            <Space wrap size="middle">
              {LIMITS.map((name) => (
                <Form.Item key={name} name={['limits', name]} label={t(`d.limit.${name}`)} rules={[{ required: true }]}>
                  <InputNumber min={1} precision={0} className="!w-36" />
                </Form.Item>
              ))}
            </Space>
          </Card>
        </Col>
      </Row>
      <Space className="mt-4">
        <Button type="primary" htmlType="submit" loading={isPending}>
          {t('d.code.save_version')}
        </Button>
        <Button onClick={onClose}>{t('d.common.cancel')}</Button>
      </Space>
    </Form>
  )
}
