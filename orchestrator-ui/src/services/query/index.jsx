import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useUserStore } from '~store'

const client = new QueryClient({ defaultOptions: { queries: { refetchOnWindowFocus: false, retry: 1, staleTime: 2_000 } } })

// what one person saw must not wait here for the next one
useUserStore.subscribe(({ user }, before) => {
  if (!user && before.user) {
    client.clear()
  }
})

export default function Query({ children }) {
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>
}
