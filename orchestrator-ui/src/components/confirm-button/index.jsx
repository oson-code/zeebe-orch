import { Button, Popconfirm } from 'antd'
import { useTranslation } from 'react-i18next'

/** A button that says what will happen before it happens. */
export default function ConfirmButton({ question, onConfirm, children, ...button }) {
  const { t } = useTranslation()
  return (
    <Popconfirm title={question} okText={t('d.common.yes')} cancelText={t('d.common.no')} onConfirm={onConfirm} styles={{ root: { maxWidth: 360 } }}>
      <Button size="small" {...button}>
        {children}
      </Button>
    </Popconfirm>
  )
}
