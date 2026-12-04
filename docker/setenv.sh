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
CATALINA_OPTS="${CATALINA_OPTS:-} -Dfile.encoding=UTF-8 -Dhealdan.trustedProxies=$(cat /opt/logicaldoc/run/trusted-proxies 2>/dev/null) -Dhealdan.secretKey=/opt/logicaldoc/conf/healdan-secret.key"
CATALINA_OPTS="$CATALINA_OPTS -Dhealdan.storageStaging=/opt/logicaldoc/repository/staging -Dhealdan.storageCache=/opt/logicaldoc/cache -Dhealdan.storageKeys=/opt/logicaldoc/conf/healdan-storage-keys"
CATALINA_OPTS="$CATALINA_OPTS -Dsolr.ssl.checkPeerName=true -Dsolr.jetty.ssl.verifyClientHostName=HTTPS"
