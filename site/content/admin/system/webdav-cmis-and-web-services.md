---
title: WebDAV, CMIS and Web Services
weight: 5
---

Since December 2026, Healdan has no WebDAV, no CMIS and none of LogicalDOC's web services. LogicalDOC's SOAP services
went first, in November 2026, and its REST web services, WebDAV and CMIS followed. The apps and Healdan's own
[API](../../../developer/api/) are the ways in now. Healdan no longer includes their code at all: nothing of them
is installed with it.

## What Their Addresses Answer

For a server at `https://healdan.example`, every address under these answers `404 Not Found`, with nothing in it:

| What it was | Its address, and everything under it |
|---|---|
| WebDAV | `https://healdan.example/webdav` |
| CMIS 1.0, AtomPub binding | `https://healdan.example/service/cmis` |
| LogicalDOC's REST and SOAP web services | `https://healdan.example/services` |

It's the same signed in or signed out, with a password, a LogicalDOC API key or a device token, and however the
address is spelt. None of them asks for a password, so a WebDAV drive or a CMIS client that tries to connect is told
the address isn't there, not that its password is wrong. No setting brings them back, whatever `context.properties`
says.

## What to Use Instead

| What you did with them | Use |
|---|---|
| Opened and saved documents in Word, Excel, PowerPoint or LibreOffice from a WebDAV drive | the [Healdan Helper](../../../user/office/), which checks a document out, opens it in its app and files each save |
| Browsed, uploaded and downloaded from a WebDAV drive or a CMIS client | the User app, at `/app/`, which takes files dropped on a folder |
| Ran a script or a program against `/services/rest` | Healdan's [API](../../../developer/api/), under `/api/v1`. It speaks Healdan's words, not LogicalDOC's, so a script written for the REST web services is written again for it |
| Saved scans from a scanner over WebDAV | nothing in Healdan takes its place: save the scans on a computer, then file them in the User app |

Notes on documents have no way in but the Classic Interface now, so only administrators read or write them. The REST
web services were the last way anyone else had.

## In the Classic Interface

**Administration → Settings → Protocols** is still there while administrators can open the Classic Interface, with
**Enabled** cleared on each of its tabs. Ticking one does nothing: the addresses answer `404` whatever it says, and
Healdan clears it again at the next start. The **API Calls** report, under **Administration → Reports**, lists only the
calls recorded before the web services went. A server installed since they went has no such record, so the report
has nothing to list there.

## Settings Healdan Sets at Every Start

Healdan sets these of LogicalDOC's settings at every start, whatever `context.properties` holds:

| Setting | Healdan sets it to | So that |
|---|---|---|
| `webservice.enabled`, `webdav.enabled` and `cmis.enabled` | `false` | the **Protocols** screen says what's true |
| `default.anonymous.enabled`, any other tenant's `anonymous.enabled`, and a bare `anonymous.enabled` | `false` | nobody signs in anonymously. An old link that signed in anonymously goes to the sign-in page |
| `security.geolocation.enabled` | `false` | LogicalDOC doesn't look up where a sign-in came from |
| `default.history.events` | `all` | LogicalDOC's history records every kind of event at the **Default** run level, and the [Audit Trail](../../monitoring/audit-trail/) reads it. The Classic Interface's **Administration → Settings → Auditing** can still narrow it, until the next start puts it back, and the Audit Trail misses what isn't recorded meanwhile |

A start that changes any of them logs one line, beginning `Set the settings Healdan fixes:`, that names them. A start
with nothing to change logs nothing. A setting that `context-override.properties` sets otherwise is logged as a
warning, naming it, as Healdan can't change that file: remove it there. If Healdan can't write `context.properties`,
the app stops as it starts.

Anonymous sign-in switched back on in the Classic Interface, on the **Anonymous** tab of **Administration → Access
Control → Security**, lasts only until the next restart.
