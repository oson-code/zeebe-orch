import { Spin } from 'antd'
import { lazy, Suspense } from 'react'
import { Navigate, Route, Routes } from 'react-router-dom'
import { ROLES } from '@/config.js'
import { useRole, useRoleEverywhere } from '~hooks/use-role'

const OverviewPage = lazy(() => import('./pages/overview'))
const JobsPage = lazy(() => import('./pages/jobs'))
const WorkersPage = lazy(() => import('./pages/workers'))
const RoutesPage = lazy(() => import('./pages/routes'))
const CodePage = lazy(() => import('./pages/code'))
const CodeDetailPage = lazy(() => import('./pages/code-detail'))
const SecretsPage = lazy(() => import('./pages/secrets'))
const AccessPage = lazy(() => import('./pages/access'))
const AuditPage = lazy(() => import('./pages/audit'))
const ForbiddenPage = lazy(() => import('./pages/forbidden'))
const NoAccessPage = lazy(() => import('./pages/no-access'))

export default function DashboardModule() {
  const operator = useRole(ROLES.operator)
  const admin = useRoleEverywhere(ROLES.admin)
  const auditor = useRoleEverywhere(ROLES.viewer)
  const viewer = useRole(ROLES.viewer)
  return (
    <Suspense fallback={<Spin className="!mt-20 !block" />}>
      {viewer ? (
        <Routes>
          <Route path="overview" element={<OverviewPage />} />
          <Route path="jobs" element={<JobsPage />} />
          <Route path="workers" element={<WorkersPage />} />
          <Route path="routes" element={<RoutesPage />} />
          <Route path="code" element={<CodePage />} />
          <Route path="code/:id" element={<CodeDetailPage />} />
          <Route path="secrets" element={operator ? <SecretsPage /> : <ForbiddenPage />} />
          <Route path="access" element={admin ? <AccessPage /> : <ForbiddenPage />} />
          <Route path="audit" element={auditor ? <AuditPage /> : <ForbiddenPage />} />
          <Route path="*" element={<Navigate to="/dashboard/overview" replace />} />
        </Routes>
      ) : (
        <NoAccessPage />
      )}
    </Suspense>
  )
}
