// Live test of XaliFriends behind a proxy with PremiumVanish's layered see levels and LuckPerms, see README.md#live-test-private-messages-across-servers.
//
//   XC_DIR=/tmp/xc-live NODE_PATH=<menu/live/bot/node_modules> node friends.js      (after setup.sh, setup.sh start and perms.sh)
//
// Players are the ones of msg.js: lobby Alice (nothing), Hana (see 1), Cleo (use+see 3), Moe (use+see 2); survival Bob (nothing), Ada (use+see 3), Mia (use+see 2).
// Ada is friends with everyone and Moe with everyone but Ada. A vanished friend must be offline (the list, the jump, the join and leave lines) for a friend whose see level is lower.
const mineflayer = require('mineflayer'); const net = require('net'); const fs = require('fs')
const L = process.env.XC_DIR || '/tmp/xc-live'
const t0 = Date.now()
const log = (...a) => console.log(String(((Date.now() - t0) / 1000).toFixed(1)).padStart(6), ...a)
const wait = ms => new Promise(r => setTimeout(r, ms))
const HOME = { Alice: 'lobby', Hana: 'lobby', Moe: 'lobby', Cleo: 'lobby', Bob: 'survival', Ada: 'survival', Mia: 'survival' }
const text = content => { const out = []; const walk = v => { if (v == null) return; if (typeof v === 'string') out.push(v); else if (Array.isArray(v)) v.forEach(walk); else if (typeof v === 'object') Object.values(v).forEach(walk) }; walk(content); return out.filter(s => s !== 'string' && s !== 'compound' && s !== 'list').join('') }
const chats = {}, bots = {}
const proxyCmd = c => fs.writeFileSync(L + '/proxy/in', c + '\n')
const uuidOf = name => { const d = require('crypto').createHash('md5').update('OfflinePlayer:' + name).digest(); d[6] = (d[6] & 0x0f) | 0x30; d[8] = (d[8] & 0x3f) | 0x80; const h = d.toString('hex'); return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}` }
const sql = q => require('child_process').execFileSync(L + '/nix/db/bin/mariadb', ['--no-defaults', '--socket=' + L + '/db/sock', '-uroot', '-N', '-B', '-e', q]).toString().trim()

async function enter(name, host = HOME[name]) {
  const bot = mineflayer.createBot({ host: host + '.test', port: 25610, username: name, version: '26.1', auth: 'offline', hideErrors: true,
    connect: client => { const s = net.connect(25610, '127.0.0.1'); client.setSocket(s); client.emit('connect') } })
  bots[name] = bot; chats[name] = []
  bot._client.on('packet', (d, m) => { if (m.name === 'system_chat' && !d.isActionBar) chats[name].push(text(d.content)) })
  bot.on('kicked', r => log(name, 'KICKED', JSON.stringify(r).slice(0, 200)))
  bot.on('error', e => log(name, 'ERROR', e.message))
  await new Promise(r => bot.once('spawn', r)); await wait(2500)
}
// A line is named by the words it holds, not their order (the text of a colored component is read in the order of its keys).
const told = (name, who, word) => chats[name].some(l => l.includes(who) && l.includes(word))
const mark = () => Object.keys(chats).forEach(n => { chats[n] = [] })
let pass = 0, fail = 0
const verdict = (what, ok, detail) => { ok ? pass++ : fail++; log(ok ? 'PASS' : 'FAIL', what, ok ? '' : '  ' + (detail || '')) }
const vanish = async name => { bots[name].chat('/vanish'); await wait(2000) }
const lp = async c => { proxyCmd('lpv ' + c); await wait(2500) }
const rejoin = async name => { bots[name].quit(); await wait(2500); await enter(name); await wait(1500) }

/** What `/friend list` of [viewer] says about [friend]: 'online', 'offline' (a last-seen line), or null when the line is not there. */
async function listed(viewer, friend) {
  chats[viewer] = []
  bots[viewer].chat('/friend list'); await wait(1500)
  const line = chats[viewer].find(l => l.includes(friend) && /Online|Last seen|Offline/.test(l))
  if (!line) return null
  return /Online/.test(line) ? 'online' : 'offline'
}
const sees = async (viewer, friend, expect, why) => {
  const got = await listed(viewer, friend)
  verdict(`${viewer}'s list: ${friend} is ${expect}${why ? ' (' + why + ')' : ''}`, got === expect, `got ${got}: ${JSON.stringify(chats[viewer])}`)
}

run().then(() => { log(`${pass} pass, ${fail} fail`); log('done'); process.exit(fail ? 1 : 0) }).catch(e => { log('CRASH', e.stack); process.exit(2) })

async function run() {
  for (const n of Object.keys(HOME)) await enter(n)
  await wait(2000)

  log('=== 0. friendships, across servers (requests and answers are relayed)')
  for (const f of ['Alice', 'Hana', 'Cleo', 'Moe', 'Bob', 'Mia']) { bots.Ada.chat('/friend add ' + f); await wait(700) }
  for (const f of ['Alice', 'Hana', 'Cleo', 'Bob', 'Mia']) { bots.Moe.chat('/friend add ' + f); await wait(700) }
  await wait(1000)
  for (const n of ['Alice', 'Hana', 'Cleo', 'Moe', 'Bob', 'Mia']) { bots[n].chat('/friend accept all'); await wait(800) }
  await wait(1500)
  const pairs = sql(`select count(*) from xalichat.xalifriends_friend`)
  verdict('the friendships are stored in the shared database', Number(pairs) >= 11, 'rows=' + pairs)
  await rejoin('Alice'); await rejoin('Hana'); await rejoin('Bob')   // their lists are read again

  log('=== 1. nobody is vanished: every friend of Ada and Moe is online for everyone')
  for (const v of ['Alice', 'Hana', 'Cleo', 'Bob', 'Mia']) await sees(v, 'Ada', 'online')
  for (const v of ['Alice', 'Hana', 'Cleo', 'Bob', 'Mia']) await sees(v, 'Moe', 'online')
  mark()
  bots.Alice.chat('/friend list'); await wait(1500)
  verdict("Alice's list names the server of Ada", chats.Alice.some(l => /Online on survival/.test(l) && l.includes('Ada')), JSON.stringify(chats.Alice))

  log('=== 2. Ada (use level 3) vanishes on survival: only a see level of 3 still finds her online')
  await vanish('Ada'); await wait(1500)
  await sees('Alice', 'Ada', 'offline', 'across servers, no level')
  await sees('Hana', 'Ada', 'offline', 'across servers, level 1')
  await sees('Moe', 'Ada', 'offline', 'across servers, level 2')
  await sees('Bob', 'Ada', 'offline', 'same server, no level')
  await sees('Mia', 'Ada', 'offline', 'same server, level 2')
  await sees('Cleo', 'Ada', 'online', 'across servers, level 3')
  await sees('Alice', 'Moe', 'online', 'Moe is not vanished')

  log('=== 3. Moe (use level 2) vanishes on the lobby')
  await vanish('Moe'); await wait(1500)
  await sees('Alice', 'Moe', 'offline', 'same server, no level')
  await sees('Hana', 'Moe', 'offline', 'same server, level 1')
  await sees('Bob', 'Moe', 'offline', 'across servers, no level')
  await sees('Cleo', 'Moe', 'online', 'same server, level 3')
  await sees('Mia', 'Moe', 'online', 'across servers, level 2')
  await sees('Ada', 'Moe', 'online', 'across servers, level 3')

  log('=== 4. jumping to a vanished friend')
  mark(); bots.Alice.chat('/friend jump Ada'); await wait(1800)
  verdict('Alice (no level) cannot jump to the vanished Ada: "not online"', chats.Alice.some(l => /not online/.test(l)) && !chats.Alice.some(l => /Going to/.test(l)), JSON.stringify(chats.Alice))
  mark(); bots.Hana.chat('/friend jump Ada'); await wait(1800)
  verdict('Hana (level 1) cannot either', chats.Hana.some(l => /not online/.test(l)) && !chats.Hana.some(l => /Going to/.test(l)), JSON.stringify(chats.Hana))
  mark(); bots.Mia.chat('/friend jump Moe'); await wait(1800)
  verdict('Mia (level 2) can jump to the level-2 vanished Moe', chats.Mia.some(l => /Going to Moe/.test(l)), JSON.stringify(chats.Mia))
  await wait(2500)
  await rejoin('Mia')
  mark(); bots.Cleo.chat('/friend jump Ada'); await wait(1800)
  verdict('Cleo (level 3) is sent to the vanished Ada', chats.Cleo.some(l => /Going to Ada/.test(l)), JSON.stringify(chats.Cleo))
  await wait(2500); await rejoin('Cleo')

  log('=== 5. leaving and joining while vanished: only those who see the friend are told')
  mark()
  bots.Ada.quit(); await wait(3000)
  for (const v of ['Alice', 'Hana', 'Bob', 'Mia', 'Moe']) verdict(`${v} is not told that the vanished Ada left`, !told(v, 'Ada', 'left'), JSON.stringify(chats[v]))
  verdict('Cleo (level 3) is told that Ada left', told('Cleo', 'Ada', 'left'), JSON.stringify(chats.Cleo))
  await lp(`user ${uuidOf('Ada')} permission set pv.joinvanished true`)
  mark()
  await enter('Ada'); await wait(2500)
  for (const v of ['Alice', 'Hana', 'Bob', 'Mia', 'Moe']) verdict(`${v} is not told that Ada joined vanished`, !told(v, 'Ada', 'joined'), JSON.stringify(chats[v]))
  verdict('Cleo (level 3) is told that Ada joined', told('Cleo', 'Ada', 'joined'), JSON.stringify(chats.Cleo))
  await sees('Alice', 'Ada', 'offline', 'Ada joined vanished: still hidden')
  await sees('Cleo', 'Ada', 'online', 'Ada joined vanished: level 3')
  await lp(`user ${uuidOf('Ada')} permission unset pv.joinvanished`)

  log('=== 6. both show again: everyone is online for everyone')
  await vanish('Ada'); await vanish('Moe'); await wait(1500)
  for (const v of ['Alice', 'Hana', 'Cleo', 'Bob', 'Mia']) await sees(v, 'Ada', 'online')
  for (const v of ['Alice', 'Hana', 'Cleo', 'Bob', 'Mia']) await sees(v, 'Moe', 'online')
  mark()
  bots.Moe.quit(); await wait(3000)
  verdict('an ordinary leave is told to Alice (Moe is shown)', told('Alice', 'Moe', 'left'), JSON.stringify(chats.Alice))

  for (const b of Object.values(bots)) try { b.quit() } catch (e) {}
  await wait(500)
}
