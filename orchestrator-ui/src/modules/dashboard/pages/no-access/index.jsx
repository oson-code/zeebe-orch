import { Button, Result, Typography } from 'antd'
import { useTranslation } from 'react-i18next'
import { useUserStore } from '~store'

/** For people whom the identity provider knows and nobody gave any rights yet. */
export default function Index() {
  const { t } = useTranslation()
  const user = useUserStore((state) => state.user)
  const external = user.type === 'OIDC_SUBJECT'
  return (
    <Result
      status="info"
      title={t('d.no_access.title')}
      subTitle={t(external ? 'd.no_access.text' : 'd.forbidden.text')}
      extra={
        <Button type="primary" onClick={() => window.location.reload()}>
          {t('d.no_access.again')}
        </Button>
      }
    >
      {external && (
        <Typography.Paragraph className="!mb-0 text-center" copyable={{ text: user.id }}>
          <Typography.Text code>{user.id}</Typography.Text>
        </Typography.Paragraph>
      )}
    </Result>
  )
}
