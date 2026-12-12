---
title: System
weight: 14
---
The server underneath Healdan's screens:

- [Search and Indexing](search-and-indexing/): the search index, the Indexer, reindexes and the index's settings.
- [Outgoing Email](outgoing-email/): what Healdan sends, and when email counts as set up.
- [System Information](system-information/): About, what Healdan is and what it runs on.
- [WebDAV, CMIS and Web Services](webdav-cmis-and-web-services/): LogicalDOC's services Healdan doesn't have, and the
  settings it fixes at every start.

Healdan's database is PostgreSQL 18, the stack's own or a server of your own: Healdan doesn't support MariaDB,
MySQL, Oracle or SQL Server. See [Supported Databases](../../install/what-runs/#supported-databases) in the Install
Guide, and [Moving from MariaDB to PostgreSQL](../../install/moving-from-mariadb/) for an install made on MariaDB.
