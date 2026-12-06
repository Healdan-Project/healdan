---
title: Signing In
weight: 1
---

Open the address your administrator gave you. Healdan shows its sign-in page. If your firm signs people in through a
provider, such as Microsoft, the page shows its button: see
[Signing In Through a Provider](#signing-in-through-a-provider). Otherwise, type your username and password and choose
**Sign In**.

![Healdan's sign-in page: a blue panel on the left with Healdan's mark and name, and on the right Sign In, the Username and Password fields, the Sign In button and the Forgot Your Password? link](sign-in.png)

The password field has an eye at its end, which shows what you've typed. Your browser's password manager can fill in
and save your username and password, as it does on any sign-in page. Healdan keeps neither itself.

{{< callout type="info" >}}
Signing in takes you to Healdan's web app. Parts of Healdan aren't in the app yet, and those are still in the
Classic Interface, which is LogicalDOC's screens, changed only as much as Healdan needs: see
[The Classic Interface](../../the-classic-interface/). Your administrator can make signing in land there instead.
{{< /callout >}}

## Where Signing In Takes You

Once you're in, Healdan opens the app, on **Recent Documents**: see [Getting Around](../getting-around/).

If you followed a link into the app while signed out, such as one a colleague sent you, Healdan asks you to sign in
first, then brings you to that page. This works with the password form and with a provider's button. If you open the
sign-in page while you're already signed in, Healdan takes you straight to where signing in would.

## Your First Sign-In

Your administrator sets your username and a first password, and gives you the password or has Healdan email it to
you. If it's a temporary password, as a new account's usually is, the sign-in page asks you for a new one when you
sign in with it: see [When Your Password Has to Change](#when-your-password-has-to-change). If you sign in through a
provider instead, there's no first password: your administrator tells you which button to choose.

Healdan's screens are in English. In the Classic Interface, your account's language, which your administrator or you
set, still applies.

## When Your Password Has to Change

Healdan asks for a new password at sign-in when your account has a temporary one, when your administrator reset it,
when it has aged out, or when Healdan finds it too weak for the rules. Type your username and the password you were
given, as usual. If it's right, the page moves to **Choose a New Password**, under "Your password has to change
before you can sign in.", with "Signing in as" and your username.

![The Choose a New Password step of the sign-in page: the note that the password has to change, Signing in as pnair, the New Password and Confirm New Password fields, the Change Password and Sign In button and Cancel](new-password.png)

1. Type the **New Password**, and the same again in **Confirm New Password**.
2. Choose **Change Password and Sign In**.

The button stays greyed out until both are filled in and match. While they don't, Healdan says "This isn't the same
as the new password." under **Confirm New Password**. When Healdan refuses the new password, it says which rule it
breaks, under **New Password**, and keeps what you typed: see [The Rules](../your-profile-and-password/#the-rules).

The change signs you in, so you don't sign in a second time. **Cancel** goes back to the form with your username
kept. The password you typed at the form is held only in the page while you choose the new one. Healdan forgets it
when you cancel, when you leave the page and once you're in.

## Forgot Your Password?

If you've forgotten your password, **Forgot Your Password?** under the **Sign In** button emails you a link to choose a
new one. The link is offered only when your install can send it: your administrator has to have set up
[outgoing email](../../../admin/system/outgoing-email/) and Healdan's public address (see the Install manual's
Configuration page). When it isn't, the link isn't there. If you open its address, `/signin/forgot`, by hand, or from
an old bookmark, the page says "Contact an administrator to reset your password.", with **Back to Sign In**, and your
administrator can reset your password for you.

1. Choose **Forgot Your Password?**, type your **Username** (the form's, if you'd typed one) and choose **Send the
   Link**.
2. Healdan says **Check Your Email**, and the same words whoever you typed, so it never tells anyone whether a
   username exists: "If *your username* is an account with an email address, a link to choose a new password is on
   its way. It works once, within 15 minutes." Your password still works until you choose a new one.
3. Open the link in the email. It opens **Choose a New Password**, "For" and your username. Type the new password
   twice and choose **Change Password and Sign In**, which signs you in.

![The Check Your Email step of Forgot Your Password?: the username, the note that a link is on its way and works once within 15 minutes, and the Back to Sign In button](forgot-password.png)

Opening the link changes nothing: only saving a new password does. A link works once, for 15 minutes after it was
sent, and a newer link replaces an older one. Healdan sends at most one link a minute for an account. If you ask
again too soon, it says the same thing and sends nothing new, so look for the first email.

A link that's been used, or is older than 15 minutes, opens **This Link Has Expired**: "A link to choose a new
password works once, within 15 minutes of being sent. Ask for another." Choose **Send Another Link**, or **Back to
Sign In**.

Only an account with a Healdan password and an email address gets a link. An account that signs in through a
provider has no password to forget: its password is the provider's.

## When Signing In Is Refused

The page puts a line above the form. It keeps your username, empties the password and puts the cursor back in it.

![The sign-in page with a red line above the form saying "The username or password is wrong."](sign-in-refused.png)

| The page says | What it means | What to do |
|---|---|---|
| The username or password is wrong. | The password isn't right for that username, or there's no such account. Healdan says the same either way. It also says this for an account that signs in through a provider, which has no password. | Check what you typed, and try again. |
| Too many failed sign-ins. Try again in 15 minutes. | Too many wrong passwords in a row: see [If You Can't Sign In](#if-you-cant-sign-in). | Wait, then sign in again. |
| This account can't sign in now. Contact an administrator. | The password was right, but Healdan refused the account: it's disabled, has expired, hasn't been used for too long, is outside the hours it may sign in, or isn't an account that can sign in. | Contact an administrator. |

Healdan says nothing about an account until its password is right. A disabled account with a wrong password gets
"The username or password is wrong.", like any other.

## Signing In Through a Provider

A sign-in provider is a service your firm already uses to sign people in, such as Microsoft Entra ID. When your
administrator has set one up, the sign-in page shows a button for each, above the password form:

1. Choose the button, such as **Sign In with Microsoft**. Your administrator chooses what each one says.
2. Sign in at the provider, as you do there for anything else. Healdan never sees your password.
3. The provider sends you back, and Healdan opens.

![Healdan's sign-in box with a provider set up: the Sign In with Microsoft button, and beneath it the Sign In with a Password link, which unfolds the password form](sign-in-provider.png)

The first time, Healdan either finds your account or makes one for you, and puts you in the groups your
administrator has matched to yours at the provider. You don't set a password. An account that signs in through a
provider has none, so **Change Password…** and **Forgot Your Password?** don't apply to it.

### The Password Form

The password form is folded away behind a link under the buttons, **Sign In with a Password** unless your
administrator has worded it otherwise. Choose it, and the form appears as it is on a page without a provider, with
**Forgot Your Password?** when your install offers it.

Use it for an account that doesn't sign in through the provider, such as `admin`. An account that does can't sign
in with a password.

### When a Provider Sign-In Is Refused

Healdan sends you back to the sign-in page with a message above the buttons, whatever you were doing. The message
doesn't name your provider, whichever one you chose.

| The page says | What it means | What to do |
|---|---|---|
| Your account doesn't give you access to Healdan. Contact an administrator. | The provider signed you in, but none of your groups there gives you a place in Healdan. | Contact an administrator for access to Healdan. |
| Healdan can't tell which account is yours. Contact an administrator. | Your email address at the provider matches an account Healdan can't link you to: more than one account, one that's already linked to someone, or `admin`. | Contact an administrator. |
| Healdan already has an account with your username. Contact an administrator. | Healdan can't make you an account, as one with your username already exists. | Contact an administrator. |
| This account can't sign in now. Contact an administrator. | Healdan refused your account: it's disabled, has expired, or is outside the hours it may sign in. | Contact an administrator. |
| The sign-in provider couldn't sign you in. Try again, or contact an administrator. | The provider couldn't be reached, turned you down, or sent an answer Healdan didn't accept. | Choose the button again. If it keeps happening, contact an administrator. |
| That sign-in took too long or was already used. Start again. | You took more than 10 minutes at the provider, or went back to a sign-in that had already finished. | Choose the button again. |

## Signing Out

In the app, open your menu, under your initials in the top bar, and choose **Sign Out**. In the Classic Interface, use
the power icon at the end of the top bar's buttons, after **Open in Healdan**. Either brings you to the sign-in page,
and nothing signs you straight back in. After signing out of the app, the page says "You've signed out." above the form.
After signing out of the Classic Interface, it shows the page without that line. Signing out in one signs you out of
both, as they share the one sign-in.

If you signed in through a provider, signing out of Healdan doesn't sign you out of the provider. On a computer
others use, sign out of the provider too: the next person to choose the button may be signed in as you.

## If You Can't Sign In

- **"Healdan has to be restarted. Contact an administrator."** in a band across the top of the page means the
  server needs a restart. You can still try the form.
- **"Healdan isn't answering. Try again in a moment."** means the page couldn't reach the server, or the server didn't
  answer within 5 seconds. Wait a moment, then reload it.
- **"Healdan Can't Open Here"** means you opened Healdan at an address that isn't secure (one starting `http://`),
  and Healdan won't take a password there. The page offers **Open the Secure Address**. If it doesn't, contact your
  administrator for Healdan's secure address, which starts with `https://`.
- **A page that looks out of date** after Healdan was upgraded usually means your browser kept the old one. See
  [Clearing Your Browser's Cache](../clearing-your-browsers-cache/).
- **A forgotten password:** **Forgot Your Password?** under the **Sign In** button emails you a link to choose a new
  one, if your install can send email: see [Forgot Your Password?](#forgot-your-password). Otherwise your
  administrator can reset it.
- **"Too many failed sign-ins. Try again in 15 minutes."** After five wrong passwords in a row, Healdan refuses that
  username for 15 minutes, even with the right password, wherever you sign in. Wait, then sign in again. Your account
  isn't disabled, and trying again while you wait doesn't make the wait longer. A new password, from your administrator
  or from **Forgot Your Password?**, lifts the block at once. If the wrong passwords weren't yours, tell your
  administrator.
- **The same words** can mean your network address is blocked. Twenty failed sign-ins in a row from your network
  address block it for 15 minutes, for everyone signing in from it. Wait, then sign in again. If it keeps
  happening, tell your administrator.
