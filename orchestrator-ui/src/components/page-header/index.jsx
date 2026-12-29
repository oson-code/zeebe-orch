import { Typography } from 'antd'

/** The title of a page, with its buttons. */
export default function PageHeader({ title, description, extra }) {
  return (
    <header className="mb-4 flex flex-wrap items-start justify-between gap-3">
      <div>
        <Typography.Title level={3} style={{ margin: 0 }}>
          {title}
        </Typography.Title>
        {description && <Typography.Text type="secondary">{description}</Typography.Text>}
      </div>
      {extra && <div className="flex flex-wrap gap-2">{extra}</div>}
    </header>
  )
}
