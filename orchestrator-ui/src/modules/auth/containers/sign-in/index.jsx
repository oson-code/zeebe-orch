import { Alert, Button, Card, Divider, Form, Input, Typography } from 'antd'
import { get } from 'lodash'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { BASE_URL, ENDPOINTS, KEYS } from '@/config.js'
import LanguagePicker from '~containers/language-picker'
import { errorMessage, useGetQuery, usePostQuery } from '~hooks/api'
import { useUserStore } from '~store'

const UNAUTHENTICATED = 401

/** Offers what the server is set up for: a password, single sign-on, or both. */
export default function SignIn() {
  const { t } = useTranslation()
  const { setUser } = useUserStore()
  const { data: methods, error: unreachable } = useGetQuery({ url: ENDPOINTS.signInMethods, queryProps: { queryKey: [KEYS.signInMethods] } })
  const { mutate: signIn, isPending, error } = usePostQuery({ silent: true })
  const [params] = useSearchParams()
  // the answer is the same for a wrong name, a wrong password and a locked account
  const problem = get(error, 'response.status') === UNAUTHENTICATED ? t('d.sign_in.refused') : error || unreachable ? errorMessage(error ?? unreachable) : params.has('failed') && t('d.sign_in.sso_failed')
  return (
    <Card className="w-full max-w-sm">
      <div className="mb-6 flex items-center justify-between">
        <div className="flex items-center gap-2">
          <img src="/favicon.svg" alt="" className="size-8" />
          <Typography.Title level={4} style={{ margin: 0 }}>
            zeebe-orch
          </Typography.Title>
        </div>
        <LanguagePicker />
      </div>
      {problem && <Alert type="error" showIcon className="!mb-4" message={problem} role="alert" />}
      {methods?.basic && (
        <Form layout="vertical" requiredMark={false} onFinish={(attributes) => signIn({ url: ENDPOINTS.login, attributes }, { onSuccess: setUser })}>
          <Form.Item name="username" label={t('d.sign_in.username')} rules={[{ required: true }]}>
            <Input autoComplete="username" />
          </Form.Item>
          <Form.Item name="password" label={t('d.sign_in.password')} rules={[{ required: true }]}>
            <Input.Password autoComplete="current-password" />
          </Form.Item>
          <Button type="primary" htmlType="submit" block loading={isPending}>
            {t('d.sign_in.submit')}
          </Button>
        </Form>
      )}
      {methods?.basic && methods?.oidcUrl && <Divider plain>{t('d.sign_in.or')}</Divider>}
      {methods?.oidcUrl && (
        <Button block href={`${BASE_URL}${methods.oidcUrl}`}>
          {methods.oidcName}
        </Button>
      )}
    </Card>
  )
}
