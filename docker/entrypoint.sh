#!/usr/bin/env bash
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

# Container entrypoint: repairs volume ownership, seeds config from the image defaults, runs DockerInit
# (container-managed config keys, wait for the DB, first-boot schema, LogicalDOC's plugins installed) and then
# replaces itself with tini, which runs Tomcat, both as the logicaldoc user. Given move-from-mariadb, it runs the move
# from MariaDB (MoveFromMariaDb) instead, and nothing else.
set -euo pipefail

readonly LDOC_HOME=/opt/logicaldoc
readonly CONF=$LDOC_HOME/conf
readonly REPO=$LDOC_HOME/repository
readonly CACHE=$LDOC_HOME/cache
readonly APP_UID=1000
readonly APP_GID=1000

log() { echo "[entrypoint] $*"; }
die() { echo "[entrypoint] ERROR: $*" >&2; exit 1; }

[ -n "${DB_PASSWORD:-}" ] || die "DB_PASSWORD is not set; copy .env.example to .env and set it"

export HOME=$LDOC_HOME

# A move reads one database and writes another: it never touches the volumes, so it runs before anything here does,
# as the app user, in place of DockerInit and Tomcat, and the container exits with its status. Without the conf
# folder on its classpath: it reads nothing there.
if [ "${1:-}" = move-from-mariadb ]; then
  shift
  if [ "$(id -u)" = 0 ]; then
    run_as=(setpriv --reuid="$APP_UID" --regid="$APP_GID" --init-groups)
  else
    run_as=(env)
  fi
  exec "${run_as[@]}" java -cp "$CATALINA_HOME/webapps/ROOT/WEB-INF/lib/*:$LDOC_HOME/lib/docker-init.jar" \
    MoveFromMariaDb "$@"
fi

# Runs a command as the app user. app_prefix is also used on its own where the command must be bash's direct child.
as_app() { "${app_prefix[@]}" "$@"; }

if [ "$(id -u)" = 0 ]; then
  app_prefix=(setpriv --reuid="$APP_UID" --regid="$APP_GID" --init-groups)
  # Bind mounts and restored backups can arrive owned by another user; the app must write all three volumes.
  for dir in "$CONF" "$REPO" "$CACHE"; do
    mkdir -p "$dir"
    if [ "$(stat -c %u "$dir")" != "$APP_UID" ] || [ -n "$(find "$dir" -maxdepth 1 ! -user "$APP_UID" -print -quit)" ]; then
      log "changing ownership of $dir to uid $APP_UID"
      if ! chown -R "$APP_UID:$APP_GID" "$dir" 2>/dev/null; then
        # NFS with root_squash and some CIFS mounts refuse chown even to root; writable is good enough.
        if as_app test -w "$dir"; then
          log "WARNING: could not change ownership of $dir; uid $APP_UID can write to it, so continuing"
        else
          die "could not change ownership of $dir and uid $APP_UID cannot write to it; on the NAS or host, give it to uid $APP_UID (gid $APP_GID) or make it writable for that user"
        fi
      fi
    fi
  done
else
  # Started with --user: assume the volumes are already writable.
  app_prefix=(env)
fi

if [ ! -f "$CONF/context.properties" ]; then
  log "no $CONF/context.properties yet, starting from the image defaults"
  as_app cp "$LDOC_HOME/defaults/context.properties" "$CONF/context.properties"
fi
for file in log.xml allowed-commands.txt; do
  [ -f "$CONF/$file" ] || as_app cp "$LDOC_HOME/defaults/$file" "$CONF/$file"
done
# The commands the image relies on are re-added on every start (a conf volume may predate them); local additions stay.
allowed=$CONF/allowed-commands.txt
[ -s "$allowed" ] && [ -n "$(tail -c1 "$allowed")" ] && echo | as_app tee -a "$allowed" >/dev/null
grep -vE '^[[:space:]]*(#|$)' "$LDOC_HOME/defaults/allowed-commands.txt" | while read -r cmd; do
  grep -qxF "$cmd" "$allowed" || echo "$cmd" | as_app tee -a "$allowed" >/dev/null
done
# Sign-ins are logged as info, and log.xml keeps com.logicaldoc.core.security to warnings. One an earlier image made
# lacks the loggers that let them through, so each is added on every start; a level an administrator set, for one of
# them or for the package, stays. Attributes may be in either quote, and the package's level is its start tag's own, not
# an AppenderRef's. A logger is added only before a </Loggers> on a line of its own, and only when there's one: log4j
# takes the last of two loggers with one name, so a second would override the administrator's.
security='com\.logicaldoc\.core\.security'
security_tag=$(grep -oE "<Logger([[:space:]]+[^>]*)?[[:space:]]name[[:space:]]*=[[:space:]]*[\"']${security}[\"'][^>]*>" \
  "$CONF/log.xml" || true)
if grep -qiE "[[:space:]]level[[:space:]]*=[[:space:]]*[\"']warn[\"']" <<<"$security_tag"; then
  for logger in SessionManager Session authentication.AuthenticationChain; do
    name=com.logicaldoc.core.security.$logger
    named="[[:space:]]name[[:space:]]*=[[:space:]]*[\"']${name//./\\.}[\"']"
    grep -qE "$named" "$CONF/log.xml" && continue
    added="<Logger name=\"$name\" level=\"info\" additivity=\"true\" />"
    if [ "$(grep -c '^[[:space:]]*</Loggers>' "$CONF/log.xml")" = 1 ] \
      && as_app sed -i "s|^\([[:space:]]*\)</Loggers>|\1  $added\n&|" "$CONF/log.xml" \
      && grep -qE "$named" "$CONF/log.xml"; then
      log "log.xml: $name logs at info"
    else
      log "WARNING: could not add $name at info to $CONF/log.xml, so its info lines are not logged"
    fi
  done
fi
as_app mkdir -p "$REPO"/docs "$REPO"/index "$REPO"/users "$REPO"/plugins "$REPO"/impex/in "$REPO"/impex/out \
  "$REPO"/logs "$REPO"/db

# Until the exec below, bash is PID 1, and the kernel drops signals PID 1 has no handler for: without the trap,
# stopping the container during the DB wait or schema creation waits out the grace period and ends in SIGKILL.
# Bash defers a trap until the foreground command ends, but a signal interrupts `wait`: so DockerInit runs in the
# background while bash waits for it.
init_pid=
trap 'log "stopping"; [ -z "$init_pid" ] || kill -TERM "$init_pid" 2>/dev/null || true; wait; exit 143' TERM INT
# The conf folder is on the classpath, as in Tomcat's common.loader, for the plugins DockerInit installs.
"${app_prefix[@]}" java -cp "$CATALINA_HOME/webapps/ROOT/WEB-INF/lib/*:$LDOC_HOME/lib/docker-init.jar:$CONF" DockerInit &
init_pid=$!
wait "$init_pid"

# tini becomes PID 1: it reaps orphans (soffice processes killed after a timeout) and forwards signals to Tomcat.
# It runs as the app user, after the privilege drop, so that restart.sh (run by Tomcat) may signal PID 1.
log "starting: $*"
if [ "$(id -u)" = 0 ]; then
  exec "${app_prefix[@]}" /usr/bin/tini -- "$@"
fi
exec /usr/bin/tini -- "$@"
