import { Spin } from 'antd'
import { Suspense } from 'react'
import GetMeProvider from './get-me'
import Theme from './theme'

export default function Providers({ children }) {
  return (
    <Theme>
      <Suspense fallback={<Spin fullscreen />}>
        <GetMeProvider>{children}</GetMeProvider>
      </Suspense>
    </Theme>
  )
}
