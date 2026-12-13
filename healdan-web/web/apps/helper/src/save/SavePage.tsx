// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { t } from '../strings'

/** Save to Healdan, which the helper opens at /helper/save (the helper's Save page spec, section 6.2). Its heading alone for now. */
export function SavePage() {
  return <h1>{t('helper.save.title')}</h1>
}
