// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

// The shell's read view of a document's properties (packages/shell/src/details/DocumentProperties.tsx) lists each property the
// firm added after the built-in ones, which it knows by a set of names copied from healdan-core's
// ProfileSchema.BUILT_IN. A name added there and not here would show a built-in property twice, or not at all, so this
// fails until the two hold the same names.

import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { test } from 'node:test'

const web = join(fileURLToPath(import.meta.url), '..', '..')
const healdan = join(web, '..', '..', 'healdan-core', 'src', 'main', 'java', 'com', 'logicaldoc', 'healdan')
const schema = readFileSync(join(healdan, 'profile', 'ProfileSchema.java'), 'utf8')
const constants = readFileSync(join(healdan, 'HealdanConstants.java'), 'utf8')
const view = readFileSync(join(web, 'packages', 'shell', 'src', 'details', 'DocumentProperties.tsx'), 'utf8')

/** ProfileSchema.BUILT_IN's names, each HealdanConstants constant read as the name it holds */
function serverNames() {
  const names = {}
  for (const [, constant, name] of constants.matchAll(/public static final String (ATTR_[A-Z_]+) = "([a-z0-9]+)";/g)) names[constant] = name
  const list = /BUILT_IN = List\.of\(([^)]*)\)/.exec(schema)
  assert.ok(list, 'ProfileSchema.java declares BUILT_IN as a List.of of HealdanConstants')
  return list[1].split(',').map((item) => {
    const constant = item.trim().replace(/^HealdanConstants\./, '')
    assert.ok(names[constant], `BUILT_IN's ${constant} is one of HealdanConstants' names`)
    return names[constant]
  })
}

/** The read view's set of built-in names */
function viewNames() {
  const set = /const builtIn = new Set\(\[([^\]]*)\]\)/.exec(view)
  assert.ok(set, 'DocumentProperties.tsx declares builtIn as a Set of names')
  return [...set[1].matchAll(/'([a-z0-9]+)'/g)].map(([, name]) => name)
}

test("the User app's read view knows the server's built-in properties by the same names", () => {
  const server = serverNames()
  assert.equal(server.length, 15)
  assert.deepEqual([...viewNames()].sort(), [...server].sort())
})
