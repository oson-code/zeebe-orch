import { ProTable } from '@ant-design/pro-components'
import { useRef } from 'react'
import { api } from '~hooks/api/api'

const PAGE_SIZE = 20

/** The one table every paged list uses. It reads pages of `content` and `totalElements`, and asks with `pageNumber` (from 0) and `pageSize`. */
export default function Datagrid({ url, params = {}, actionRef, rowKey = 'id', ...rest }) {
  const own = useRef()
  const load = async ({ current = 1, pageSize = PAGE_SIZE, ...filters }) => {
    const { data } = await api.get(url, { params: { ...filters, pageNumber: current - 1, pageSize } })
    return { data: data.content, total: data.totalElements, success: true }
  }
  return (
    <ProTable
      actionRef={actionRef ?? own}
      rowKey={rowKey}
      params={params}
      request={load}
      search={false}
      options={{ density: false, setting: false, reload: true }}
      pagination={{ defaultPageSize: PAGE_SIZE, showSizeChanger: true }}
      scroll={{ x: 'max-content' }}
      cardBordered
      {...rest}
    />
  )
}
