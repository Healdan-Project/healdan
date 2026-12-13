// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it, vi } from 'vitest'
import { connectBridge } from './bridge'

const REQUEST = '{"type":"request","app":"Word","name":"Engagement letter","formats":["docx"],"defaultFormat":"docx","docNumber":null}'

function helperWindow() {
  const invoke = vi.fn<(text: string) => void>()
  const win = { invokeCSharpAction: invoke, location: { search: '' } } as unknown as Window
  return { win, invoke }
}

describe('the bridge inside the helper', () => {
  it('sends ready once at connect and resolves the first request', async () => {
    const { win, invoke } = helperWindow()
    const bridge = connectBridge(win)
    expect(invoke).toHaveBeenCalledTimes(1)
    expect(invoke.mock.calls.map(([text]) => JSON.parse(text))).toEqual([{ type: 'ready', version: 1 }])

    win.healdanHelper!.receive(REQUEST)
    await expect(bridge.request).resolves.toEqual({ app: 'Word', name: 'Engagement letter', formats: ['docx'], defaultFormat: 'docx', docNumber: null })
  })

  it('ignores text that is not a request, and later requests', async () => {
    const { win } = helperWindow()
    const bridge = connectBridge(win)
    for (const bad of ['not json', '[]', 'null', '{"type":"other"}', '{"type":"request","app":1,"name":"x","formats":[],"defaultFormat":null,"docNumber":null}',
      '{"type":"request","app":"Word","name":"x","formats":[1],"defaultFormat":null,"docNumber":null}',
      '{"type":"request","app":"Word","name":"x","formats":[],"defaultFormat":null,"docNumber":1.5}']) {
      expect(() => win.healdanHelper!.receive(bad)).not.toThrow()
    }
    win.healdanHelper!.receive(REQUEST)
    win.healdanHelper!.receive(REQUEST.replace('Engagement letter', 'Second'))
    await expect(bridge.request).resolves.toMatchObject({ name: 'Engagement letter' })
  })

  it('takes a request whose nulls are left out', async () => {
    const { win } = helperWindow()
    const bridge = connectBridge(win)
    win.healdanHelper!.receive('{"type":"request","app":"LibreOffice","name":"Letter","formats":["odt"]}')
    await expect(bridge.request).resolves.toEqual({ app: 'LibreOffice', name: 'Letter', formats: ['odt'], defaultFormat: null, docNumber: null })
  })

  it('lets an answer that could not be delivered be sent again', () => {
    const { win, invoke } = helperWindow()
    const bridge = connectBridge(win)
    invoke.mockImplementationOnce(() => {
      throw new Error('not ready')
    })
    expect(() => bridge.send({ type: 'cancel' })).toThrow('not ready')
    bridge.send({ type: 'cancel' })
    bridge.send({ type: 'local' })
    expect(invoke.mock.calls.map(([text]) => JSON.parse(text))).toEqual([{ type: 'ready', version: 1 }, { type: 'cancel' }, { type: 'cancel' }])
  })

  it('sends one outcome only', () => {
    const { win, invoke } = helperWindow()
    const bridge = connectBridge(win)
    bridge.send({ type: 'cancel' })
    bridge.send({ type: 'local' })
    expect(invoke).toHaveBeenCalledTimes(2)
    expect(invoke.mock.calls.map(([text]) => JSON.parse(text))).toEqual([{ type: 'ready', version: 1 }, { type: 'cancel' }])
  })
})

describe('the bridge in a plain browser', () => {
  function plain(search: string) {
    return { location: { search } } as unknown as Window
  }

  it('reads the request from the address', async () => {
    const bridge = connectBridge(plain('?name=Letter&formats=odt,docx'))
    await expect(bridge.request).resolves.toEqual({ name: 'Letter', formats: ['odt', 'docx'], defaultFormat: null, docNumber: null, app: 'LibreOffice' })
  })

  it('reads the other parameters, and mends odd ones', async () => {
    const bridge = connectBridge(plain('?formats=,odt,&defaultFormat=odt&docNumber=12&app=Word'))
    await expect(bridge.request).resolves.toEqual({ name: '', formats: ['odt'], defaultFormat: 'odt', docNumber: 12, app: 'Word' })
    const odd = connectBridge(plain('?docNumber=abc'))
    await expect(odd.request).resolves.toMatchObject({ docNumber: null })
  })

  it('keeps sent messages for a test, one outcome only', () => {
    const win = plain('')
    const bridge = connectBridge(win)
    bridge.send({ type: 'ready', version: 1 })
    bridge.send({ type: 'local' })
    bridge.send({ type: 'cancel' })
    expect(win.healdanHelper!.sent).toEqual([{ type: 'ready', version: 1 }, { type: 'local' }])
  })
})
