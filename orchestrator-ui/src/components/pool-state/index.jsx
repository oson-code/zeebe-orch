import { Tag } from 'antd'
import { useTranslation } from 'react-i18next'
import StateTag from '~components/state-tag'

/** A pool keeps only what was asked of it, not whether its last job is done. So a drained one says just that it gets no new jobs. */
export default function PoolState({ state }) {
  const { t } = useTranslation()
  return state === 'RUNNING' ? <StateTag state={state} /> : <Tag>{t('d.pools.paused')}</Tag>
}
