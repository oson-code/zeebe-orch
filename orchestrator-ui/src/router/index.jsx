import { Spin } from 'antd'
import { lazy, Suspense } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { IsAuth, IsGuest } from '~services/auth'

const AuthLayout = lazy(() => import('~layouts/auth'))
const MainLayout = lazy(() => import('~layouts/main'))
const AuthModule = lazy(() => import('~modules/auth'))
const DashboardModule = lazy(() => import('~modules/dashboard'))

/** Signed in: the dashboard. Signed out: the sign-in page. */
export default function Router() {
  return (
    <Suspense fallback={<Spin spinning fullscreen />}>
      <IsAuth>
        <Routes>
          <Route element={<MainLayout />}>
            <Route path="/dashboard/*" element={<DashboardModule />} />
            <Route path="*" element={<Navigate to="/dashboard/overview" replace />} />
          </Route>
        </Routes>
      </IsAuth>
      <IsGuest>
        <Routes>
          <Route element={<AuthLayout />}>
            <Route path="/auth/*" element={<AuthModule />} />
            <Route path="*" element={<Navigate to="/auth" replace />} />
          </Route>
        </Routes>
      </IsGuest>
    </Suspense>
  )
}
