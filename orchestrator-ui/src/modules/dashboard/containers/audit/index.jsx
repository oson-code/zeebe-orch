import { isEmpty } from 'lodash'
import { useTranslation } from 'react-i18next'
import { ENDPOINTS } from '@/config.js'
import JsonView from '~components/json-view'
import PageHeader from '~components/page-header'
import Datagrid from '~containers/datagrid'
import { formatTime } from '~utils'

const renderDetail = ({ detail }) => <JsonView value={detail} />

export default function Audit() {
  const { t } = useTranslation()
  return (
    <>
      <PageHeader title={t('d.menu.audit')} description={t('d.audit.text')} />
      <Datagrid
        url={ENDPOINTS.audit}
        expandable={{ expandedRowRender: renderDetail, rowExpandable: ({ detail }) => !isEmpty(detail) }}
        columns={[
          { title: t('d.audit.when'), dataIndex: 'occurredAt', render: (_, { occurredAt }) => formatTime(occurredAt) },
          { title: t('d.audit.who'), dataIndex: 'actor' },
          { title: t('d.audit.what'), dataIndex: 'action' },
          { title: t('d.audit.subject'), dataIndex: 'subjectId', render: (_, { subjectType, subjectId }) => [subjectType, subjectId].filter(Boolean).join(' ') },
        ]}
      />
    </>
  )
}
