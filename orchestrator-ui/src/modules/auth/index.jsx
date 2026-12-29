import { Route, Routes } from 'react-router-dom'
import SignInPage from './pages/sign-in'

export default function AuthModule() {
  return (
    <Routes>
      <Route path="*" element={<SignInPage />} />
    </Routes>
  )
}
