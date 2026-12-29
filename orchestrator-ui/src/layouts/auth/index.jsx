import { theme } from 'antd'
import { Outlet } from 'react-router-dom'

export default function AuthLayout() {
  const { token } = theme.useToken()
  return (
    <main className="flex min-h-dvh items-center justify-center p-4" style={{ background: token.colorBgLayout }}>
      <Outlet />
    </main>
  )
}
