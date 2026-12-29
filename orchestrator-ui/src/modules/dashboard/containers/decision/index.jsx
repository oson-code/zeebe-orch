import { Alert, App, Button, Card, Form, Input, Radio } from 'antd'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import { usePostQuery } from '~hooks/api'

const DECISIONS = ['COMPLETE', 'RERUN', 'FAIL']

const isObject = (text) => {
  const value = JSON.parse(text)
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/** What a person decides about a job whose outcome nobody knows. */
export default function Decision({ run, answers, onDone }) {
  const { t } = useTranslation()
  const { message } = App.useApp()
  const [form] = Form.useForm()
  const decision = Form.useWatch('decision', form)
  const { mutate, isPending } = usePostQuery({ queryKeys: [KEYS.dispatches] })
  const lateVariables = answers?.lateAnswer?.payload?.variables
  const jsonObject = {
    validator: async (_, text) => {
      try {
        if (!text || isObject(text)) {
          return
        }
      } catch {
        // the message below says it
      }
      throw new Error(t('d.decision.not_json'))
    },
  }
  const decide = ({ variables, ...rest }) =>
    mutate(
      { url: ENDPOINTS.decision(run.id), attributes: { ...rest, variables: rest.decision === 'COMPLETE' && variables ? JSON.parse(variables) : null } },
      {
        onSuccess: () => {
          void message.success(t('d.decision.done'))
          onDone?.()
        },
      },
    )
  return (
    <Card size="small" title={t('d.decision.title')}>
      <Form form={form} name="decision" layout="vertical" onFinish={decide} initialValues={{ variables: lateVariables ? JSON.stringify(lateVariables, null, 2) : '' }}>
        <Form.Item name="decision" rules={[{ required: true, message: t('d.decision.choose') }]}>
          <Radio.Group className="!flex !flex-col !gap-2">
            {DECISIONS.map((value) => (
              <Radio key={value} value={value}>
                <span className="font-medium">{t(`d.decision.${value}`)}</span> — {t(`d.decision.${value}.text`)}
              </Radio>
            ))}
          </Radio.Group>
        </Form.Item>
        {decision === 'RERUN' && <Alert type="warning" showIcon className="!mb-4" message={t('d.decision.rerun_warning')} />}
        {decision === 'COMPLETE' && (
          <Form.Item name="variables" label={t('d.decision.variables')} extra={lateVariables && t('d.decision.from_late_answer')} rules={[jsonObject]}>
            <Input.TextArea autoSize={{ minRows: 3, maxRows: 12 }} className="font-mono" placeholder='{"receipt": "r-1"}' />
          </Form.Item>
        )}
        <Form.Item name="reason" label={t('d.decision.reason')} rules={[{ required: true }]}>
          <Input placeholder={t('d.decision.reason_hint')} />
        </Form.Item>
        <Button type="primary" htmlType="submit" loading={isPending} danger={decision === 'RERUN'}>
          {t('d.decision.submit')}
        </Button>
      </Form>
    </Card>
  )
}
