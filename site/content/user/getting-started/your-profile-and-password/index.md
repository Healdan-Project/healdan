---
title: Your Profile and Password
weight: 4
---

You change your password from your menu. Your name, email address, language and time zone are kept by your
administrator: see [Your Profile](#your-profile).

## Changing Your Password

1. Open your menu, under your initials in the top bar, and choose **Change Password…**.
2. Type your **Current Password**, then your **New Password**, and the same again in **Confirm New Password**.
3. Choose **Change Password**.

![The Change Password window: Current Password, New Password and Confirm New Password, each filled with dots, a note that the Healdan Helper and any other signed-in devices will be signed out and will ask for the new password while this window stays signed in, and the Cancel and blue Change Password buttons](change-password.png)

**Change Password** stays greyed out until all three are filled in and the new password and **Confirm New Password**
match. While they don't, Healdan says "This isn't the same as the new password." under **Confirm New Password**.

Once it's changed, Healdan says "Password changed. Your other devices will ask for it next time." The window you
changed it in stays signed in. Everything else is signed out: the [Healdan Helper](../../office/installing-the-helper/)
and your other [signed-in devices](../signed-in-devices/) ask for the new password, and any other browser signed in
as you has to sign in again.

### If You Forget It

Choose **Forgot Your Password?** on the sign-in page: Healdan emails you a link to choose a new password, which
signs you in. See [Forgot Your Password?](../signing-in/#forgot-your-password).

### When Healdan Asks for a New One

A temporary password, one your administrator reset, or one that has aged out is changed on the sign-in page itself,
when you sign in with it: **Choose a New Password** takes the new one twice and signs you in. It follows
[the same rules](#the-rules) and refuses in the same words. See
[When Your Password Has to Change](../signing-in/#when-your-password-has-to-change).

### When It's Refused

Healdan says what's wrong under the field it's about, and keeps what you typed:

- **"That isn't your current password."** under **Current Password**. It counts as a wrong password at sign-in (see
  [Five Wrong Passwords](#five-wrong-passwords)).
- **The rules a new password breaks,** listed under **New Password**, in Healdan's own words, such as "Password must
  be 8 or more characters in length."
- **A password you've used before,** under **New Password**, with when you used it, or that it's your current one.

Anything else, such as a block after too many wrong passwords, is said at the top of the window.

### The Rules

Healdan starts with these rules. Your administrator can change them, and Healdan says which one a password breaks.

- At least 8 characters, with at least 2 upper case letters, 2 lower case letters, a digit and a symbol.
- No run of 5 or more characters in sequence, such as `abcde`, `12345` or `qwert`, and no character more than 3
  times.
- Not one of your last 3 passwords.

Your administrator can also set your password to expire. Healdan then asks for a new one, on the sign-in page, when you sign in 90 days
after you last changed it.

### Five Wrong Passwords

Five wrong passwords in a row block your username for 15 minutes, wherever you sign in: the web page, the
[Healdan Helper](../../office/) and the rest. A wrong **Current Password** in **Change Password…** counts too, though
the window you're in stays signed in. A new password from your administrator, or from **Forgot Your Password?**, lifts
the block at once. See [Signing In](../signing-in/#if-you-cant-sign-in).

## If You Sign In Through a Provider

If you sign in with a button such as **Sign In with Microsoft** (see
[Signing In Through a Provider](../signing-in/#signing-in-through-a-provider)), your account has no Healdan
password. Your password is your account's at the provider, and you change it there, so your menu has no **Change
Password…**. Nobody can sign in with their own password and act in your name: your account has no
[allowed impersonators](#allowed-impersonators). If you think someone else signed in as you, change your password at
the provider and tell your administrator.

The [Healdan Helper](../../office/installing-the-helper/) signs in through the provider's button too, in your
browser.

## Your Profile

Your name, your email address, the language of Healdan's screens and your time zone are kept by your administrator,
who changes them on your page in the Admin app. Ask them when something needs changing. Your username can't be
changed.

If you think someone else signed in as you, change your password and tell your administrator, whose Audit Trail lists
every sign-in, with where it came from.

## Allowed Impersonators

An allowed impersonator signs in with their own password but acts in your name, such as an assistant working on your
behalf. They sign in as `theirname>yourname`, and what they do then is done as you. Ask your
administrator to add or remove one: they do it on your
[page in the Admin app](../../../admin/users-and-groups/#who-can-sign-in-as-them). An account that signs in through a
provider has none. While you couldn't sign in yourself, because your account is disabled or expired, say, or your password has to
be changed, nobody can sign in as you either.
