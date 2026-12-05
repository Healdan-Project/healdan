// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useEffect, useEffectEvent, useId, useRef, useState, type ReactNode } from 'react'
import { useFocusVisible, useHover } from 'react-aria'
import { OverlayArrow, Tooltip as AriaTooltip, TooltipTriggerStateContext } from 'react-aria-components'
import { useTooltipTriggerState } from 'react-stately'
import styles from './Tooltip.module.css'

/** How long the pointer rests on a button before its name shows; once one has shown, the next shows at once */
export const TOOLTIP_DELAY = 500

export interface TooltipProps {
  /** The words it shows: the button's name, as a rule */
  label: string
  /** The key that does the same, shown after the label as a chip: "Enter", "Space" */
  keys?: string
  /** The button it names: a Button, or a menu's trigger */
  children: ReactNode
}

/**
 * What a tooltip's button and its box need: the box takes the pointer (a disabled button takes none in some browsers) and
 * the focus as it bubbles; `describedBy` is the tooltip's id while it shows keys.
 */
export function useTooltip({ label, keys }: Omit<TooltipProps, 'children'>) {
  const state = useTooltipTriggerState({ delay: TOOLTIP_DELAY })
  const target = useRef<HTMLSpanElement>(null)
  const id = useId()
  const hovered = useRef(false)
  // Shown for the keyboard's focus: it stays while the pointer comes and goes. A click's focus shows nothing by itself.
  const forKeyboard = useRef(false)
  const [focused, setFocused] = useState(false)
  const { isFocusVisible } = useFocusVisible()

  // The keyboard's focus shows it at once. React Aria's modality is set by the key before the focus moves, so it is
  // read once both have rendered, and only as either changes: Esc closes it, and it stays closed while the focus stays.
  // Only while the button still holds the focus: Chrome moves it off a button disabled while it has it with no blur, as
  // Edit Properties is when it opens its form, and the next key would otherwise show this.
  const openNow = useEffectEvent(() => {
    if (!target.current?.contains(target.current.ownerDocument.activeElement)) {
      setFocused(false)
      return
    }
    forKeyboard.current = true
    state.open(true)
  })
  useEffect(() => {
    if (focused && isFocusVisible) openNow()
  }, [focused, isFocusVisible])

  // Esc closes it and goes on to whatever is round it, so a dialog or a pane closes in the same press. React Aria's own
  // trigger stops the key, which would take two presses.
  const closeNow = useEffectEvent(() => state.close(true))
  useEffect(() => {
    if (!state.isOpen) return
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') closeNow()
    }
    document.addEventListener('keydown', onKeyDown, true)
    return () => document.removeEventListener('keydown', onKeyDown, true)
  }, [state.isOpen])

  const { hoverProps } = useHover({
    onHoverStart: () => {
      hovered.current = true
      state.open(false)
    },
    onHoverEnd: () => {
      hovered.current = false
      if (!forKeyboard.current) state.close()
    },
  })

  // A press closes it, by the pointer or the keys. Heard as it goes down to the button, as React Aria's press stops it
  // coming back up.
  const closeOnPress = () => {
    hovered.current = false
    forKeyboard.current = false
    state.close(true)
  }

  // The box's props, but its ref, which the box takes as `targetRef`. The hover's are the pointer's enter and leave alone,
  // so none is overwritten.
  const targetProps = {
    ...hoverProps,
    className: styles.target,
    onFocus: () => setFocused(true),
    onBlur: () => {
      setFocused(false)
      forKeyboard.current = false
      if (!hovered.current) state.close(true)
    },
    onPointerDownCapture: closeOnPress,
    onKeyDownCapture: closeOnPress,
  }

  // The tooltip's id, which a button with keys is described by; React Aria's types leave it out, though it passes it on
  const tooltipDom = { id }

  // Drawn only while open: it has no exit animation, and React Aria's wait for one never ends when it opens and closes
  // before its box is placed (as when another tooltip opening closes it), which left it on the page.
  const tooltip = state.isOpen && (
    <TooltipTriggerStateContext.Provider value={state}>
      <AriaTooltip {...tooltipDom} triggerRef={target} placement="bottom" offset={6} className={styles.tooltip}>
        <OverlayArrow className={styles.arrow}>
          <svg width={10} height={5} viewBox="0 0 10 5" aria-hidden="true">
            <path d="M0 5 L5 0 L10 5 Z" />
          </svg>
        </OverlayArrow>
        {label}
        {keys && (
          <>
            {' '}
            <kbd className={styles.keys}>{keys}</kbd>
          </>
        )}
      </AriaTooltip>
    </TooltipTriggerStateContext.Provider>
  )

  return { targetProps, targetRef: target, tooltip, describedBy: keys && state.isOpen ? id : undefined }
}

/**
 * A button's name in a small dark box below it: after the pointer rests on it for half a second, at once on the keyboard's
 * focus. It wraps a button in a box that takes the pointer, so a disabled button still shows its name. Screens use it
 * through IconButton, or Menu's `tooltip`; never React Aria's tooltip directly.
 */
export function Tooltip({ label, keys, children }: TooltipProps) {
  const { targetProps, targetRef, tooltip } = useTooltip({ label, keys })
  return (
    <span {...targetProps} ref={targetRef}>
      {children}
      {tooltip}
    </span>
  )
}
