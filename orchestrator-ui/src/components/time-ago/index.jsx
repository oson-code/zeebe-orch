import { Tooltip } from 'antd'
import dayjs from 'dayjs'
import { formatTime } from '~utils'

export default function TimeAgo({ value }) {
  return value ? (
    <Tooltip title={formatTime(value)}>
      <time dateTime={value}>{dayjs(value).fromNow()}</time>
    </Tooltip>
  ) : (
    '—'
  )
}
