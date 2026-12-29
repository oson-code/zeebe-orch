import { Form, Modal } from 'antd'
import { useId, useState } from 'react'
import { useTranslation } from 'react-i18next'

/**
 * A form in a dialog. `save` gets the values and returns a promise; the dialog closes when it succeeds.
 * Returns [the dialog, a function that opens it with first values].
 */
export function useFormDialog({ title, save, saving, children, okText, width }) {
  const { t } = useTranslation()
  const [form] = Form.useForm()
  // several dialogs of a page can have a field of the same name, and a label must find its own
  const name = useId()
  const [open, setOpen] = useState(false)
  const show = (values = {}) => {
    form.resetFields()
    form.setFieldsValue(values)
    setOpen(true)
  }
  const submit = async (values) => {
    try {
      await save(values)
      setOpen(false)
    } catch {
      // the hook has shown the reason, and what was typed stays
    }
  }
  const dialog = (
    <Modal open={open} title={title} width={width} okText={okText ?? t('d.common.save')} cancelText={t('d.common.cancel')} confirmLoading={saving} onOk={form.submit} onCancel={() => setOpen(false)} forceRender>
      <Form form={form} name={name} layout="vertical" onFinish={submit} className="!mt-4">
        {children}
      </Form>
    </Modal>
  )
  return [dialog, show]
}
