// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useContext, useEffect, useRef, useState, type KeyboardEvent, type MutableRefObject, type ReactNode, type Ref, type RefObject } from 'react'
import {
  Collection,
  ComboBox as AriaComboBox,
  ComboBoxStateContext,
  Header,
  Input,
  ListBox,
  ListBoxItem,
  ListBoxSection,
  Popover,
} from 'react-aria-components'
import styles from './ComboBox.module.css'
import { OpensWhenOptionsCome } from './OpensWhenOptionsCome'

export interface ComboBoxOption {
  id: string
  /** The plain text a screen reader and type-ahead use */
  textValue: string
  icon?: ReactNode
  label: ReactNode
  /** Smaller and muted, at the end */
  meta?: ReactNode
  /**
   * Shown greyed out, and can't be picked: its `meta` says why. The arrow keys still reach it, so a screen reader reads
   * that reason; Enter and a click on it pick nothing, and the list stays open.
   */
  isDisabled?: boolean
}

export interface ComboBoxSection {
  id: string
  /** The section's name, which a screen reader hears; seen above its options unless `showTitle` is false */
  title: string
  showTitle?: boolean
  options: ComboBoxOption[]
}

export interface ComboBoxProps {
  'aria-label': string
  placeholder?: string
  /** What is typed: the box is controlled, and picking an option leaves it as it is */
  value: string
  onValueChange: (value: string) => void
  sections: ComboBoxSection[]
  /** An option was picked: the arrow keys and Enter, or a click */
  onSelect: (id: string) => void
  /** Enter with no option picked */
  onSubmit: (text: string) => void
  inputRef?: Ref<HTMLInputElement>
  /** What the list lines up with and takes its width from; the box itself by default */
  anchorRef?: RefObject<Element | null>
  className?: string
  inputClassName?: string
}

// Enter with no option under the arrow keys is the person's own words, which React Aria would only commit as a custom
// value and never report; the state says whether an option has the focus. Enter on an option that can't be picked does
// nothing at all: it's stopped before React Aria's own handler, which would otherwise close the list and lose the focus.
function SubmitInput({
  onSubmit,
  closerRef,
  unavailable,
  ...props
}: { onSubmit: (text: string) => void; closerRef: MutableRefObject<(() => void) | null>; unavailable: ReadonlySet<string> } & Record<string, unknown>) {
  const state = useContext(ComboBoxStateContext)
  // The caller's pick closes the list from outside the state
  useEffect(() => {
    closerRef.current = () => state?.close()
    return () => {
      closerRef.current = null
    }
  }, [closerRef, state])
  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    // Not while an input method is composing, when Enter picks a character
    if (event.key !== 'Enter' || event.nativeEvent.isComposing) return
    if (state?.selectionManager.focusedKey != null) return
    event.preventDefault()
    state?.close()
    onSubmit(event.currentTarget.value)
  }
  function onKeyDownCapture(event: KeyboardEvent<HTMLInputElement>) {
    const focused = state?.selectionManager.focusedKey
    if (event.key !== 'Enter' || event.nativeEvent.isComposing || focused == null || !unavailable.has(String(focused))) return
    event.preventDefault()
    event.stopPropagation()
  }
  return <Input {...props} onKeyDownCapture={onKeyDownCapture} onKeyDown={onKeyDown} />
}

/**
 * What keeps an option that can't be picked within the arrow keys' reach: React Aria's collections read an item's own
 * `disabledBehavior`, and with `selection` it can't be chosen but can still have the focus (its ListKeyboardDelegate and
 * SelectionManager check it). ListBoxItem doesn't declare the prop, so it's spread; ComboBox.test.tsx checks it holds.
 * Otherwise the arrow keys pass a greyed-out option by, and a screen reader never hears why it is.
 */
const REACHABLE = { disabledBehavior: 'selection' } as const

/**
 * Says an option that can't be picked is unavailable, as `aria-disabled`, which a screen reader reads with it. React Aria
 * sets the attribute only on an option it also takes out of the arrow keys' reach, and passes none of its own through
 * ListBoxItem, so it's set here on the element; React leaves it, as the props it renders never name it.
 */
function markUnavailable(element: HTMLDivElement | null) {
  element?.setAttribute('aria-disabled', 'true')
}

/** And takes the mark off an option that can be picked again, while it's drawn */
function markAvailable(element: HTMLDivElement | null) {
  element?.removeAttribute('aria-disabled')
}

// React Aria's mark for a layer it leaves shown when an overlay hides the rest of the page (its toasts' region carries it)
const SHOWN_LAYER = 'data-react-aria-top-layer'

/**
 * While its list is open, React Aria's combo box hides everything but the box and the list from screen readers
 * (`ariaHideOutside` in its `useComboBox`), because it draws the list at the end of <body>, where a screen reader would
 * reach it only past the rest of the page. Here the list is drawn right after the box, as WAI-ARIA's combo box examples
 * have it, so there's nothing to hide: the page stays readable while the list is open, a screen reader's cursor can move on
 * from the list to what comes next, and nothing hidden holds a link a keyboard reaches (axe's aria-hidden-focus). React
 * Aria has no switch for its hiding yet (adobe/react-spectrum#4937, where its team means to add one to `useComboBox` for a
 * list that isn't drawn at the end of <body>), so while it looks, every element of <body> carries the mark React Aria
 * leaves shown, and it's taken off straight after. Every one, not just the one holding the box, so a combo box in an
 * overlay of its own at <body> (the Tray, a popover) leaves the page shown too. The mark only keeps React Aria from hiding
 * more: what a dialog has already hidden stays hidden.
 *
 * React Aria looks once, in an effect of its combo box, as the list opens: what is added to the page later it hides only
 * outside what it left shown then. This runs in an effect of a child of that combo box, which runs first, as a child's
 * effects run before its parent's, and the mark comes off in a microtask, once the pass that runs both effects has ended.
 */
function PageStaysShown() {
  const isOpen = useContext(ComboBoxStateContext)?.isOpen ?? false
  useEffect(() => {
    if (!isOpen) return
    // Those already marked are another's, such as the toasts' region, and keep their mark
    const marked = [...document.body.children].filter((element) => !element.hasAttribute(SHOWN_LAYER))
    for (const element of marked) element.setAttribute(SHOWN_LAYER, '')
    queueMicrotask(() => {
      for (const element of marked) element.removeAttribute(SHOWN_LAYER)
    })
  }, [isOpen])
  return null
}

/**
 * The layer a combo box's list is drawn in (`.layer` in ComboBox.module.css): the element to draw right after React Aria's
 * combo box, and that element once it's drawn, for ListPopover. After the combo box rather than in it, as React Aria draws
 * its children twice (once in a hidden copy that works out the options).
 */
export function useListLayer(): [HTMLDivElement | null, ReactNode] {
  const [layer, setLayer] = useState<HTMLDivElement | null>(null)
  return [layer, <div ref={setLayer} className={styles.layer} />]
}

/**
 * A combo box's list (its ListBox is the child), drawn in the layer from useListLayer, so it comes right after the box in
 * the page, and with the page around it left shown to a screen reader while it's open (PageStaysShown). What scrolls when
 * the options don't fit is an element of its own, out of the Tab order: Firefox and Chromium otherwise stop Tab on a
 * scroller with nothing focusable in it, and the options have no tabindex, as the focus stays in the box. A press anywhere
 * in the list leaves the focus there, as a press on an option does.
 */
export function ListPopover({ layer, triggerRef, children }: { layer: HTMLElement | null; triggerRef?: RefObject<Element | null>; children: ReactNode }) {
  return (
    <>
      <PageStaysShown />
      <Popover className={styles.popover} triggerRef={triggerRef} placement="bottom start" offset={4} UNSTABLE_portalContainer={layer ?? undefined}>
        <div className={styles.scroller} tabIndex={-1} onMouseDown={(event) => event.preventDefault()}>
          {children}
        </div>
      </Popover>
    </>
  )
}

/**
 * A text box that offers options as it is typed in (a React Aria ComboBox). An option that can't be picked
 * (`isDisabled`) stays within the arrow keys' reach through React Aria's per-item `disabledBehavior`, which ListBoxItem
 * doesn't declare (REACHABLE): ComboBox.test.tsx pins it, so an upgrade of React Aria that drops it fails there. The options are the caller's, grouped in
 * named sections, and aren't filtered here: the caller decides what the text matches. Focus stays in the box, and the
 * arrow keys move through the options. The list comes right after the box in the page, so it is in the caller's landmark,
 * and the page around it stays shown to a screen reader while it's open (see ListPopover). It is drawn in a layer fixed
 * over the window (`.layer`), so nothing round the box can cut it off or move it, as at the end of <body>, where React Aria
 * would draw it, as long as nothing round the box holds what is fixed inside it (see `.layer`).
 */
export function ComboBox({ value, onValueChange, sections, onSelect, onSubmit, inputRef, anchorRef, className, inputClassName, placeholder, ...labels }: ComboBoxProps) {
  const closerRef = useRef<(() => void) | null>(null)
  const [layer, layerElement] = useListLayer()
  const unavailable = new Set(sections.flatMap((section) => section.options.filter((option) => option.isDisabled).map((option) => option.id)))
  return (
    <>
      <AriaComboBox
        {...labels}
        className={className}
        items={sections}
        inputValue={value}
        onInputChange={onValueChange}
        // Nothing is ever the chosen one, so the same option can be picked again
        selectedKey={null}
        onSelectionChange={(key) => {
          if (key === null) return
          onSelect(String(key))
          // The text stays whatever the caller does with it, and options for it may still be there, so the list is closed
          // here, after this key's other handlers, which read which option had the focus
          queueMicrotask(() => closerRef.current?.())
        }}
        allowsCustomValue
        menuTrigger="input"
      >
        <SubmitInput ref={inputRef} className={inputClassName} placeholder={placeholder} onSubmit={onSubmit} closerRef={closerRef} unavailable={unavailable} />
        {/* Options worked out from the first character come in the same render as it, too late for React Aria */}
        <OpensWhenOptionsCome text={value} hasOptions={sections.length > 0} />
        <ListPopover layer={layer} triggerRef={anchorRef}>
          <ListBox className={styles.list}>
            {(section: ComboBoxSection) => (
              <ListBoxSection id={section.id} className={styles.section} aria-label={section.title}>
                {section.showTitle !== false && <Header className={styles.heading}>{section.title}</Header>}
                <Collection items={section.options}>
                  {(option: ComboBoxOption) => (
                    <ListBoxItem
                      id={option.id}
                      textValue={option.textValue}
                      isDisabled={option.isDisabled}
                      {...(option.isDisabled ? REACHABLE : {})}
                      ref={option.isDisabled ? markUnavailable : markAvailable}
                      data-unavailable={option.isDisabled || undefined}
                      className={styles.option}
                    >
                      {option.icon}
                      <span className={styles.label}>{option.label}</span>
                      {option.meta !== undefined && <span className={styles.meta}>{option.meta}</span>}
                    </ListBoxItem>
                  )}
                </Collection>
              </ListBoxSection>
            )}
          </ListBox>
        </ListPopover>
      </AriaComboBox>
      {layerElement}
    </>
  )
}
