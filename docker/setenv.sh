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
# solr.ssl.checkPeerName and solr.jetty.ssl.verifyClientHostName: Solr's HTTP clients, which the embedded search engine
# makes at its start and never uses, check a server's certificate and name. Unset, Solr makes them trust any
# certificate, and Jetty warns about each at every start.
# --sun-misc-unsafe-memory-access=allow and org.owasp.esapi.logSpecial.discard quiet two libraries' notices at every
# start. They come before the environment's CATALINA_OPTS, so a value there wins, as the JVM takes the last of each.
# Lucene 8, the search index's library, unmaps its files with sun.misc.Unsafe::invokeCleaner, which Java 25 warns of
# once (allow was Java 23's default). allow quiets every library's use of those methods, and the JVM only ever named
# the first caller, Lucene, so whether others use them is unchecked: a start with
# --sun-misc-unsafe-memory-access=debug in CATALINA_OPTS lists each. A Java that refuses the calls by default needs
# Solr 9 (with its Lucene 9) or later, and any other caller that lists. ESAPI, which the XSS filter uses, prints some
# 20 lines to standard output as it finds its settings, two of them WARNINGs about optional settings Healdan doesn't
# use. The setting also hides ESAPI's reports of its settings going wrong (a file it couldn't load, a key missing from
# ESAPI.properties and the default used instead, a key no longer supported), so after a sync changes ESAPI or its
# ESAPI.properties, start once with -Dorg.owasp.esapi.logSpecial.discard=false in CATALINA_OPTS and read them.
CATALINA_OPTS="--sun-misc-unsafe-memory-access=allow -Dorg.owasp.esapi.logSpecial.discard=true ${CATALINA_OPTS:-}"
CATALINA_OPTS="$CATALINA_OPTS -Dfile.encoding=UTF-8 -Dhealdan.trustedProxies=$(cat /opt/logicaldoc/run/trusted-proxies 2>/dev/null) -Dhealdan.secretKey=/opt/logicaldoc/conf/healdan-secret.key"
CATALINA_OPTS="$CATALINA_OPTS -Dhealdan.storageStaging=/opt/logicaldoc/repository/staging -Dhealdan.storageCache=/opt/logicaldoc/cache -Dhealdan.storageKeys=/opt/logicaldoc/conf/healdan-storage-keys"
CATALINA_OPTS="$CATALINA_OPTS -Dsolr.ssl.checkPeerName=true -Dsolr.jetty.ssl.verifyClientHostName=HTTPS"
