// Live test of how XaliFriends hooks into XaliChat's /msg and /reply, with cross-server messaging on and off, see README.md#live-test-private-messages-across-servers.
//
//   XC_DIR=/tmp/xc-live NODE_PATH=<menu/live/bot/node_modules> node friendmsg.js      (after setup.sh, setup.sh start and perms.sh)
//
// XaliFriends registers a PrivateMessageGate with XaliChat: a player who takes messages from "friends only" or from "no one" (`/friend toggle msgs`) is only written to by friends, or not at all, and
// the receiver's server asks the gate, so a message from another server meets it too. The same matrix of senders and receivers runs under every setting of the cross-server switch:
//   A  everything on                                    B  only survival's config.yml has it off            C  only the lobby's has it off
//   D  both servers' configs off                        E  the proxy's `cross-server-messages.enable` off   F  the proxy lists only `lobby`
// With it on a message crosses and the gate decides; with it off in any way no message crosses (a friend neither), the sender is told the player is offline and never that they are
// declining, and a message on one server still meets the gate. Players: lobby Alice, Hana, Cleo, Spy100; survival Bob, Ada, Mia, Spy50. Alice and Bob take messages from friends only, Ada from no one,
// the others from everyone; Alice is friends with Hana and Bob. Spy100 and Spy50 hold xalichat.bypass.message.ignore.
const mineflayer = require('mineflayer'); const net = require('net'); const fs = require('fs')
const L = process.env.XC_DIR || '/tmp/xc-live'
const t0 = Date.now()
const log = (...a) => console.log(String(((Date.now() - t0) / 1000).toFixed(1)).padStart(6), ...a)
const wait = ms => new Promise(r => setTimeout(r, ms))
const HOME = { Alice: 'lobby', Hana: 'lobby', Cleo: 'lobby', Spy100: 'lobby', Bob: 'survival', Ada: 'survival', Mia: 'survival', Spy50: 'survival' }
const text = content => { const out = []; const walk = v => { if (v == null) return; if (typeof v === 'string') out.push(v); else if (Array.isArray(v)) v.forEach(walk); else if (typeof v === 'object') Object.values(v).forEach(walk) }; walk(content); return out.filter(s => s !== 'string' && s !== 'compound' && s !== 'list').join('') }
const chats = {}, bots = {}
const uuidOf = name => { const d = require('crypto').createHash('md5').update('OfflinePlayer:' + name).digest(); d[6] = (d[6] & 0x0f) | 0x30; d[8] = (d[8] & 0x3f) | 0x80; const h = d.toString('hex'); return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}` }
const sql = q => require('child_process').execFileSync(L + '/nix/db/bin/mariadb', ['--no-defaults', '--socket=' + L + '/db/sock', '-uroot', '-N', '-B', '-e', q]).toString().trim()
const con = (part, c) => fs.writeFileSync(L + '/' + part + '/in', c + '\n')

async function enter(name) {
  const bot = mineflayer.createBot({ host: HOME[name] + '.test', port: 25610, username: name, version: '26.1', auth: 'offline', hideErrors: true,
    connect: client => { const s = net.connect(25610, '127.0.0.1'); client.setSocket(s); client.emit('connect') } })
  bots[name] = bot; chats[name] = []
  bot._client.on('packet', (d, m) => { if (m.name === 'system_chat' && !d.isActionBar) chats[name].push(text(d.content)) })
  bot.on('kicked', r => log(name, 'KICKED', JSON.stringify(r).slice(0, 200)))
  bot.on('error', e => log(name, 'ERROR', e.message))
  await new Promise(r => bot.once('spawn', r)); await wait(2500)
}
const mark = () => Object.keys(chats).forEach(n => { chats[n] = [] })
const said = (name, needle) => chats[name].some(l => l.includes(needle))
let pass = 0, fail = 0, seq = 0
const verdict = (what, ok, detail) => { ok ? pass++ : fail++; log(ok ? 'PASS' : 'FAIL', what, ok ? '' : '  ' + (detail || '')) }

/** `from` writes to `to` (or answers with /r). expect: 'ok' (delivered with the echo), 'declined' (told they are not accepting), 'offline' (not delivered, told, and not told they are declining). */
async function dm(from, to, expect, why, { reply = false } = {}) {
  mark()
  const tok = 'fm' + (++seq)
  bots[from].chat(reply ? `/r ${tok}` : `/msg ${to} ${tok}`)
  await wait(1800)
  const delivered = said(to, `From ${from}: ${tok}`), echoed = said(from, `To ${to}: ${tok}`)
  const declined = chats[from].some(l => /isn't accepting/.test(l))
  const told = chats[from].length > 0
  const detail = `delivered=${delivered} echo=${echoed} declined=${declined} told=${told} ${JSON.stringify(chats[from])}`
  const ok = expect === 'ok' ? delivered && echoed
    : expect === 'declined' ? !delivered && !echoed && declined
    : !delivered && !echoed && told && !declined
  verdict(`${from} -> ${to}: ${why} [${expect}]`, ok, detail)
}
const friendCmd = async (who, c) => { bots[who].chat('/friend ' + c); await wait(1200) }

// Mode: the config of each part, and a reload of each.
const paperConfig = (part, on) => {
  const f = L + '/' + part + '/plugins/XaliChat/config.yml'
  let t = fs.readFileSync(f, 'utf8')
  t = /^cross-server-messages:/m.test(t) ? t.replace(/^cross-server-messages:.*$/m, 'cross-server-messages: ' + on) : t + '\ncross-server-messages: ' + on + '\n'
  fs.writeFileSync(f, t)
}
const proxyConfig = (enable, servers) => {
  const f = L + '/proxy/plugins/xalichat/config.yml'
  let t = fs.readFileSync(f, 'utf8').replace(/^cross-server-messages:\n(?:[ \t]+.*\n|\n)*/m, '')
  t = t.replace(/\s*$/, '\n') + `cross-server-messages:\n  enable: ${enable}\n  servers: [${servers.join(', ')}]\n`
  fs.writeFileSync(f, t)
}
async function setMode(lobbyOn, survivalOn, proxyOn, listed = []) {
  paperConfig('lobby', lobbyOn); paperConfig('survival', survivalOn); proxyConfig(proxyOn, listed)
  con('lobby', 'xalichat reload'); con('survival', 'xalichat reload'); con('proxy', 'xalichatv reload')
  await wait(3500)
}
/** Which of the pairs can cross: both servers on and the proxy on (and listing both servers). */
const modes = [
  { id: 'A', what: 'everything on', set: () => setMode(true, true, true), cross: true },
  { id: 'B', what: "only survival's config has it off", set: () => setMode(true, false, true), cross: false },
  { id: 'C', what: "only the lobby's config has it off", set: () => setMode(false, true, true), cross: false },
  { id: 'D', what: "both servers' configs off", set: () => setMode(false, false, true), cross: false },
  { id: 'E', what: "the proxy's switch off", set: () => setMode(true, true, false), cross: false },
  { id: 'F', what: 'the proxy lists only the lobby', set: () => setMode(true, true, true, ['lobby']), cross: false },
]

run().then(() => { log(`${pass} pass, ${fail} fail`); log('done'); process.exit(fail ? 1 : 0) }).catch(e => { log('CRASH', e.stack); process.exit(2) })

async function run() {
  // A clean start for the friends: nobody is a friend, everybody takes messages from everyone; the bots join after this.
  sql('delete from xalichat.xalifriends_friend'); sql('delete from xalichat.xalifriends_request'); sql('update xalichat.xalifriends_player set msgs = 2')
  for (const n of Object.keys(HOME)) await enter(n)
  await wait(1500)
  for (const n of ['Spy100', 'Spy50']) { con('proxy', `lpv user ${uuidOf(n)} permission set xalichat.bypass.message.ignore true`); await wait(600) }
  con('proxy', 'lpv networksync'); await wait(2000)

  log('=== 0. friendships, and who takes messages from whom (the real /friend commands)')
  await friendCmd('Alice', 'add Hana'); await friendCmd('Alice', 'add Bob')
  await friendCmd('Hana', 'accept Alice'); await friendCmd('Bob', 'accept Alice')
  for (const n of ['Alice', 'Bob']) { await friendCmd(n, 'toggle msgs'); await friendCmd(n, 'toggle msgs') }   // everyone -> no one -> friends only
  await friendCmd('Ada', 'toggle msgs')                                                                         // everyone -> no one
  await wait(1500)
  const rows = sql(`select hex(uuid), msgs from xalichat.xalifriends_player where name in ('Alice','Bob','Ada','Cleo')`)
  const msgs = Object.fromEntries(rows.split('\n').map(l => l.split('\t')))
  const stored = n => msgs[uuidOf(n).replace(/-/g, '').toUpperCase()]
  verdict('the settings are stored: Alice and Bob friends only (1), Ada no one (0), Cleo everyone (2)', stored('Alice') === '1' && stored('Bob') === '1' && stored('Ada') === '0' && stored('Cleo') === '2', rows)
  verdict('Alice is friends with Hana and Bob in the shared database', Number(sql('select count(*) from xalichat.xalifriends_friend')) >= 2)

  for (const mode of modes) {
    log(`=== ${mode.id}. ${mode.what}: cross-server messages ${mode.cross ? 'ON' : 'OFF'}`)
    await mode.set()
    const cross = mode.cross ? 'ok' : 'offline'
    // the same server: the gate answers, whatever the switch
    await dm('Hana', 'Alice', 'ok', 'same server, a friend of a friends-only player')
    await dm('Cleo', 'Alice', 'declined', 'same server, a stranger to a friends-only player')
    await dm('Alice', 'Hana', 'ok', 'same server, the receiver takes everyone')
    await dm('Mia', 'Bob', 'declined', 'same server, a stranger to a friends-only player (survival)')
    await dm('Mia', 'Ada', 'declined', 'same server, to a player who takes no one (survival)')
    await dm('Spy50', 'Ada', 'ok', 'same server, xalichat.bypass.message.ignore skips the gate')
    await dm('Cleo', 'Hana', 'ok', 'same server, both take everyone')
    // across the servers: the gate is asked on the receiver's server and only with the switch on
    await dm('Bob', 'Alice', mode.cross ? 'ok' : 'offline', 'across, a friend of a friends-only player')
    await dm('Mia', 'Alice', mode.cross ? 'declined' : 'offline', 'across, a stranger to a friends-only player')
    await dm('Alice', 'Bob', mode.cross ? 'ok' : 'offline', 'across, a friend of a friends-only player (the other way)')
    await dm('Hana', 'Bob', mode.cross ? 'declined' : 'offline', 'across, a stranger to a friends-only player (the other way)')
    await dm('Cleo', 'Ada', mode.cross ? 'declined' : 'offline', 'across, to a player who takes no one')
    await dm('Bob', 'Cleo', mode.cross ? 'ok' : 'offline', 'across, to a player who takes everyone')
    await dm('Spy100', 'Ada', mode.cross ? 'ok' : 'offline', 'across, bypass skips the gate on the receiving server too')
    if (mode.cross) {
      await dm('Alice', 'Bob', 'ok', 'a message to remember who to answer')
      await dm('Bob', 'Alice', 'ok', '/reply across servers goes through the gate (friends)', { reply: true })
    }
  }

  log('=== G. the friendship changes while everyone is online (cross-server messaging on again): the relay reloads the receiver at once')
  await modes[0].set()
  await friendCmd('Alice', 'remove Bob')
  await dm('Bob', 'Alice', 'declined', 'no longer friends: refused across servers')
  await dm('Alice', 'Bob', 'declined', 'no longer friends: refused the other way too (Bob takes friends only)')
  await friendCmd('Alice', 'add Mia'); await friendCmd('Mia', 'accept Alice')
  await dm('Mia', 'Alice', 'ok', 'a new friend across servers: delivered')
  await friendCmd('Ada', 'toggle msgs'); await friendCmd('Ada', 'toggle msgs')   // no one -> friends only -> everyone
  await dm('Cleo', 'Ada', 'ok', 'Ada now takes everyone: delivered across servers')
  await friendCmd('Alice', 'toggle msgs')                                          // friends only -> everyone
  await dm('Cleo', 'Alice', 'ok', 'Alice now takes everyone: a stranger on the same server gets through')

  log('=== H. what was logged: only delivered messages')
  await wait(2500)
  const logged = sql(`select count(*) from xalichat.xalichat_message_log where message like 'fm%'`)
  log('delivered and logged:', logged)
  for (const b of Object.values(bots)) b.quit()
  await wait(500)
}
