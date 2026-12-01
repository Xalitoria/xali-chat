#!/bin/sh
# Sets up the scratch network of the live test of XaliChat's `/msg` across two servers, see README.md#live-test-private-messages-across-servers:
#
#   XC_DIR=/tmp/xc-live JAVA_HOME=<a JDK 25> ./setup.sh        # builds, downloads, configures
#   XC_DIR=/tmp/xc-live ./setup.sh start | stop                # starts or stops everything
#   XC_DIR=/tmp/xc-live ./setup.sh cmd <lobby|survival|proxy|redis|db> <text...>   # console command, or a redis-cli / mariadb call
#
# MariaDB and Redis are run from the Nix store (`nix build`, nothing is installed into the profile or home-manager). Everything lives in $XC_DIR and is thrown away afterwards:
#
#   MariaDB 127.0.0.1:33061  databases `xalichat` (both servers' logs) and `luckperms` (LuckPerms' storage), user xali/xali
#   Redis   127.0.0.1:63791  announcements and log pings of XaliChat, and LuckPerms' messaging service
#   proxy   25610            Velocity: XaliChat, XaliFriends, XaliStaff, SignedVelocity, LuckPerms, and the PremiumVanish stand-in
#   lobby   25611            Folia (server-name `lobby`):    XaliChat, PlaceholderAPI, SignedVelocity, LuckPerms, the stand-in
#   survival 25612           Folia (server-name `survival`): the same
#
# PremiumVanish is paid and is not downloaded: pv-stub/ is a stand-in with its API and layered `pv.see.level<n>` / `pv.use.level<n>` permissions. To test with the
# real plugin, put its jar in $XC_DIR/real-pv/ (it is then used on the servers and the proxy instead of the stand-in). The real plugin does not run on Folia,
# so the two servers are then Paper (downloaded once), with PremiumVanish's own MariaDB sync and its layered permissions switched on.
set -e
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
: "${XC_DIR:=/tmp/xc-live}"
: "${JAVA_HOME:=$HOME/.jdks/azul-25.0.4}"
java="$JAVA_HOME/bin/java"
nixdb() { echo "$XC_DIR/nix/db"; }
nixredis() { echo "$XC_DIR/nix/redis"; }
MYSQL_PORT=33061; REDIS_PORT=63791
PAPER=paper-26.2-135.jar
PAPER_URL=https://fill-data.papermc.io/v1/objects/ef3dbc68b013deafdbbee3bebf1ba351671ebcda94a8f136809b7532d5ba2fe1/$PAPER
real_pv() { ls "$XC_DIR"/real-pv/*.jar >/dev/null 2>&1; }
serverjar() { if real_pv; then echo "$PAPER"; else echo folia-26.2-7.jar; fi; }

start_holder() { # a writer that never writes keeps the FIFO open, so the console doesn't see the end of input
  (sleep 86400 > "$1/in") >/dev/null 2>&1 &
  echo $! > "$1/.holder"
}

build_stub() {
cp="$(find "$root/run/folia/versions" "$root/run/folia/libraries" -name '*.jar' | tr '\n' ':')"
api="$(find "$HOME/.gradle/caches/modules-2" -name 'velocity-api-4*.jar' ! -name '*sources*' | sort | tail -1)"
vcp="$api:$(find "$HOME/.gradle/caches/modules-2" \( -name 'adventure-api-5*.jar' -o -name 'adventure-key-5*.jar' -o -name 'slf4j-api-2*.jar' -o -name 'examination-api*.jar' -o -name 'guice-7*.jar' -o -name 'jakarta.inject-api-2*.jar' \) ! -name '*sources*' | tr '\n' ':')"
if ls "$XC_DIR"/real-pv/*.jar >/dev/null 2>&1; then
  echo "using the real PremiumVanish in $XC_DIR/real-pv"
  cp "$XC_DIR"/real-pv/*.jar "$XC_DIR/stub/premiumvanish-paper.jar"; cp "$XC_DIR"/real-pv/*.jar "$XC_DIR/stub/premiumvanish-velocity.jar"
else
  mkdir -p "$XC_DIR/stub/paper" "$XC_DIR/stub/velocity"
  "$JAVA_HOME/bin/javac" -proc:none -d "$XC_DIR/stub/paper" -cp "$cp" "$here"/pv-stub/paper/pvstub/*.java "$here"/pv-stub/paper/de/myzelyam/api/vanish/*.java
  printf 'name: PremiumVanish\nversion: "stand-in"\nmain: pvstub.PvStub\napi-version: "26.2"\nfolia-supported: true\ncommands:\n  vanish:\n    aliases: [v, sv]\n    usage: /vanish [player]\n' > "$XC_DIR/stub/paper/plugin.yml"
  ( cd "$XC_DIR/stub/paper" && "$JAVA_HOME/bin/jar" cf "$XC_DIR/stub/premiumvanish-paper.jar" . )
  "$JAVA_HOME/bin/javac" -proc:none -d "$XC_DIR/stub/velocity" -cp "$vcp" "$here"/pv-stub/velocity/pvstub/*.java "$here"/pv-stub/velocity/de/myzelyam/api/vanish/*.java
  echo '{"id":"premiumvanish","name":"PremiumVanish","version":"stand-in","authors":[],"dependencies":[],"main":"pvstub.PvStubVelocity"}' > "$XC_DIR/stub/velocity/velocity-plugin.json"
  ( cd "$XC_DIR/stub/velocity" && "$JAVA_HOME/bin/jar" cf "$XC_DIR/stub/premiumvanish-velocity.jar" . )
fi

}

# The real PremiumVanish: its default configuration with the layered permissions on and its MariaDB (the same one the plugins share) as the sync between the servers and the proxy.
pv_config() { # <default file inside the jar> <the line that opens the database section, or - for the whole file> <target file>
  python3 - "$1" "$2" "$3" "$XC_DIR/real-pv/"*.jar "$MYSQL_PORT" <<'PY'
import sys, zipfile, re
name, marker, target, jar, port = sys.argv[1:6]
text = zipfile.ZipFile(jar).read(name).decode()
text = re.sub(r'(LayeredSeeAndUsePermissions:) false', r'\1 true', text)
out, inside = [], False
for line in text.split('\n'):
    if marker == '-' or line.strip() == marker: inside = True
    elif marker != '-' and inside and re.match(r'  [A-Za-z]', line): inside = False   # the next section of MiscellaneousOptions
    if inside:
        for key, val in (('Ip', '127.0.0.1'), ('Port', port), ('User', 'xali'), ('Password', 'xali'), ('Database', 'premiumvanish')):
            if re.match(r'\s+%s:\s*"' % key, line): line = re.sub(r':.*', ': "%s"' % val, line)
        if marker != '-' and re.match(r'\s+Enable:', line): line = re.sub(r':.*', ': true', line)
    out.append(line)
open(target, 'w').write('\n'.join(out))
PY
}

case "$1" in
  stub)
    # Builds the stand-in again and puts it on the stopped servers and proxy.
    build_stub
    for part in lobby survival; do cp "$XC_DIR/stub/premiumvanish-paper.jar" "$XC_DIR/$part/plugins/"; done
    cp "$XC_DIR/stub/premiumvanish-velocity.jar" "$XC_DIR/proxy/plugins/"
    exit 0 ;;
  start)
    # MariaDB and Redis first: the plugins connect at load time.
    "$(nixdb)/bin/mariadbd" --no-defaults --basedir="$(nixdb)" --datadir="$XC_DIR/db/data" --socket="$XC_DIR/db/sock" --port=$MYSQL_PORT \
      --bind-address=127.0.0.1 --pid-file="$XC_DIR/db/pid" --max-connections=200 > "$XC_DIR/db/log" 2>&1 < /dev/null &
    for i in $(seq 1 60); do "$(nixdb)/bin/mariadb-admin" --no-defaults --socket="$XC_DIR/db/sock" -uroot ping >/dev/null 2>&1 && break; sleep 1; done
    "$(nixredis)/bin/redis-server" --port $REDIS_PORT --bind 127.0.0.1 --dir "$XC_DIR/redis" --save "" --appendonly no > "$XC_DIR/redis/log" 2>&1 &
    for i in $(seq 1 20); do "$(nixredis)/bin/redis-cli" -p $REDIS_PORT ping >/dev/null 2>&1 && break; sleep 0.5; done
    for part in lobby survival proxy; do
      cd "$XC_DIR/$part"
      [ -p in ] || mkfifo in
      start_holder "$XC_DIR/$part"
    done
    for part in lobby survival; do
      ( cd "$XC_DIR/$part" && exec setsid nohup "$java" -Xmx1000M -jar "$(serverjar)" --nogui < in > server.log 2>&1 ) &
    done
    for part in lobby survival; do
      for i in $(seq 1 180); do grep -aq 'Done (' "$XC_DIR/$part/server.log" && break; sleep 1; done
    done
    ( cd "$XC_DIR/proxy" && exec setsid nohup "$java" -Xmx300M -jar velocity-*.jar < in > velocity.log 2>&1 ) &
    for i in $(seq 1 90); do grep -aq 'Done (' "$XC_DIR/proxy/velocity.log" && break; sleep 1; done
    echo started
    exit 0 ;;
  stop)
    for part in lobby survival proxy; do
      [ -p "$XC_DIR/$part/in" ] || continue
      [ -f "$XC_DIR/$part/.holder" ] && kill -0 "$(cat "$XC_DIR/$part/.holder")" 2>/dev/null || continue   # nothing holds the console open: not running (a write would wait forever)
      case $part in proxy) echo end > "$XC_DIR/$part/in" 2>/dev/null || true ;; *) echo stop > "$XC_DIR/$part/in" 2>/dev/null || true ;; esac
    done
    sleep 6
    for part in lobby survival proxy; do [ -f "$XC_DIR/$part/.holder" ] && kill "$(cat "$XC_DIR/$part/.holder")" 2>/dev/null || true; done
    [ -x "$(nixredis)/bin/redis-cli" ] && "$(nixredis)/bin/redis-cli" -p $REDIS_PORT shutdown nosave 2>/dev/null || true
    [ -f "$XC_DIR/db/pid" ] && "$(nixdb)/bin/mariadb-admin" --no-defaults --socket="$XC_DIR/db/sock" -uroot shutdown 2>/dev/null || true
    exit 0 ;;
  cmd)
    target="$2"; shift 2
    case "$target" in
      redis) "$(nixredis)/bin/redis-cli" -p $REDIS_PORT "$@" ;;
      db) "$(nixdb)/bin/mariadb" --no-defaults --socket="$XC_DIR/db/sock" -uroot "$@" ;;
      *) echo "$*" > "$XC_DIR/$target/in" ;;
    esac
    exit 0 ;;
esac

# ---- provisioning -----------------------------------------------------------------------------------------------------------------------------------------
( cd "$root" && ./gradlew --offline :chat:paper:shadowJar :chat:velocity:shadowJar :friends:paper:shadowJar :friends:velocity:shadowJar :staff:paper:shadowJar :staff:velocity:shadowJar )
newest() { ls -t "$root"/build/libs/chat/xali-chat-*-"$1".jar | head -1; }
newest_staff() { ls -t "$root"/build/libs/staff/xali-staff-*-"$1".jar | head -1; }
newest_friends() { ls -t "$root"/build/libs/friends/xali-friends-*-"$1".jar | head -1; }

mkdir -p "$XC_DIR"
"$here/setup.sh" stop 2>/dev/null || true
rm -rf "$XC_DIR/lobby" "$XC_DIR/survival" "$XC_DIR/proxy" "$XC_DIR/db" "$XC_DIR/redis" "$XC_DIR/stub"
mkdir -p "$XC_DIR/jars" "$XC_DIR/db" "$XC_DIR/redis" "$XC_DIR/stub"

# MariaDB and Redis from nixpkgs (the revision home-manager is pinned to, so the store paths are probably there already).
nix build --inputs-from "$HOME/.config/home-manager" nixpkgs#mariadb --out-link "$XC_DIR/nix/db"
nix build --inputs-from "$HOME/.config/home-manager" nixpkgs#redis --out-link "$XC_DIR/nix/redis"
"$(nixdb)/bin/mariadb-install-db" --no-defaults --basedir="$(nixdb)" --datadir="$XC_DIR/db/data" --auth-root-authentication-method=normal --skip-test-db >/dev/null
"$(nixdb)/bin/mariadbd" --no-defaults --basedir="$(nixdb)" --datadir="$XC_DIR/db/data" --socket="$XC_DIR/db/sock" --skip-networking --pid-file="$XC_DIR/db/pid" > "$XC_DIR/db/log" 2>&1 &
for i in $(seq 1 60); do "$(nixdb)/bin/mariadb-admin" --no-defaults --socket="$XC_DIR/db/sock" -uroot ping >/dev/null 2>&1 && break; sleep 1; done
"$(nixdb)/bin/mariadb" --no-defaults --socket="$XC_DIR/db/sock" -uroot <<'SQL'
CREATE DATABASE xalichat CHARACTER SET utf8mb4;
CREATE DATABASE luckperms CHARACTER SET utf8mb4;
CREATE DATABASE premiumvanish CHARACTER SET utf8mb4;
CREATE USER 'xali'@'127.0.0.1' IDENTIFIED BY 'xali';
CREATE USER 'xali'@'localhost' IDENTIFIED BY 'xali';
GRANT ALL ON xalichat.* TO 'xali'@'127.0.0.1';
GRANT ALL ON luckperms.* TO 'xali'@'127.0.0.1';
GRANT ALL ON xalichat.* TO 'xali'@'localhost';
GRANT ALL ON luckperms.* TO 'xali'@'localhost';
GRANT ALL ON premiumvanish.* TO 'xali'@'127.0.0.1';
GRANT ALL ON premiumvanish.* TO 'xali'@'localhost';
SQL
"$(nixdb)/bin/mariadb-admin" --no-defaults --socket="$XC_DIR/db/sock" -uroot shutdown

# LuckPerms (the jars are cached in $XC_DIR/jars).
if [ ! -s "$XC_DIR/jars/LuckPerms-Bukkit.jar" ]; then
  meta="$(curl -fsS https://metadata.luckperms.net/data/downloads)"
  curl -fsSL -o "$XC_DIR/jars/LuckPerms-Bukkit.jar" "$(echo "$meta" | python3 -c 'import json,sys; print(json.load(sys.stdin)["downloads"]["bukkit"])')"
  curl -fsSL -o "$XC_DIR/jars/LuckPerms-Velocity.jar" "$(echo "$meta" | python3 -c 'import json,sys; print(json.load(sys.stdin)["downloads"]["velocity"])')"
fi

if real_pv && [ ! -s "$XC_DIR/jars/$PAPER" ]; then curl -fsSL -o "$XC_DIR/jars/$PAPER" "$PAPER_URL"; fi

build_stub

secret="$(cat "$root/run/velocity/forwarding.secret")"

# One Folia server: name, port.
folia() {
  name="$1"; port="$2"; d="$XC_DIR/$name"
  mkdir -p "$d/plugins/XaliChat" "$d/plugins/LuckPerms"
  cd "$root/run/folia"
  if real_pv; then
    cp -r --reflink=auto libraries cache config eula.txt "$d/"; cp "$XC_DIR/jars/$PAPER" "$d/"
  else
    cp -r --reflink=auto folia-26.2-7.jar libraries versions cache config eula.txt "$d/"
  fi
  cp -r --reflink=auto world "$d/" 2>/dev/null || true
  rm -f "$d/world/session.lock"
  cp plugins/PlaceholderAPI-2.12.3.jar plugins/SignedVelocity-Paper-*.jar "$d/plugins/"
  cp "$(newest paper)" "$(newest_friends paper)" "$(newest_staff paper)" "$d/plugins/"
  mkdir -p "$d/plugins/XaliFriends"
  cat > "$d/plugins/XaliFriends/config.yml" <<YAML
debug: true
database:
  type: mariadb
  table-prefix: xalifriends_
  mysql:
    host: 127.0.0.1
    port: $MYSQL_PORT
    database: xalichat
    username: xali
    password: xali
friends:
  per-page: 20
# XaliFriends makes private messages friends-only for a new player, which would refuse most of what msg.js sends.
defaults:
  private-messages: "ENABLED"
gui:
  enabled: false
YAML
  cp "$XC_DIR/jars/LuckPerms-Bukkit.jar" "$d/plugins/"
  cp "$XC_DIR/stub/premiumvanish-paper.jar" "$d/plugins/"
  if real_pv; then mkdir -p "$d/plugins/PremiumVanish"; pv_config config.yml "Bungeecord:" "$d/plugins/PremiumVanish/config.yml"; fi
  sed -e "s/^server-port=.*/server-port=$port/" -e 's/^online-mode=.*/online-mode=false/' -e 's/^enable-query=.*/enable-query=false/' -e 's/^spawn-protection=.*/spawn-protection=0/' server.properties > "$d/server.properties"
  sed -i "s/^    secret: .*/    secret: $secret/" "$d/config/paper-global.yml"
  cat > "$d/plugins/XaliChat/config.yml" <<YAML
debug: true
cross-server-messages: true
database:
  type: mariadb
  table-prefix: xalichat_
  server-name: $name
  mysql:
    host: 127.0.0.1
    port: $MYSQL_PORT
    database: xalichat
    username: xali
    password: xali
redis:
  enable: true
  host: 127.0.0.1
  port: $REDIS_PORT
  prefix: xalichat
logging:
  messages:
    enable: true
YAML
  cat > "$d/plugins/LuckPerms/config.yml" <<YAML
server: $name
storage-method: MariaDB
data:
  address: 127.0.0.1:$MYSQL_PORT
  database: luckperms
  username: xali
  password: xali
messaging-service: redis
redis:
  enabled: true
  address: 127.0.0.1:$REDIS_PORT
  username: ''
  password: ''
YAML
}
folia lobby 25611
folia survival 25612

# The proxy.
mkdir -p "$XC_DIR/proxy/plugins/xalichat" "$XC_DIR/proxy/plugins/luckperms"
cd "$root/run/velocity"
cp velocity-*.jar forwarding.secret "$XC_DIR/proxy/"
cp plugins/SignedVelocity-Proxy-*.jar "$XC_DIR/proxy/plugins/"
cp "$(newest velocity)" "$(newest_friends velocity)" "$(newest_staff velocity)" "$XC_DIR/proxy/plugins/"
# XaliStaff without the password (staff.js plays the mod, which has no way to type one) and without Mojang's check (the bots are offline).
mkdir -p "$XC_DIR/proxy/plugins/xalistaff"
cat > "$XC_DIR/proxy/plugins/xalistaff/config.yml" <<'YAML'
security:
  require-online-mode: false
  recheck: "2s"
  password:
    required: false
YAML
cp "$XC_DIR/jars/LuckPerms-Velocity.jar" "$XC_DIR/proxy/plugins/"
cp "$XC_DIR/stub/premiumvanish-velocity.jar" "$XC_DIR/proxy/plugins/"
if real_pv; then mkdir -p "$XC_DIR/proxy/plugins/premiumvanish"; pv_config velocity-config.yml - "$XC_DIR/proxy/plugins/premiumvanish/velocity-config.yml"; fi
cat > "$XC_DIR/proxy/velocity.toml" <<TOML
config-version = "2.9"
bind = "0.0.0.0:25610"
motd = "xali chat live test"
show-max-players = 50
online-mode = false
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"
[servers]
lobby = "127.0.0.1:25611"
survival = "127.0.0.1:25612"
try = ["lobby"]
[forced-hosts]
"lobby.test" = ["lobby"]
"survival.test" = ["survival"]
[advanced]
login-ratelimit = 0
command-rate-limit = 200
TOML
cat > "$XC_DIR/proxy/plugins/xalichat/config.yml" <<YAML
debug: true
redis:
  enable: true
  host: 127.0.0.1
  port: $REDIS_PORT
  prefix: xalichat
database:
  type: mariadb
  table-prefix: xalichat_
  mysql:
    host: 127.0.0.1
    port: $MYSQL_PORT
    database: xalichat
    username: xali
    password: xali
YAML
cat > "$XC_DIR/proxy/plugins/luckperms/config.yml" <<YAML
server: proxy
storage-method: MariaDB
data:
  address: 127.0.0.1:$MYSQL_PORT
  database: luckperms
  username: xali
  password: xali
messaging-service: redis
redis:
  enabled: true
  address: 127.0.0.1:$REDIS_PORT
  username: ''
  password: ''
YAML
echo "set up in $XC_DIR"
