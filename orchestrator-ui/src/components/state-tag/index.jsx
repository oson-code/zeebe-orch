import { Tag } from 'antd'
import { useTranslation } from 'react-i18next'

const COLORS = {
  HELD: 'gold',
  QUARANTINED: 'red',
  SUSPECT: 'orange',
  LOST: 'volcano',
  FAILED: 'red',
  ERROR_THROWN: 'purple',
  EXPIRED: 'default',
  CANCELLED: 'default',
  COMPLETED: 'green',
  CLAIMED: 'blue',
  SETTLING: 'cyan',
  PUBLISHED: 'geekblue',
  RERUN_APPROVED: 'cyan',
  ACTIVE: 'green',
  REGISTERED: 'blue',
  DEGRADED: 'orange',
  DRAINING: 'gold',
  DRAINED: 'default',
  EVICTED: 'red',
  RUNNING: 'green',
  STOPPED: 'default',
  READY: 'green',
  BUILDING: 'blue',
  IN_DOUBT: 'gold',
  STARTED: 'gold',
  DONE: 'green',
}

/** A state in the reader's language. The color only repeats what the word says. */
export default function StateTag({ state }) {
  const { t } = useTranslation()
  return <Tag color={COLORS[state] ?? 'default'}>{t(`d.state.${state}`, state)}</Tag>
}
