// Live test of XaliChat's /msg across two servers behind a proxy, with PremiumVanish's layered see levels and LuckPerms, see README.md#live-test-private-messages-across-servers.
//
//   XC_DIR=/tmp/xc-live NODE_PATH=<menu/live/bot/node_modules> node msg.js      (after setup.sh, setup.sh start and perms.sh)
//
// Players (all offline-mode bots, none an operator; the groups are in perms.sh):
//   lobby:    Alice (nothing), Hana (pv.see.level1), Moe (use+see 2, social spy priority 20), Cleo (use+see 3), Spy100 (/socialspy, priority 100)
//   survival: Bob (nothing), Ada (use+see 3, social spy priority 80), Mia (use+see 2), Spy50 (/socialspy, priority 50)
// A bot joins the server a forced host names (lobby.test / survival.test in velocity.toml). Every check prints PASS or FAIL.
const mineflayer = require('mineflayer'); const net = require('net'); const { execFileSync } = require('child_process')
const L = process.env.XC_DIR || '/tmp/xc-live'
const t0 = Date.now()
const log = (...a) => console.log(String(((Date.now() - t0) / 1000).toFixed(1)).padStart(6), ...a)
const wait = ms => new Promise(r => setTimeout(r, ms))
const HOME = { Alice: 'lobby', Hana: 'lobby', Moe: 'lobby', Cleo: 'lobby', Spy100: 'lobby', Bob: 'survival', Ada: 'survival', Mia: 'survival', Spy50: 'survival' }

// The text of a system chat packet: every string leaf of the component, in order (a message that changes color is several components).
const text = content => { const out = []; const walk = v => { if (v == null) return; if (typeof v === 'string') out.push(v); else if (Array.isArray(v)) v.forEach(walk); else if (typeof v === 'object') Object.values(v).forEach(walk) }; walk(content); return out.filter(s => s !== 'string' && s !== 'compound' && s !== 'list').join('')}
const chats = {}   // name -> [lines since the last mark]
const bots = {}
const lobbyCmd = c => require('fs').writeFileSync(L + '/lobby/in', c + '\n')
const survivalCmd = c => require('fs').writeFileSync(L + '/survival/in', c + '\n')
const proxyCmd = c => require('fs').writeFileSync(L + '/proxy/in', c + '\n')
const uuidOf = name => { const d = require('crypto').createHash('md5').update('OfflinePlayer:' + name).digest(); d[6] = (d[6] & 0x0f) | 0x30; d[8] = (d[8] & 0x3f) | 0x80; const h = d.toString('hex'); return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}` }

async function enter(name) {
  const host = HOME[name] + '.test'
  const bot = mineflayer.createBot({ host, port: 25610, username: name, version: '26.1', auth: 'offline', hideErrors: true,
    connect: client => { const s = net.connect(25610, '127.0.0.1'); client.setSocket(s); client.emit('connect') } })
  bots[name] = bot; chats[name] = []
  bot._client.on('packet', (d, m) => { if (m.name === 'system_chat' && !d.isActionBar) chats[name].push(text(d.content)) })
  bot.on('kicked', r => log(name, 'KICKED', JSON.stringify(r).slice(0, 200)))
  bot.on('error', e => log(name, 'ERROR', e.message))
  await new Promise(r => bot.once('spawn', r)); await wait(2500)
}
const mark = () => Object.keys(chats).forEach(n => { chats[n] = [] })
const said = (name, needle) => chats[name].some(l => l.includes(needle))
let pass = 0, fail = 0
const verdict = (what, ok, detail) => { ok ? pass++ : fail++; log(ok ? 'PASS' : 'FAIL', what, ok ? '' : '  ' + (detail || '')) }
const dump = names => names.map(n => `${n}: ${JSON.stringify(chats[n])}`).join('\n         ')
let seq = 0
const token = () => 'tok' + (++seq)

/** `from` sends `/msg <to> <token>`; whether it was delivered is judged by who got the lines "From <from>: token" and "To <to>: token". */
async function dm(from, to, expect, why, { typed = to, reply = false } = {}) {
  mark()
  const tok = token()
  bots[from].chat(reply ? `/r ${tok}` : `/msg ${typed} ${tok}`)
  await wait(1800)
  const delivered = said(to, `From ${from}: ${tok}`)
  const echoed = said(from, `To ${to}: ${tok}`)
  const leaked = Object.keys(chats).filter(n => n !== from && n !== to && said(n, tok))
  if (expect) {
    verdict(`${from} -> ${to}: ${why}`, delivered && echoed, `delivered=${delivered} echo=${echoed}\n         ${dump([from, to])}`)
  } else {
    const told = chats[from].some(l => /offline|No player|isn't accepting|cannot message/.test(l))
    verdict(`${from} -> ${to}: ${why}`, !delivered && !echoed && told, `delivered=${delivered} echo=${echoed} told=${told}\n         ${dump([from, to])}`)
  }
  return { delivered, echoed, leaked, tok }
}
const REAL_PV = require('fs').existsSync(L + '/real-pv') && require('fs').readdirSync(L + '/real-pv').some(f => f.endsWith('.jar'))
// How many players the proxy last told the servers are vanished (the stand-in logs "<name> vanished", XaliChat logs the count after each change either way).
const proxyVanished = () => { const m = [...require('fs').readFileSync(L + '/proxy/velocity.log', 'utf8').matchAll(/Sent \d+ players \((\d+) vanished\)/g)]; return m.length ? Number(m[m.length - 1][1]) : 0 }
// The real PremiumVanish reads a player's levels when they join ("you have to rejoin for changes to take effect"); the stand-in follows LuckPerms at once.
const rejoin = async name => { if (!REAL_PV) return; bots[name].quit(); await wait(2500); await enter(name); await wait(1500) }
const vanish = async name => { bots[name].chat('/vanish'); await wait(1500) }
const lp = async c => { proxyCmd('lpv ' + c); await wait(2500) }
const sql = q => execFileSync(L + '/nix/db/bin/mariadb', ['--no-defaults', '--socket=' + L + '/db/sock', '-uroot', '-N', '-B', '-e', q]).toString().trim()

run().then(() => { log(`${pass} pass, ${fail} fail`); log('done'); process.exit(fail ? 1 : 0) }).catch(e => { log('CRASH', e.stack); process.exit(2) })

async function run() {
  // Joined one after another: the first bot of a server carries the proxy messages until the next arrives.
  for (const n of Object.keys(HOME)) await enter(n)
  await wait(2000)

  log('=== 1. nobody is vanished: same server, across servers, /reply, a name given in part')
  await dm('Alice', 'Hana', true, 'same server')
  await dm('Alice', 'Bob', true, 'across servers')
  await dm('Bob', 'Alice', true, 'across servers, the other way')
  await dm('Bob', 'Alice', true, '/reply goes back across servers', { reply: true })
  await dm('Alice', 'Mia', true, 'a name given in part (Mi) is completed on the proxy', { typed: 'Mi' })

  log('=== 2. Ada (use level 3) vanishes on survival: only a see level of 3 reaches her, on her server and from the lobby')
  await vanish('Ada')
  await wait(1500)
  verdict('the proxy knows Ada is vanished', proxyVanished() >= 1)
  await dm('Bob', 'Ada', false, 'same server, no see level')
  await dm('Mia', 'Ada', false, 'same server, see level 2 < 3')
  await dm('Alice', 'Ada', false, 'across servers, no see level')
  await dm('Hana', 'Ada', false, 'across servers, see level 1 < 3')
  await dm('Moe', 'Ada', false, 'across servers, see level 2 < 3')
  await dm('Alice', 'Ada', false, 'across servers, a name given in part (Ad) does not find her', { typed: 'Ad' })
  await dm('Cleo', 'Ada', true, 'across servers, see level 3 = use level 3')
  await dm('Ada', 'Alice', true, 'a vanished player may write to anyone')
  await dm('Alice', 'Ada', false, '/reply to a vanished player who wrote first is not found', { reply: true })

  log('=== 3. Moe (use level 2) vanishes on the lobby: level 2 is enough, on his server and from survival')
  await vanish('Moe')
  await dm('Alice', 'Moe', false, 'same server, no see level')
  await dm('Hana', 'Moe', false, 'same server, see level 1 < 2')
  await dm('Cleo', 'Moe', true, 'same server, see level 3 > 2')
  await dm('Bob', 'Moe', false, 'across servers, no see level')
  await dm('Mia', 'Moe', true, 'across servers, see level 2 = use level 2')
  await dm('Ada', 'Moe', true, 'across servers, see level 3 > 2')

  log('=== 4. LuckPerms changes a see level while everyone is online (MariaDB + Redis messaging)')
  await lp(`user ${uuidOf('Hana')} permission set pv.see.level3 true`); await rejoin('Hana')
  await dm('Hana', 'Ada', true, 'Hana was given pv.see.level3: across servers to the level-3 vanished Ada')
  await dm('Hana', 'Moe', true, 'Hana was given pv.see.level3: same server to the level-2 vanished Moe')
  await lp(`user ${uuidOf('Hana')} permission unset pv.see.level3`); await rejoin('Hana')
  await dm('Hana', 'Ada', false, 'pv.see.level3 taken away again')
  await dm('Hana', 'Moe', false, 'pv.see.level3 taken away again (same server)')
  await lp(`user ${uuidOf('Alice')} permission set pv.see.level2 true`); await rejoin('Alice')
  await dm('Alice', 'Moe', true, 'Alice was given pv.see.level2: Moe (2) is found')
  await dm('Alice', 'Ada', false, 'Alice at level 2 still does not find Ada (3)')
  await lp(`user ${uuidOf('Alice')} permission unset pv.see.level2`); await rejoin('Alice')

  log('=== 5. both are shown again')
  await vanish('Ada'); await vanish('Moe')
  await dm('Alice', 'Ada', true, 'Ada shown, across servers')
  await dm('Bob', 'Moe', true, 'Moe shown, across servers')
  await dm('Bob', 'Ada', true, 'Ada shown, same server')

  log('=== 6. social spy priority across servers (Spy100 on the lobby, Spy50 on survival; a spy reads those between players of its priority or lower)')
  bots.Spy100.chat('/socialspy'); bots.Spy50.chat('/socialspy'); await wait(1500)
  const spy = async (from, to, spies, blind, why) => {
    const r = await dm(from, to, true, `(for the spies) ${why}`)
    for (const s of spies) verdict(`  ${s} reads ${from} -> ${to}`, said(s, r.tok), dump([s]))
    for (const s of blind) verdict(`  ${s} does not read ${from} -> ${to}`, !said(s, r.tok), dump([s]))
  }
  await spy('Alice', 'Bob', ['Spy100', 'Spy50'], [], 'priority 0 and 0: each spy on its own server')
  await spy('Moe', 'Bob', ['Spy100', 'Spy50'], [], 'priority 20 and 0')
  await spy('Ada', 'Bob', [], ['Spy50', 'Spy100'], 'both on survival, priority 80: Spy50 (50) is below it, and the lobby never hears of it')
  await spy('Mia', 'Bob', ['Spy50'], ['Spy100'], 'both on survival, priority 20: Spy50 reads, the lobby never hears of it')
  await spy('Ada', 'Alice', ['Spy100'], ['Spy50'], 'priority 80, across: the lobby tells Spy100; the sender\'s server tells Spy50 only by the higher of the two (80)')
  await spy('Alice', 'Ada', ['Spy100'], ['Spy50'], 'priority 0 sends to 80: the answer carries the receiver\'s priority, so Spy50 is below it')
  await spy('Moe', 'Alice', ['Spy100'], [], 'same server, priority 20, Spy50 is on another server')
  await vanish('Ada')
  mark()
  const hid = await dm('Alice', 'Ada', false, 'a message that is not delivered')
  verdict('  no spy reads a message that was not delivered', !said('Spy100', hid.tok) && !said('Spy50', hid.tok), dump(['Spy100', 'Spy50']))
  await vanish('Ada')

  log('=== 7. what was stored (survival and lobby share one MariaDB)')
  await wait(2500)
  const rows = sql(`select count(*) from xalichat.xalichat_message_log`)
  verdict('private messages were logged to the shared MariaDB', Number(rows) > 0, 'rows=' + rows)
  const bySender = sql(`select s.name, count(*) from xalichat.xalichat_message_log m join xalichat.xalichat_servers s on s.id = m.server_id group by s.name`)
  log('rows by server:', bySender.replace(/\n/g, ' | '))
  const priorities = sql(`select sender, receiver, priority from xalichat.xalichat_message_log where sender in ('Ada','Moe') or receiver in ('Ada','Moe') order by id desc limit 6`)
  log('latest priorities:', priorities.replace(/\n/g, ' | '))
  for (const b of Object.values(bots)) b.quit()
  await wait(500)
}
