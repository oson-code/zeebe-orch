import { DeleteOutlined, PlusOutlined } from '@ant-design/icons'
import { Button, Collapse, Drawer, Form, InputNumber, Radio, Select, Space, Switch, Typography } from 'antd'
import { mapValues, pick, sumBy } from 'lodash'
import { useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS, KEYS } from '@/config.js'
import PairsInput from '~components/pairs-input'
import ScopeFields, { DEFAULT_SCOPE } from '~containers/scope-fields'
import { usePostQuery, usePutQuery } from '~hooks/api'
import { FULL_WEIGHT, fromPairs, toBasisPoints, toPairs, toPercent } from '~utils'
import { poolName } from '../pools/pool-name.js'

const ROLES = ['PRIMARY', 'CANARY', 'FALLBACK', 'SHADOW']
const WEIGHTED = ['PRIMARY', 'CANARY']
const NUMBERS = ['leaseTtlSeconds', 'reconnectGraceSeconds', 'claimTimeoutSeconds', 'zeebeTimeoutSeconds', 'maxDispatchAttempts', 'longRunningSeconds']
const SHARES = ['maxErrorBp', 'maxFailBp', 'maxLeaseTimeoutBp']
const GUARD_NUMBERS = ['windowSeconds', 'minSamples', 'maxBrokerLag']

const DEFAULT_SETTINGS = {
  allowFallback: false,
  rerunPolicy: 'HOLD',
  fetchVariables: [],
  requiredCapabilities: [],
  leaseTtlSeconds: 60,
  reconnectGraceSeconds: 300,
  claimTimeoutSeconds: 300,
  zeebeTimeoutSeconds: 120,
  maxDispatchAttempts: 10,
  longRunningSeconds: 3600,
  streamEnabled: false,
}
const DEFAULT_GUARDRAIL = { enabled: false, windowSeconds: 300, minSamples: 20, maxErrorBp: 500, maxFailBp: 500, maxLeaseTimeoutBp: 200, maxBrokerLag: 1000 }

const isWeighted = (target) => WEIGHTED.includes(target?.role)
const withShares = (guardrail, convert) => ({ ...guardrail, ...mapValues(pick(guardrail, SHARES), convert) })

const toForm = (route) => ({
  ...DEFAULT_SCOPE,
  ...pick(route, ['environment', 'tenantId', 'jobType']),
  headerMatchers: toPairs(route.headerMatchers),
  settings: route.settings ?? DEFAULT_SETTINGS,
  targets: (route.targets ?? []).map((target) => ({ ...target, percent: toPercent(target.weightBp) })),
  guardrail: withShares(route.guardrail ?? DEFAULT_GUARDRAIL, toPercent),
})

const toTargets = (targets = []) => targets.map((target) => ({ poolId: target.poolId, role: target.role, weightBp: isWeighted(target) ? toBasisPoints(target.percent ?? 0) : 0 }))

/** Who gets the jobs of a type, in which shares, and what happens when something goes wrong. `route` is {} for a new one. */
export default function RouteEditor({ route, pools, onClose }) {
  const { t } = useTranslation()
  const [form] = Form.useForm()
  const existing = !!route?.id
  // also the owner of an existing route, which has no fields
  const scope = Form.useWatch([], { form, preserve: true })
  const { mutateAsync: create, isPending: creating } = usePostQuery({ queryKeys: [KEYS.routes] })
  const { mutateAsync: update, isPending: updating } = usePutQuery({ queryKeys: [KEYS.routes] })
  useEffect(() => {
    if (route) {
      form.resetFields()
      form.setFieldsValue(toForm(route))
    }
  }, [route, form])

  const save = async ({ targets, settings, guardrail, headerMatchers, ...owner }) => {
    const content = { settings, targets: toTargets(targets) }
    try {
      const id = existing ? route.id : (await create({ url: ENDPOINTS.routes, attributes: { ...owner, ...content, headerMatchers: fromPairs(headerMatchers) } })).id
      if (existing) {
        await update({ url: ENDPOINTS.route(id), attributes: { ...content, version: route.version } })
      }
      if (route.guardrail || guardrail.enabled) {
        await update({ url: ENDPOINTS.guardrail(id), attributes: withShares(guardrail, toBasisPoints) })
      }
      onClose()
    } catch {
      // the hook has shown the reason, and what was typed stays
    }
  }
  const total = {
    validator: async (_, targets = []) => {
      const weighted = toTargets(targets).filter(isWeighted)
      if (weighted.length > 0 && sumBy(weighted, 'weightBp') !== FULL_WEIGHT) {
        throw new Error(t('d.routes.not_hundred'))
      }
    },
  }
  const owned = pools.filter((pool) => ['environment', 'tenantId', 'jobType'].every((name) => pool[name] === scope?.[name]))
  return (
    <Drawer
      open={!!route}
      onClose={onClose}
      width={Math.min(720, window.innerWidth)}
      title={existing ? route.jobType : t('d.routes.create')}
      extra={
        <Button type="primary" loading={creating || updating} onClick={form.submit}>
          {t('d.common.save')}
        </Button>
      }
      forceRender
    >
      <Form form={form} name="route" layout="vertical" onFinish={save}>
        {!existing && (
          <>
            <ScopeFields />
            <PairsInput name="headerMatchers" label={t('d.routes.headers')} extra={t('d.routes.headers_text')} />
          </>
        )}
        <Typography.Title level={5}>{t('d.routes.targets')}</Typography.Title>
        <Form.List name="targets" rules={[total]}>
          {(fields, { add, remove }, { errors }) => (
            <div className="mb-6 flex flex-col gap-2">
              {fields.map((field) => (
                <div key={field.key} className="flex flex-wrap items-start gap-2">
                  <Form.Item name={[field.name, 'role']} noStyle rules={[{ required: true }]}>
                    <Select className="!w-32" aria-label={t('d.common.role')} options={ROLES.map((role) => ({ value: role, label: t(`d.role.${role}`) }))} />
                  </Form.Item>
                  <Form.Item name={[field.name, 'poolId']} noStyle rules={[{ required: true }]}>
                    <Select className="min-w-48 flex-1" placeholder={t('d.pools.pool')} aria-label={t('d.pools.pool')} options={owned.map((pool) => ({ value: pool.id, label: poolName(pool) }))} />
                  </Form.Item>
                  {isWeighted(scope?.targets?.[field.name]) && (
                    <Form.Item name={[field.name, 'percent']} noStyle rules={[{ required: true }]}>
                      <InputNumber min={0} max={100} step={1} precision={2} addonAfter="%" className="!w-32" aria-label={t('d.routes.share')} />
                    </Form.Item>
                  )}
                  <Button type="text" icon={<DeleteOutlined />} aria-label={t('d.common.remove')} onClick={() => remove(field.name)} />
                </div>
              ))}
              <Button type="dashed" size="small" className="self-start" icon={<PlusOutlined />} onClick={() => add({ role: fields.length === 0 ? 'PRIMARY' : 'CANARY', percent: fields.length === 0 ? 100 : 0 })}>
                {t('d.common.add')}
              </Button>
              <Form.ErrorList errors={errors} />
            </div>
          )}
        </Form.List>
        <Form.Item name={['settings', 'rerunPolicy']} label={t('d.routes.when_unknown')} extra={t('d.routes.when_unknown_text')}>
          <Radio.Group options={['HOLD', 'RERUN'].map((value) => ({ value, label: t(`d.policy.${value}`) }))} />
        </Form.Item>
        <Collapse
          items={[
            {
              key: 'limits',
              label: t('d.routes.limits'),
              forceRender: true,
              children: (
                <>
                  {NUMBERS.map((name) => (
                    <Form.Item key={name} name={['settings', name]} label={t(`d.setting.${name}`)} rules={[{ required: true }]}>
                      <InputNumber min={0} precision={0} className="!w-40" />
                    </Form.Item>
                  ))}
                  <Form.Item name={['settings', 'fetchVariables']} label={t('d.setting.fetchVariables')} extra={t('d.setting.fetchVariables.text')}>
                    <Select mode="tags" open={false} suffixIcon={null} />
                  </Form.Item>
                  <Form.Item name={['settings', 'requiredCapabilities']} label={t('d.setting.requiredCapabilities')}>
                    <Select mode="tags" open={false} suffixIcon={null} />
                  </Form.Item>
                  <Form.Item name={['settings', 'allowFallback']} label={t('d.setting.allowFallback')} valuePropName="checked">
                    <Switch />
                  </Form.Item>
                  <Form.Item name={['settings', 'streamEnabled']} label={t('d.setting.streamEnabled')} extra={t('d.setting.streamEnabled.text')} valuePropName="checked">
                    <Switch />
                  </Form.Item>
                </>
              ),
            },
            {
              key: 'guardrail',
              label: t('d.routes.guardrail'),
              forceRender: true,
              children: (
                <>
                  <Typography.Paragraph type="secondary">{t('d.routes.guardrail_text')}</Typography.Paragraph>
                  <Form.Item name={['guardrail', 'enabled']} label={t('d.guardrail.enabled')} valuePropName="checked">
                    <Switch />
                  </Form.Item>
                  <Space wrap size="large">
                    {SHARES.map((name) => (
                      <Form.Item key={name} name={['guardrail', name]} label={t(`d.guardrail.${name}`)} rules={[{ required: true }]}>
                        <InputNumber min={0} max={100} precision={2} addonAfter="%" className="!w-40" />
                      </Form.Item>
                    ))}
                    {GUARD_NUMBERS.map((name) => (
                      <Form.Item key={name} name={['guardrail', name]} label={t(`d.guardrail.${name}`)} rules={[{ required: true }]}>
                        <InputNumber min={0} precision={0} className="!w-40" />
                      </Form.Item>
                    ))}
                  </Space>
                </>
              ),
            },
          ]}
        />
      </Form>
    </Drawer>
  )
}
