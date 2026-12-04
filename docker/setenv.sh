#!/bin/sh
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# Sourced by catalina.sh. CATALINA_OPTS from the environment (heap size and so on) is kept and extended.
# healdan.trustedProxies: the addresses server.xml's RemoteIpValve believes forwarded headers from, as DockerInit
# worked them out on this start. Without the file, none.
# healdan.secretKey: the file of the key that seals the secrets provider sign-in keeps (SecretBox), in the
# configuration volume. Healdan makes it the first time it seals one; it must be backed up with the database.
# healdan.storageStaging, healdan.storageCache and healdan.storageKeys: healdan-storage's folders. Staging, where a
# save waits for the mover to take it to its Store's backend, is in the repository volume and the backend key files in
# the configuration volume, so backups take both; the read cache is a volume of its own, which they leave out.
CATALINA_OPTS="${CATALINA_OPTS:-} -Dfile.encoding=UTF-8 -Dhealdan.trustedProxies=$(cat /opt/logicaldoc/run/trusted-proxies 2>/dev/null) -Dhealdan.secretKey=/opt/logicaldoc/conf/healdan-secret.key"
# --sun-misc-unsafe-memory-access=allow and org.owasp.esapi.logSpecial.discard quiet two libraries' notices that call
# for nothing, at every start. Lucene 8, the search index's library, unmaps its files with
# sun.misc.Unsafe::invokeCleaner, which Java 25 warns of once (allow was Java 23's default; a Java that refuses the
# call by default needs Lucene 9 or later). ESAPI, which the XSS filter uses, prints some 20 lines to standard output
# as it finds its settings, two of them WARNINGs about optional settings Healdan doesn't use.
CATALINA_OPTS="$CATALINA_OPTS --sun-misc-unsafe-memory-access=allow -Dorg.owasp.esapi.logSpecial.discard=true"
CATALINA_OPTS="$CATALINA_OPTS -Dhealdan.storageStaging=/opt/logicaldoc/repository/staging -Dhealdan.storageCache=/opt/logicaldoc/cache -Dhealdan.storageKeys=/opt/logicaldoc/conf/healdan-storage-keys"
