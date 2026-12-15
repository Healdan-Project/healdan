// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it, vi } from 'vitest'
import { connectBridge, openRequest, pageOf, propertiesRequest, saveRequest } from './bridge'

const REQUEST = '{"type":"request","app":"Word","name":"Engagement letter","formats":["docx"],"defaultFormat":"docx","docNumber":null}'

function helperWindow() {
  const invoke = vi.fn<(text: string) => void>()
  const win = { invokeCSharpAction: invoke, location: { search: '' } } as unknown as Window
  return { win, invoke }
}

describe('the bridge inside the helper', () => {
  it('sends ready once at connect and resolves the first request', async () => {
    const { win, invoke } = helperWindow()
    const bridge = connectBridge(saveRequest, win)
    expect(invoke).toHaveBeenCalledTimes(1)
    expect(invoke.mock.calls.map(([text]) => JSON.parse(text))).toEqual([{ type: 'ready', version: 1 }])

    win.healdanHelper!.receive(REQUEST)
    await expect(bridge.request).resolves.toEqual({ app: 'Word', name: 'Engagement letter', formats: ['docx'], defaultFormat: 'docx', docNumber: null })
  })

  it('ignores text that is not a request, and later requests', async () => {
    const { win } = helperWindow()
    const bridge = connectBridge(saveRequest, win)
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
    const bridge = connectBridge(saveRequest, win)
    win.healdanHelper!.receive('{"type":"request","app":"LibreOffice","name":"Letter","formats":["odt"]}')
    await expect(bridge.request).resolves.toEqual({ app: 'LibreOffice', name: 'Letter', formats: ['odt'], defaultFormat: null, docNumber: null })
  })

  it('lets an answer that could not be delivered be sent again', () => {
    const { win, invoke } = helperWindow()
    const bridge = connectBridge(saveRequest, win)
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
    const bridge = connectBridge(saveRequest, win)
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
    const bridge = connectBridge(saveRequest, plain('?name=Letter&formats=odt,docx'))
    await expect(bridge.request).resolves.toEqual({ name: 'Letter', formats: ['odt', 'docx'], defaultFormat: null, docNumber: null, app: 'LibreOffice' })
  })

  it('reads the other parameters, and mends odd ones', async () => {
    const bridge = connectBridge(saveRequest, plain('?formats=,odt,&defaultFormat=odt&docNumber=12&app=Word'))
    await expect(bridge.request).resolves.toEqual({ name: '', formats: ['odt'], defaultFormat: 'odt', docNumber: 12, app: 'Word' })
    const odd = connectBridge(saveRequest, plain('?docNumber=abc'))
    await expect(odd.request).resolves.toMatchObject({ docNumber: null })
  })

  it('keeps sent messages for a test, one outcome only', () => {
    const win = plain('')
    const bridge = connectBridge(saveRequest, win)
    bridge.send({ type: 'ready', version: 1 })
    bridge.send({ type: 'local' })
    bridge.send({ type: 'cancel' })
    expect(win.healdanHelper!.sent).toEqual([{ type: 'ready', version: 1 }, { type: 'local' }])
  })
})

describe('pageOf', () => {
  it('knows the three pages, with or without a trailing slash, and nothing else', () => {
    expect(pageOf('/helper/save')).toBe('save')
    expect(pageOf('/helper/open')).toBe('open')
    expect(pageOf('/helper/open/')).toBe('open')
    expect(pageOf('/helper/properties/')).toBe('properties')
    for (const path of ['/helper/', '/helper', '/helper/save/more', '/helper/opened', '/open', '']) expect(pageOf(path)).toBeNull()
  })
})

describe('the open and properties requests', () => {
  it('an open request needs a boolean fromApp and an array of strings for editable, which null or left out is none', () => {
    expect(openRequest.read({ type: 'request', fromApp: true, editable: ['.docx'] })).toEqual({ fromApp: true, editable: ['.docx'] })
    expect(openRequest.read({ fromApp: false, editable: [] })).toEqual({ fromApp: false, editable: [] })
    // The helper's JSON leaves a null editable out, as from its tray with no office app
    expect(openRequest.read({ fromApp: false })).toEqual({ fromApp: false, editable: [] })
    expect(openRequest.read({ fromApp: true, editable: null })).toEqual({ fromApp: true, editable: [] })
    // Extensions are compared in lower case
    expect(openRequest.read({ fromApp: true, editable: ['.DOCX', '.Odt'] })).toEqual({ fromApp: true, editable: ['.docx', '.odt'] })
    for (const bad of [{}, { fromApp: 1, editable: [] }, { fromApp: true, editable: '.docx' }, { fromApp: true, editable: [1] }]) {
      expect(openRequest.read(bad)).toBeNull()
    }
  })

  it('a properties request needs a whole docNumber, and one left out, 0 or below is 0, no document', () => {
    expect(propertiesRequest.read({ docNumber: 10377 })).toEqual({ docNumber: 10377 })
    for (const none of [{}, { docNumber: 0 }, { docNumber: -1 }, { docNumber: null }]) expect(propertiesRequest.read(none)).toEqual({ docNumber: 0 })
    for (const bad of [{ docNumber: 1.5 }, { docNumber: '5' }]) {
      expect(propertiesRequest.read(bad)).toBeNull()
    }
  })

  it('in a plain browser the open request comes from ?fromApp=1&editable=.docx%2C.xlsx', async () => {
    const win = { location: { search: '?fromApp=1&editable=.docx%2C.xlsx' } } as unknown as Window
    await expect(connectBridge(openRequest, win).request).resolves.toEqual({ fromApp: true, editable: ['.docx', '.xlsx'] })
    const none = { location: { search: '' } } as unknown as Window
    await expect(connectBridge(openRequest, none).request).resolves.toEqual({ fromApp: false, editable: [] })
  })

  it('in a plain browser the properties request comes from ?docNumber=10377', async () => {
    const win = { location: { search: '?docNumber=10377' } } as unknown as Window
    await expect(connectBridge(propertiesRequest, win).request).resolves.toEqual({ docNumber: 10377 })
  })

  it('inside the helper an open request resolves, and a request of another page is ignored', async () => {
    const { win } = helperWindow()
    const bridge = connectBridge(openRequest, win)
    win.healdanHelper!.receive(REQUEST)
    win.healdanHelper!.receive('{"type":"request","fromApp":false,"editable":[".odt"]}')
    await expect(bridge.request).resolves.toEqual({ fromApp: false, editable: ['.odt'] })
  })
})
