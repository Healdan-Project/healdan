// SPDX-FileCopyrightText: 2027 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// The apps name LogicalDOC only to credit it (issue #466): anywhere else, its name reads as if Healdan still needed a
// LogicalDOC product, or LogicalDOC endorsed Healdan. This reads every catalogue as text, and fails on a string that
// names it and isn't a credit, and on a credit that's gone.

import assert from 'node:assert/strict'
import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { test } from 'node:test'

const web = join(fileURLToPath(import.meta.url), '..', '..')

const CREDITS = ['admin.about.trademarkLine', 'signin.credit.basedOn', 'signin.credit.logicaldoc']

/** Each catalogue: every app's and every package's strings/en-US.ts */
const catalogues = ['apps', 'packages'].flatMap((kind) =>
  readdirSync(join(web, kind))
    .map((name) => join(web, kind, name, 'src', 'strings', 'en-US.ts'))
    .filter((file) => existsSync(file)),
)

/** The keys whose text names LogicalDOC: a comment doesn't count, nor a key's own name, nor a Java package's */
function naming(text) {
  const found = new Set()
  let key = ''
  for (const line of text.split('\n')) {
    if (line.trim().startsWith('//')) continue
    const start = /^\s*'?([\w.-]+)'?:/.exec(line)
    if (start) key = start[1]
    const said = (start ? line.slice(start[0].length) : line).replaceAll('com.logicaldoc', '')
    if (/logicaldoc/i.test(said)) found.add(key)
  }
  return [...found]
}

test('the catalogues name LogicalDOC only in the credits', () => {
  assert.ok(catalogues.length >= 4, 'found the catalogues')
  assert.deepEqual(catalogues.flatMap((file) => naming(readFileSync(file, 'utf8'))).sort(), CREDITS)
})

test('a string that names LogicalDOC is found, on its own line too, and a comment or a Java package is not', () => {
  const text = ["  // LogicalDOC's task", "  'a.package': 'Such as com.logicaldoc.core',", "  'a.logicaldoc': 'Indexer',", "  'a.one': \"LogicalDOC's Indexer\",", "  'a.two':", "    'Based on LOGICALDOC',"].join('\n')
  assert.deepEqual(naming(text), ['a.one', 'a.two'])
})
