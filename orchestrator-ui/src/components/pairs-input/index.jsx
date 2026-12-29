import { DeleteOutlined, PlusOutlined } from '@ant-design/icons'
import { Button, Form, Input } from 'antd'
import { useTranslation } from 'react-i18next'

/** Names with values, as rows of a form. `renderValue` replaces the text field of the value. */
export default function PairsInput({ name, label, extra, namePlaceholder, valuePlaceholder, renderValue }) {
  const { t } = useTranslation()
  return (
    <Form.Item label={label} extra={extra}>
      <Form.List name={name}>
        {(fields, { add, remove }) => (
          <div className="flex flex-col gap-2">
            {fields.map((field) => (
              <div key={field.key} className="flex items-start gap-2">
                <Form.Item name={[field.name, 'name']} noStyle rules={[{ required: true }]}>
                  <Input placeholder={namePlaceholder ?? t('d.common.name')} aria-label={namePlaceholder ?? t('d.common.name')} />
                </Form.Item>
                <Form.Item name={[field.name, 'value']} noStyle rules={[{ required: true }]}>
                  {renderValue ?? <Input placeholder={valuePlaceholder ?? t('d.common.value')} aria-label={valuePlaceholder ?? t('d.common.value')} />}
                </Form.Item>
                <Button type="text" icon={<DeleteOutlined />} aria-label={t('d.common.remove')} onClick={() => remove(field.name)} />
              </div>
            ))}
            <Button type="dashed" size="small" className="self-start" icon={<PlusOutlined />} onClick={() => add()}>
              {t('d.common.add')}
            </Button>
          </div>
        )}
      </Form.List>
    </Form.Item>
  )
}
