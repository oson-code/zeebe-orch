import {
  ApartmentOutlined,
  AuditOutlined,
  CodeOutlined,
  DashboardOutlined,
  KeyOutlined,
  LogoutOutlined,
  MenuOutlined,
  MoonOutlined,
  SunOutlined,
  TeamOutlined,
  ThunderboltOutlined,
  UnorderedListOutlined,
} from '@ant-design/icons'
import { Button, Drawer, Grid, Layout, Menu, Space, Typography, theme } from 'antd'
import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Outlet, useLocation, useNavigate } from 'react-router-dom'
import { ENDPOINTS, ROLES } from '@/config.js'
import LanguagePicker from '~containers/language-picker'
import { usePostQuery } from '~hooks/api'
import { useThemeStore, useUserStore } from '~store'
import { hasRole, hasRoleEverywhere } from '~utils'

const { Sider, Header, Content } = Layout
const WIDTH = 232

const canLook = (user) => hasRole(user, ROLES.viewer)

const PAGES = [
  { path: '/dashboard/overview', icon: <DashboardOutlined />, label: 'd.menu.overview', visible: canLook },
  { path: '/dashboard/jobs', icon: <UnorderedListOutlined />, label: 'd.menu.jobs', visible: canLook },
  { path: '/dashboard/workers', icon: <ThunderboltOutlined />, label: 'd.menu.workers', visible: canLook },
  { path: '/dashboard/routes', icon: <ApartmentOutlined />, label: 'd.menu.routes', visible: canLook },
  { path: '/dashboard/code', icon: <CodeOutlined />, label: 'd.menu.code', visible: canLook },
  { path: '/dashboard/secrets', icon: <KeyOutlined />, label: 'd.menu.secrets', visible: (user) => hasRole(user, ROLES.operator) },
  { path: '/dashboard/access', icon: <TeamOutlined />, label: 'd.menu.access', visible: (user) => hasRoleEverywhere(user, ROLES.admin) },
  { path: '/dashboard/audit', icon: <AuditOutlined />, label: 'd.menu.audit', visible: (user) => hasRoleEverywhere(user, ROLES.viewer) },
]

/** The menu beside the page on a desktop, in a drawer on a phone. */
export default function MainLayout() {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const mobile = !Grid.useBreakpoint().md
  const [open, setOpen] = useState(false)
  const { token } = theme.useToken()
  const { user, clearUser } = useUserStore()
  const { themeMode, setThemeMode } = useThemeStore()
  const { mutateAsync: signOut } = usePostQuery()
  const dark = themeMode === 'dark'

  const leave = async () => {
    await signOut({ url: ENDPOINTS.logout })
    clearUser()
    navigate('/auth', { replace: true })
  }
  const pages = PAGES.filter((page) => page.visible(user))
  const menu = (
    <>
      <div className="flex h-16 items-center gap-2 px-6 text-base font-semibold text-white">
        <img src="/favicon.svg" alt="" className="size-7" />
        zeebe-orch
      </div>
      <Menu
        theme="dark"
        mode="inline"
        selectedKeys={pages.map((page) => page.path).filter((path) => pathname.startsWith(path))}
        items={pages.map((page) => ({ key: page.path, icon: page.icon, label: t(page.label) }))}
        style={{ background: 'transparent', borderInlineEnd: 0 }}
        onClick={({ key }) => {
          navigate(key)
          setOpen(false)
        }}
      />
    </>
  )
  return (
    <Layout className="min-h-dvh">
      {mobile ? (
        <Drawer open={open} placement="left" width={260} onClose={() => setOpen(false)} styles={{ body: { padding: 0, background: dark ? '#1f2026' : '#0E5456' }, header: { display: 'none' } }}>
          {menu}
        </Drawer>
      ) : (
        <Sider width={WIDTH} className="!fixed inset-y-0 left-0 z-20 overflow-auto">
          {menu}
        </Sider>
      )}
      <Layout style={{ marginLeft: mobile ? 0 : WIDTH }}>
        <Header className="sticky top-0 z-10 flex items-center justify-between gap-2 !px-4" style={{ background: token.colorBgContainer, borderBottom: `1px solid ${token.colorBorderSecondary}` }}>
          <Space>
            {mobile && <Button type="text" icon={<MenuOutlined />} aria-label={t('d.menu.open')} onClick={() => setOpen(true)} />}
            <Typography.Text strong>{user?.name}</Typography.Text>
          </Space>
          <Space size="small">
            <LanguagePicker />
            <Button type="text" aria-label={t('d.header.theme')} icon={dark ? <SunOutlined /> : <MoonOutlined />} onClick={() => setThemeMode(dark ? 'light' : 'dark')} />
            <Button type="text" aria-label={t('d.header.sign_out')} icon={<LogoutOutlined />} onClick={() => void leave()} />
          </Space>
        </Header>
        <Content className="p-3 md:p-6">
          <Outlet />
        </Content>
      </Layout>
    </Layout>
  )
}
