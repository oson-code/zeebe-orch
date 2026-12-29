import { theme } from 'antd'

export default function JsonView({ value }) {
  const { token } = theme.useToken()
  return (
    <pre className="m-0 max-h-80 overflow-auto rounded-lg p-3 text-xs" style={{ background: token.colorFillTertiary }}>
      {typeof value === 'string' ? value : JSON.stringify(value, null, 2)}
    </pre>
  )
}
