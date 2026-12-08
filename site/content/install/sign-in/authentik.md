---
title: Authentik
weight: 2
---

This page sets up sign-in through your own Authentik server. You need to be an administrator of Authentik, and
Healdan's public address set as [Sign-In Providers](../) says. Authentik's menus change between releases, so the
names below are today's, and the ideas are what to look for.

The examples use `healdan.example` for your Healdan server, `auth.firm.example` for Authentik, and `authentik` as the
provider's id in Healdan.

{{% steps %}}

### Create the Application and Its Provider

1. In Authentik's admin interface, go to **Applications → Applications** and choose **New Application**.
2. Name it, such as **Healdan**, and give it a slug, such as `healdan`. The slug is part of the issuer address, so
   choose it once.
3. Choose the OAuth2/OpenID provider type, and on its settings page:
   - Pick an authorisation flow. The implicit-consent one signs people in without asking each of them to approve
     Healdan.
   - Set the client type to **Confidential**.
   - Under **Redirect URIs**, enter `https://healdan.example/api/signin/authentik/callback`, as an exact match, not
     a regular expression. That is your server's address, then `/api/signin/`, the provider's id and `/callback`.
     The provider's page in Healdan shows the address it builds, so compare them letter for letter. The helper's sign-in
     uses this one address too.
4. Create the application. Open its provider and copy the **Client ID** and **Client Secret**.

The provider's issuer is `https://auth.firm.example/application/o/healdan/`: your Authentik's address, then
`/application/o/`, the slug and a slash. Authentik's provider page shows it, with the provider's OpenID configuration
address, which is that issuer followed by `.well-known/openid-configuration`.

### Choose a Signing Key

On the provider, set **Signing Key** to an RSA or EC certificate, such as Authentik's own self-signed one or one you
add under **System → Certificates**. Never leave it empty. Without a signing key, Authentik signs ID tokens with an
HMAC made from the client secret and publishes no keys, and Healdan refuses ID tokens signed that way. **Check**, on
the provider's page in Healdan, says so when that is the problem.

### Add the offline_access Scope Mapping

In the provider's protocol settings, the **Scopes** list should hold the mappings for `openid`, `profile`,
`email` and `offline_access`. Add `offline_access` if it isn't there. Authentik gives a refresh token only to a client
that asks for `offline_access`, and only if the provider has that mapping. Without one, Healdan has nothing to check
a helper's sign-in with, so helpers can't be [checked back](../#checking-back-with-the-provider), and **Check** warns
about it.

### Keep the Claims in the ID Token

Under the provider's **Advanced protocol settings**, leave **Include claims in id_token** on, as it is to begin
with. Healdan reads a person's groups, names and email from the ID token, and never asks Authentik's userinfo
endpoint for them. With the option off, the ID token carries nothing the scope mappings send, so Healdan finds no
group for anyone and refuses every sign-in.

### Check the Groups

The default `profile` scope sends the person's groups in `groups`, by name, so leave the profile mapping in the
list, or one that sends `groups` as it does (see [Keeping First and Last Names Apart](#keeping-first-and-last-names-apart)).
In Healdan's group map, a provider group is an Authentik group's name, spelt exactly as Authentik spells it,
capitals included.

### Limit Who Can Use the Application

Open the application's **Policy / Group / User Bindings** tab, and bind the groups, users or policy that may use
Healdan. With nothing bound, every Authentik user can sign in to it. Healdan's group map still refuses anyone it
gives no group, but Authentik should refuse first.

### Give It Healdan's Icon

This step is optional. People's **My applications** page in Authentik shows Healdan as a tile, with the first
letter of the application's name until it has an icon.

1. Save Healdan's icon, [favicon.svg](/favicon.svg), or a [512-pixel PNG](/android-chrome-512x512.png) if your
   Authentik won't take an SVG.
2. Go to **Customization → Files** and upload it.
3. Open the application, edit it, and under **UI settings**, pick the file in **Icon**.

On a release without **Files**, upload the icon in the application's **Icon** field instead.

### Stop People Changing Their Own Email

The Authentik preset leaves **Link to an Existing Account by Email** off. Linking by email links a person to the
Healdan account that has their email, so a person who can set their own email at Authentik to someone else's could be
linked to that someone's account. Before you turn it on:

1. Go to **System → Settings** and check that **Allow users to change email** is off. Authentik's current
   documentation gives it as off to begin with, but an instance from an older release, or one an administrator has
   changed, may allow it.
2. Check that no flow or other route on your Authentik lets people edit their email.

Then you can turn **Link to an Existing Account by Email** on in Healdan, to link the accounts people already have.
You can turn it off again once they've signed in: an account that's linked stays linked, and only a first sign-in uses
the switch. With it off, a person who already has a Healdan account is not linked to it. They get a new account, named
from their Authentik username, or are refused if Healdan already has an account with that name.

### Add the Provider in Healdan

In the Admin app, open **Sign-In** under **People** and choose **Add Provider**. Choose the **Authentik** kind, keep
the ID `authentik` it suggests, and **Continue**. Then fill in, on the provider's page:

| Field | Value |
|---|---|
| Issuer | `https://auth.firm.example/application/o/healdan/`, exactly as Authentik's provider page gives it, the final slash included |
| Client ID | the provider's **Client ID** |
| Client Secret | the provider's **Client Secret** |
| Group Map tab | a row for each Authentik group that may sign in: its name, and the Healdan group it maps to |

**Save**, then **Check**, then **Turn On** once it passes (see [Sign-In](../../../admin/sign-in/)). Check confirms the
issuer, that Authentik signs with RSA or EC, and that it offers `offline_access`, tries the client ID and secret at
Authentik's token endpoint, and shows the redirect address to compare with the one you registered. If it says
Authentik refused the client secret, copy the **Client Secret** again, and compare the redirect address with the one
under **Redirect URIs**: Authentik refuses the client for either.

{{% /steps %}}

## The Authentik Preset

The preset fills in these, which you can leave as they are:

| Setting | Value | Why |
|---|---|---|
| Button's Words | Sign In with Authentik | what the button says |
| Identity Claim | `sub` | by default a hash of the person's Authentik user id, which doesn't change |
| Username Claim | `preferred_username` | the username of a new account: the person's Authentik username |
| Email Claim | `email` | the email to link by, if linking by email is on, and for the account |
| Groups Claim | `groups` | where the group names are |
| Link to an Existing Account by Email | off | people may be able to change their own email: see above |

Leave the provider's subject setting at its default. If it's changed to something that can change, such as the
username or email, a person's `sub` changes, and Healdan takes their next sign-in for a new person.

Healdan reads `given_name` and `family_name` for the names, and `name` where they're missing. Authentik keeps one
name for each person, and by default sends all of it as `given_name`, with no `family_name`. Healdan takes a
`given_name` like that for a missing one, and splits `name` at its last space: Jane Doe gets the first name Jane
and the last name Doe. A last name of more than one word, such as de la Cruz, splits in the wrong place. For those,
give the person their first and last names apart in Authentik, as
[Keeping First and Last Names Apart](#keeping-first-and-last-names-apart) says. The names follow Authentik at each
sign-in, and so does the email, so put a name right in Authentik, not in Healdan, which changes it back at the next
sign-in.

Leave the provider's **Issuer mode** at its default, where each provider has its own issuer, based on the
application's slug. Healdan fetches the discovery document at the issuer followed by
`/.well-known/openid-configuration`, and Authentik publishes it under each application's slug, so the mode that
gives every provider the same issuer doesn't work with Healdan.

## Keeping First and Last Names Apart

A person's name in Authentik is one piece of text, and nothing in it says where the first name ends. To get every
name right, keep each person's first and last names as Authentik attributes, `given_name` and `family_name`, and
have the `profile` scope send them as the claims of the same names. For anyone without them, Healdan splits `name`,
as above.

### Give People Their Names

In Authentik's admin interface, go to **Directory → Users**, edit the person, and add both names to
**Attributes**, after anything already there:

```yaml
given_name: "Maria"
family_name: "de la Cruz"
```

Keep the quotation marks, so YAML reads every name as text, even one such as 't Hooft. Set both for each person.
With only one, Healdan works the other out from `name`, which is right only where `name` starts with the first name
you set, or ends with the last name you set. There are other ways to fill them in:

- **From Authentik 2026.8,** you can turn on the **Given Name** and **Family Name** definitions under
  **Directory → Object attributes**, and the user form then has a field for each. Once they're on, change names in
  the fields, not in **Attributes**: when you save the user, what the fields hold replaces those two keys there, even
  when a field is blank. Authentik calls object attributes a preview.
- **People synced from a directory** through an LDAP source, such as Active Directory or OpenLDAP, have their names
  there as `givenName` and `sn`. Authentik's own Active Directory mappings copy them under those names, which no
  profile mapping reads, and its OpenLDAP ones don't copy them at all. Copy them to `given_name` and `family_name`
  with a mapping of your own: in **Customization → Property Mappings**, choose **Create**, then **LDAP Source
  Property Mapping**, name it, and give it this expression:

  ```python
  return {
      "attributes": {
          "given_name": list_flatten(ldap.get("givenName")),
          "family_name": list_flatten(ldap.get("sn")),
      },
  }
  ```

  Then add it to the source's **User Property Mappings**, under **Directory → Federation and Social login**. The
  next sync fills the names in, and every sync takes them from the directory again, so put a name right in the
  directory.
- **A prompt field** with the field key `attributes.given_name` or `attributes.family_name` stores what's typed in
  it as that attribute, when a User Write stage follows its Prompt stage. Add the fields to an enrollment flow to ask
  people their names as they sign up.

  To let people change their own, put the fields in a Prompt stage of your own, and bind it to the user settings
  flow, `default-user-settings-flow`, between its `default-user-settings` stage (order 20) and its User Write stage
  (order 100), such as at 30. People then see their names on a second page. Give each field the initial value
  `return user.attributes.get("given_name", "")` (or `"family_name"`), with **Interpret initial value as
  expression** on, so the form opens with the person's names. Don't add the fields to `default-user-settings`
  itself: Authentik makes that stage from a blueprint, which puts its fields back as they were whenever an upgrade
  changes the flow.

  **Allow users to change name** in **System → Settings** doesn't cover these fields, so with them in the user
  settings flow, people can change the names Healdan shows for them even where that setting is off. Add them there
  only if that's acceptable.

### Send Them to Healdan

**From Authentik 2026.8,** the default profile mapping sends a person's `given_name` and `family_name` attributes,
and the whole name as `given_name` for anyone without a `given_name` attribute, so there's nothing to change.

**Before 2026.8,** the default mapping sends only the whole name, so the provider needs a profile mapping of your
own. Test it before it goes on the provider. A profile mapping without the person's groups does more than refuse
every sign-in: each linked person is taken out of the Healdan groups the map gave them when they next sign in, or
when their helper next [checks back](../#checking-back-with-the-provider), which also asks the helper to sign in
again.

1. Go to **Customization → Property Mappings**, open **authentik default OAuth Mapping: OpenID 'profile'**, and copy
   its expression.
2. Choose **Create**, then **Scope Mapping**. Name the mapping, such as **Healdan profile**, and set **Scope name**
   to `profile`.
3. Paste your copy as the expression, and change it to read like this:

   ```python
   claims = {
       "name": request.user.name,
       "preferred_username": request.user.username,
       "nickname": request.user.username,
       "groups": [group.name for group in request.user.ak_groups.all()],
   }
   given = request.user.attributes.get("given_name")
   family = request.user.attributes.get("family_name")
   if given:
       claims["given_name"] = given
   if family:
       claims["family_name"] = family
   return claims
   ```

   Keep the `groups` line as your copy has it. Before Authentik 2026.2 it reads `request.user.ak_groups`, as here.
   From 2026.2 it reads `request.user.groups`, and `ak_groups` still works there, with a deprecation warning. Never
   use `request.user.groups` before 2026.2: it's another list there, normally empty, so Healdan finds no group for
   anyone and refuses every sign-in, telling people their account doesn't give them access to Healdan.

   The mapping sends whichever of the two names a person has as attributes. For anyone with neither, it sends only
   `name`, not the whole name as `given_name`, and Healdan splits it.
4. Back in **Customization → Property Mappings**, choose **Test** on your mapping's row, pick a person who has both
   attributes as the **User**, and run it. Check that the **Result** has their `given_name` and `family_name`, and
   `groups` with their group names in it, not an empty list.
5. Open the provider, and in **Scopes**, take out the default profile mapping and add yours. Authentik runs every
   mapping in the list for the scope, in no set order, so with both there the default one could send the whole name
   over yours.
6. On the provider's **Preview** tab, choose the same person, and check that the JWT payload has the same
   `given_name`, `family_name` and `groups`.

When you upgrade Authentik to 2026.8 or later, put the default profile mapping back in place of yours. It then sends
the names itself, and Authentik keeps it in step with its own changes. Don't leave yours in place: if it reads
`ak_groups`, it fails once Authentik removes that, which Authentik means to do after 2026, and a mapping that fails
sends none of its claims, so Healdan would refuse everyone, as above.

Healdan changes a person's names at their next sign-in, and when it next
[checks back](../#checking-back-with-the-provider) on their helper's sign-in.
