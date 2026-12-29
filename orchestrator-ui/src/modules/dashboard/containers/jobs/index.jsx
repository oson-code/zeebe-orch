import { Input, Select } from 'antd'
import { omitBy } from 'lodash'
import { useRef } from 'react'
import { useTranslation } from 'react-i18next'
import { useSearchParams } from 'react-router-dom'
import { ENDPOINTS } from '@/config.js'
import PageHeader from '~components/page-header'
import StateTag from '~components/state-tag'
import TimeAgo from '~components/time-ago'
import Datagrid from '~containers/datagrid'
import { useSystem } from '~hooks/use-system'
import JobDetail from '../job-detail'

const STATES = ['HELD', 'QUARANTINED', 'PENDING', 'PUBLISHED', 'CLAIMED', 'SUSPECT', 'SETTLING', 'COMPLETED', 'FAILED', 'ERROR_THROWN', 'EXPIRED', 'LOST', 'RERUN_APPROVED', 'CANCELLED']
const TEXT_FILTERS = ['jobType', 'processInstanceKey', 'jobKey', 'workerId']
const LABELS = { jobType: 'd.common.job_type', processInstanceKey: 'd.jobs.process_instance', jobKey: 'd.jobs.job_key', workerId: 'd.jobs.worker' }

/** The runs of all jobs. Filters and the open run are part of the address, so that a view can be shared. */
export default function Jobs() {
  const { t } = useTranslation()
  const table = useRef()
  const { environments } = useSystem()
  const [search, setSearch] = useSearchParams()
  const { id, ...filters } = Object.fromEntries(search)
  const change = (changes) => setSearch(omitBy({ ...filters, id, ...changes }, (value) => !value), { replace: true })
  return (
    <>
      <PageHeader title={t('d.menu.jobs')} description={t('d.jobs.text')} />
      <div className="mb-4 flex flex-wrap gap-2">
        <Select
          className="min-w-44"
          allowClear
          placeholder={t('d.common.state')}
          aria-label={t('d.common.state')}
          value={filters.state}
          onChange={(state) => change({ state })}
          options={STATES.map((state) => ({ value: state, label: t(`d.state.${state}`) }))}
        />
        {environments.length > 1 && (
          <Select
            className="min-w-40"
            allowClear
            placeholder={t('d.common.environment')}
            aria-label={t('d.common.environment')}
            value={filters.environment}
            onChange={(environment) => change({ environment })}
            options={environments.map(({ name }) => ({ value: name }))}
          />
        )}
        {TEXT_FILTERS.map((name) => (
          <Input.Search key={name} className="!w-56" allowClear placeholder={t(LABELS[name])} aria-label={t(LABELS[name])} defaultValue={filters[name]} onSearch={(value) => change({ [name]: value.trim() })} />
        ))}
      </div>
      <Datagrid
        url={ENDPOINTS.dispatches}
        actionRef={table}
        params={filters}
        onRow={(row) => ({ onClick: () => change({ id: row.id }), className: 'cursor-pointer' })}
        columns={[
          { title: t('d.common.state'), dataIndex: 'state', render: (_, { state }) => <StateTag state={state} /> },
          {
            title: t('d.common.job_type'),
            dataIndex: 'jobType',
            render: (_, { id: run, jobType }) => (
              <button type="button" className="cursor-pointer border-0 bg-transparent p-0 text-left underline-offset-2 hover:underline" onClick={() => change({ id: run })}>
                {jobType}
              </button>
            ),
          },
          { title: t('d.jobs.process'), dataIndex: 'bpmnProcessId' },
          { title: t('d.jobs.process_instance'), dataIndex: 'processInstanceKey' },
          { title: t('d.jobs.attempt'), dataIndex: 'attempt' },
          { title: t('d.jobs.worker'), dataIndex: 'workerId' },
          { title: t('d.common.environment'), dataIndex: 'environment' },
          { title: t('d.common.tenant'), dataIndex: 'tenantId' },
          { title: t('d.jobs.created'), dataIndex: 'createdAt', render: (_, { createdAt }) => <TimeAgo value={createdAt} /> },
        ]}
      />
      <JobDetail id={id} onClose={() => change({ id: undefined })} onOpen={(run) => change({ id: run })} onChanged={() => table.current?.reload()} />
    </>
  )
}
