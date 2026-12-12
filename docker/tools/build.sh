#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# Compiles the container init tool against the WAR's libraries, runs its tests and packages it. WarParsersTest also
# parses a .pptx, an .xlsx and an .xls with the server's parsers on those libraries, which catches a dependency of
# POI's that no plugin zip ships. WarStorageTest builds the S3 client and Tink's streaming AEAD on them the same way.
# WarHibernateTest checks the WAR's classes and libraries hold one hibernate.properties, Healdan's, which binds
# booleans as integers.
# It also writes the WAR's web.xml with the plugins' installs' edits, which the image ships, with healdan-core's
# GoneServicesFilter mapped before every other filter (GoneServicesWebXml). WarGoneServicesTest checks it, that the WAR
# (the folder above WEB-INF/lib) holds nothing of the removed services or the Classic Interface, and that each address
# it maps is one the filter answers or one it keeps.
# Usage: build.sh <WEB-INF/lib dir> <default context.properties> <output jar> <output web.xml>
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
lib=$1
defaults=$2
jar=$3
web_xml=$4
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

javac --release 21 -encoding UTF-8 -cp "$lib/*" -d "$work/classes" "$here"/src/*.java
javac --release 21 -encoding UTF-8 -cp "$work/classes:$lib/*" -d "$work/test-classes" "$here"/test/*.java

run_test() { java -cp "$work/test-classes:$work/classes:$lib/*" "$@"; }
run_test DbInitPlanTest
run_test ConfigPlanTest
run_test TrustedProxiesTest
run_test ConfigFileTest "$defaults"
run_test DbChecksTest
run_test StartGuardTest
run_test MovePlanTest
run_test MoveValuesTest
run_test MoveChecksumTest
run_test MoveCountersTest
run_test MoveFromMariaDbTest
run_test WarParsersTest "$here/test/fixtures"
run_test WarStorageTest
# WarHibernateTest's class path also has the WAR's WEB-INF/classes, ahead of WEB-INF/lib as Tomcat searches them:
# a hibernate.properties there would be the one Hibernate reads.
java -cp "$work/test-classes:$work/classes:$(dirname "$defaults"):$lib/*" WarHibernateTest

# PluginInstallTest starts the WAR's plugins twice, as DockerInit and then Tomcat do: with a conf folder on the
# classpath, as the entrypoint has it, and copies of the WAR's plugin jars, its util jar (whose folder is where the
# registry looks for plugins) and web.xml, which installs edit. Not links: the installs follow them back to the WAR's
# own web.xml. The copies come first on the classpath, so the plugins' classes load from them.
mkdir -p "$work/conf" "$work/webapp/WEB-INF/lib"
cp "$(dirname "$defaults")/log.xml" "$work/conf/"
cp "$lib"/*-plugin*.jar "$lib"/logicaldoc-util-*.jar "$work/webapp/WEB-INF/lib/"
cp "$lib/../web.xml" "$work/webapp/WEB-INF/web.xml"
run_plugins() {
    java -cp "$work/test-classes:$work/classes:$work/webapp/WEB-INF/lib/*:$lib/*:$work/conf" PluginInstallTest "$@"
}
run_plugins first "$defaults" "$work" "$lib/../web.xml"
run_plugins again

# The image ships web.xml with the installs' edits, so a container made afresh from it, whose plugins the repository
# volume's markers say are installed, has them too. GoneServicesFilter goes first, so WebDAV, CMIS and the web services
# answer 404 before Spring Security could answer a signed-out request 401.
java -cp "$work/classes" GoneServicesWebXml "$work/webapp/WEB-INF/web.xml"
cp "$work/webapp/WEB-INF/web.xml" "$web_xml"
run_test WarGoneServicesTest "$web_xml" "$lib/../.."

jar cf "$jar" -C "$work/classes" .
echo "built $jar and $web_xml"
