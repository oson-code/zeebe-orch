import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router-dom'
import Providers from '~providers'
import Router from '~router'
import '~services/i18n'
import Query from '~services/query'
import './index.css'

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <Query>
        <Providers>
          <Router />
        </Providers>
      </Query>
    </BrowserRouter>
  </StrictMode>,
)
