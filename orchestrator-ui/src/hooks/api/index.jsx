import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { App } from 'antd'
import { get, isEmpty } from 'lodash'
import { api } from './api'

/** The server's own words for a refusal, with the fields it means. */
export function errorMessage(error) {
  const fields = get(error, 'response.data.fields')
  const message = get(error, 'response.data.message') || error.message
  const details = isEmpty(fields) ? [] : Object.entries(fields).map(([name, problem]) => `${name}: ${problem}`)
  return [message, ...details].join('\n')
}

/** A GET, cached under queryProps.queryKey. */
export function useGetQuery({ url, params, queryProps = {} }) {
  return useQuery({ queryFn: async () => (await api.get(url, { params })).data, ...queryProps })
}

function useWrite(method, { queryKeys = [], silent = false } = {}) {
  const client = useQueryClient()
  const { notification } = App.useApp()
  return useMutation({
    mutationFn: async ({ url, attributes }) => (await api.request({ method, url, data: attributes })).data,
    onSuccess: () => Promise.all(queryKeys.map((key) => client.invalidateQueries({ queryKey: [key] }))),
    onError: (error) => {
      if (!silent) {
        notification.error({ message: <span className="whitespace-pre-line">{errorMessage(error)}</span> })
      }
    },
  })
}

export const usePostQuery = (options) => useWrite('post', options)
export const usePutQuery = (options) => useWrite('put', options)
export const useDeleteQuery = (options) => useWrite('delete', options)
