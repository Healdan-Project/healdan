// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useMutation, useQueryClient } from '@tanstack/react-query'
import { apiPath, type components } from '@healdan/api'
import { formatVersion, t, toast } from '@healdan/ui'
import { invalidateDocumentLists } from '../actions/refresh'
import { keys } from '../queries'
import { useApi } from '../services'

type DocumentView = components['schemas']['DocumentView']

/**
 * Restore This Version (user app gaps spec 5.2): `POST …/versions/{version}/restore`, given a row's `version`, which makes
 * that row's file a new version at the top. Done, it says so in a toast and the document's answer is its new state; done
 * or refused, the document, its versions and every list that shows it are asked again, as a refusal usually means the
 * document isn't what the page showed (someone checked it out). The caller shows a refusal.
 */
export function useRestoreVersion(docNumber: number) {
  const api = useApi()
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (version: string) => api.send<DocumentView>('POST', apiPath`/v1/documents/${docNumber}/versions/${version}/restore`),
    onSuccess: (restored, version) => {
      queryClient.setQueryData(keys.document(docNumber), restored)
      toast(t('restore.done', { from: formatVersion(version), to: formatVersion(restored.version) }))
    },
    // A new file can change the name and size that pair the document with an email's attachment, so it's named once restored
    onSettled: (restored) => void invalidateDocumentLists(queryClient, restored ? [docNumber] : []),
  })
}
