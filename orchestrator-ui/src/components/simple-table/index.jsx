import { Table } from 'antd'

/** A short list that arrives as a whole. */
export default function SimpleTable({ rowKey = 'id', ...rest }) {
  return <Table rowKey={rowKey} size="middle" scroll={{ x: 'max-content' }} pagination={{ hideOnSinglePage: true, defaultPageSize: 20 }} {...rest} />
}
