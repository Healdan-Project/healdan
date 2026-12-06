// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { PluralForms } from '@healdan/ui'

// The sign-in page's own strings, over @healdan/ui's shared catalogue, so the apps never download them. US English;
// labels in Title Case. Every key starts signin.
export const signinEnUS = {
  'signin.title': 'Sign In',
  'signin.username': 'Username',
  'signin.password': 'Password',
  'signin.showPassword': 'Show Password',
  'signin.hidePassword': 'Hide Password',
  'signin.submit': 'Sign In',
  'signin.forgot': 'Forgot Your Password?',
  // Only when the server sends no label of its own
  'signin.withPassword': 'Sign In with a Password',
  'signin.signedOut': "You've signed out.",
  'signin.restart': 'Healdan has to be restarted. Contact an administrator.',
  'signin.unreachable': "Healdan isn't answering. Try again in a moment.",
  // The forced change (Choose a New Password); its fields are the shared password.new and password.confirm
  'signin.change.title': 'Choose a New Password',
  'signin.change.lead': 'Your password has to change before you can sign in.',
  'signin.change.as': 'Signing in as {username}',
  'signin.change.submit': 'Change Password and Sign In',
  'signin.change.cancel': 'Cancel',
  // Forgot Your Password? and the email's link
  'signin.forgot.title': 'Forgot Your Password?',
  'signin.forgot.lead': 'Give your username. Healdan emails a link to choose a new password to the address your account has.',
  'signin.forgot.send': 'Send the Link',
  'signin.forgot.back': 'Back to Sign In',
  'signin.forgot.sentTitle': 'Check Your Email',
  'signin.forgot.sent': 'If {username} is an account with an email address, a link to choose a new password is on its way. It works once, within 15 minutes.',
  'signin.forgot.unchanged': 'Nothing has changed yet: your password works until you choose a new one.',
  'signin.forgot.notOffered': 'Contact an administrator to reset your password.',
  'signin.link.lead': "Choose the password you'll sign in with from now on.",
  'signin.link.for': 'For {username}',
  'signin.expired.title': 'This Link Has Expired',
  'signin.expired.detail': 'A link to choose a new password works once, within 15 minutes of being sent. Ask for another.',
  'signin.expired.again': 'Send Another Link',
  'signin.notices': 'Notices',

  // What M4's refusals (/signin/?signin=<code>) say; any other code says the provider's
  'signin.provider.no-group': "Your account doesn't give you access to Healdan. Contact an administrator.",
  'signin.provider.email-taken': "Healdan can't tell which account is yours. Contact an administrator.",
  'signin.provider.username-taken': 'Healdan already has an account with your username. Contact an administrator.',
  'signin.provider.account': "This account can't sign in now. Contact an administrator.",
  'signin.provider.provider': "The sign-in provider couldn't sign you in. Try again, or contact an administrator.",
  'signin.provider.expired': 'That sign-in took too long or was already used. Start again.',

  'signin.insecure.title': "Healdan Can't Open Here",
  'signin.insecure.detail': "This address isn't secure, so Healdan won't take a password here. Use the secure address.",
  'signin.insecure.open': 'Open the Secure Address',

  'signin.credit.healdan': '© 2026 Healdan Project',
  'signin.credit.basedOn': 'Based on LogicalDOC Community Edition',
  'signin.credit.logicaldoc': '© 2006–2027 LOGICALDOC Srl',
} as const satisfies Record<`signin.${string}`, string>

export const signinPlurals = {} as const satisfies Record<`signin.${string}`, PluralForms>

export type SigninStringKey = keyof typeof signinEnUS
export type SigninPluralKey = keyof typeof signinPlurals
