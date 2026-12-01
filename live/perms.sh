#!/bin/sh
# Gives the test players their LuckPerms groups, through the proxy's console (`lpv`); the servers follow through the shared MariaDB and Redis messaging.
# The players are offline-mode, so the users are named by their offline uuid. Run it once after `setup.sh start`:
#
#   XC_DIR=/tmp/xc-live ./perms.sh
#
# Groups (everyone is in `default`, which holds xalichat.message; nobody is an operator):
#   h1    pv.see.level1                                       a viewer of the lowest level
#   m2    pv.use, pv.use.level2, pv.see.level2, social spy priority 20
#   a3    pv.use, pv.use.level3, pv.see.level3, social spy priority 80
#   s50   /socialspy at priority 50     s100  /socialspy at priority 100
#   helper   xalistaff.staff, the rank every test player has for staff.js
# Players: Hana h1, Moe m2, Mia m2, Ada a3, Cleo a3, Spy50 s50, Spy100 s100; Alice and Bob hold nothing.
: "${XC_DIR:=/tmp/xc-live}"
in="$XC_DIR/proxy/in"
uuid() { python3 -c "
import uuid,hashlib,sys
d=bytearray(hashlib.md5(('OfflinePlayer:'+sys.argv[1]).encode()).digest()); d[6]=(d[6]&0x0f)|0x30; d[8]=(d[8]&0x3f)|0x80; print(uuid.UUID(bytes=bytes(d)))" "$1"; }
run() { echo "$*" > "$in"; sleep 0.4; }
g() { run "lpv group $1 permission set $2 true"; }
for x in h1 m2 a3 s50 s100; do run "lpv creategroup $x"; done
g default xalichat.message; g default xalifriends.friend; g default xalifriends.jump
g h1 pv.see.level1
g m2 pv.use; g m2 pv.use.level2; g m2 pv.see.level2; g m2 xalichat.admin.spy.social.20
g a3 pv.use; g a3 pv.use.level3; g a3 pv.see.level3; g a3 xalichat.admin.spy.social.80
g s50 xalichat.admin.spy.social; g s50 xalichat.admin.spy.social.50
g s100 xalichat.admin.spy.social; g s100 xalichat.admin.spy.social.100
for pair in Hana:h1 Moe:m2 Mia:m2 Ada:a3 Cleo:a3 Spy50:s50 Spy100:s100; do run "lpv user $(uuid "${pair%%:*}") parent add ${pair##*:}"; done
# staff.js: everyone is a helper of XaliStaff (the rank that may look at a player), on top of what they hold above.
run "lpv creategroup helper"; g helper xalistaff.staff
for n in Alice Hana Cleo Moe Bob Ada Mia; do run "lpv user $(uuid "$n") parent add helper"; done
run "lpv networksync"
