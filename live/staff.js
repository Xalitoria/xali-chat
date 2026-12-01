// Live test of XaliStaff's use of vanish behind a proxy with the real PremiumVanish's layered see levels and LuckPerms, see README.md#live-test-private-messages-across-servers.
//
//   XC_DIR=/tmp/xc-live NODE_PATH=<menu/live/bot/node_modules> node staff.js      (after setup.sh, setup.sh start and perms.sh)
//
// Every test player is a helper (perms.sh) with the staff tools and plays the client mod: it shakes hands, asks for the player picker's list and looks at a player. The proxy has
// no password (setup.sh). Levels: Alice 0, Bob 0, Hana see 1, Mia use+see 2, Moe use+see 2, Cleo use+see 3, Ada use+see 3. A viewer who may not see a vanished player must be told
// they are offline (never online, never vanished) and may not look at them or complete their name.
const mineflayer = require('mineflayer'); const net = require('net'); const fs = require('fs')
const wire = require('../../staff/live/wire.js')
const L = process.env.XC_DIR || '/tmp/xc-live'
const t0 = Date.now()
const log = (...a) => console.log(String(((Date.now() - t0) / 1000).toFixed(1)).padStart(6), ...a)
const wait = ms => new Promise(r => setTimeout(r, ms))
const HOME = { Alice: 'lobby', Hana: 'lobby', Moe: 'lobby', Cleo: 'lobby', Bob: 'survival', Ada: 'survival', Mia: 'survival' }
const hex = u => (u || '').replace(/-/g, '')
const mods = {}
let pass = 0, fail = 0
const verdict = (what, ok, detail) => { ok ? pass++ : fail++; log(ok ? 'PASS' : 'FAIL', what, ok ? '' : '  ' + (detail || '')) }

class Mod {
  constructor(name) { this.name = name; this.got = [] }
  async join() {
    this.bot = mineflayer.createBot({ host: HOME[this.name] + '.test', port: 25610, username: this.name, version: '26.1', auth: 'offline', hideErrors: true,
      connect: client => { const s = net.connect(25610, '127.0.0.1'); client.setSocket(s); client.emit('connect') } })
    this.bot._client.on('packet', (d, m) => {
      if (m.name === 'custom_payload' && d.channel === 'xalistaff:main') { const x = wire.server(d.data); if (x) this.got.push(x) }
    })
    this.bot.on('kicked', r => log(this.name, 'KICKED', JSON.stringify(r).slice(0, 160)))
    this.bot.on('error', e => log(this.name, 'ERROR', e.message))
    await new Promise(r => this.bot.once('spawn', r)); await wait(2500)
    this.uuid = this.bot.player.uuid
    this.send('minecraft:register', Buffer.from('xalistaff:main\0')); await wait(200)
    this.send('xalistaff:main', wire.client('hello', { protocol: 1, modVersion: '0.1.0-bot', world: 'minecraft:overworld' })); await wait(1500)
  }
  send(channel, data) { this.bot._client.write('custom_payload', { channel, data }) }
  say(type, fields) { this.send('xalistaff:main', wire.client(type, fields)) }
  last(type) { return [...this.got].reverse().find(m => m.type === type) }
  clear() { this.got = [] }
  /** The directory the picker shows this viewer: name -> { online, vanished }. */
  async directory() {
    this.clear(); this.say('player-list-request', { query: '' }); await wait(1500)
    const list = this.last('player-list'); if (!list) return null
    return Object.fromEntries(list.entries.map(e => [e.name, { online: e.online, vanished: !!e.vanished, server: e.server }]))
  }
  /** Whether looking at [target] is allowed: the profile arrives, and does not end at once. */
  async looks(target) {
    this.say('focus', { target: null }); await wait(1500)   // nothing of an earlier look is still arriving
    this.clear(); this.say('focus', { target: uuidOf(target) }); await wait(2200)
    // The profile panel of the target: its text names them (a profile with nobody focused shows a prompt instead, and keeps being patched).
    const panel = this.got.find(m => (m.type === 'panel' || m.type === 'panel-patch') && JSON.stringify(m).includes(target))
    const closed = this.got.some(m => m.type === 'panel-close' && m.id === 'profile')
    this.say('focus', { target: null }); await wait(500)
    this.lastLook = this.got.map(m => m.type + (m.id ? ':' + m.id : '') + (m.panel ? ':' + m.panel.id : '')).join(',')
    return !!panel && !closed
  }
  async complete() {
    await wait(1200)
    const out = await this.bot.tabComplete('/xalistaff focus ', true).catch(() => [])
    return (out || []).map(m => typeof m === 'string' ? m : (m.match || m.text || ''))
  }
}
const uuidOf = name => { const d = require('crypto').createHash('md5').update('OfflinePlayer:' + name).digest(); d[6] = (d[6] & 0x0f) | 0x30; d[8] = (d[8] & 0x3f) | 0x80; const h = d.toString('hex'); return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}` }
const vanish = async name => { mods[name].bot.chat('/vanish'); await wait(2500) }

/** [viewer] is told [target] is [expect]: 'online' (and vanished as [vanishedFlag]), or 'offline'. */
async function picker(viewer, target, expect, why) {
  const dir = await mods[viewer].directory(); const e = dir && dir[target]
  const got = !e ? 'missing' : e.online ? (e.vanished ? 'online+vanished' : 'online') : (e.vanished ? 'offline+vanished' : 'offline')
  verdict(`${viewer}'s picker: ${target} is ${expect}${why ? ' (' + why + ')' : ''}`, got === expect, 'got ' + got)
}
async function looks(viewer, target, expect, why) {
  let got = await mods[viewer].looks(target)
  if (expect && !got) { await wait(3000); got = await mods[viewer].looks(target) }   // a server's report that the player is not vanished may still be on its way
  verdict(`${viewer} ${expect ? 'can' : 'cannot'} look at ${target}${why ? ' (' + why + ')' : ''}`, got === expect, 'got ' + got + ' ' + mods[viewer].lastLook)
}
async function completes(viewer, target, expect, why) {
  const names = await mods[viewer].complete()
  // An empty answer proves nothing about a name left out, so the list must hold the viewer's own name at least.
  verdict(`${viewer}: /xalistaff focus ${expect ? 'completes' : 'does not complete'} ${target}${why ? ' (' + why + ')' : ''}`, names.length > 0 && names.includes(target) === expect, JSON.stringify(names))
}

run().then(() => { log(`${pass} pass, ${fail} fail`); log('done'); process.exit(fail ? 1 : 0) }).catch(e => { log('CRASH', e.stack); process.exit(2) })

async function run() {
  for (const n of Object.keys(HOME)) { mods[n] = new Mod(n); await mods[n].join() }
  await wait(1500)
  verdict('every helper got the staff tools (a welcome with the channels)', Object.values(mods).every(m => m.last('welcome')), Object.entries(mods).map(([n, m]) => n + ':' + !!m.last('welcome')).join(' '))

  log('=== 1. nobody is vanished: everyone is online in every picker, and may be looked at')
  for (const v of ['Alice', 'Hana', 'Cleo', 'Bob', 'Mia']) { await picker(v, 'Ada', 'online'); await picker(v, 'Moe', 'online') }
  await looks('Alice', 'Ada', true); await completes('Alice', 'Ada', true)

  log('=== 2. Ada (use level 3) vanishes on survival')
  await vanish('Ada')
  await picker('Alice', 'Ada', 'offline', 'across servers, no level')
  await picker('Hana', 'Ada', 'offline', 'across servers, level 1')
  await picker('Moe', 'Ada', 'offline', 'across servers, level 2')
  await picker('Bob', 'Ada', 'offline', 'same server, no level')
  await picker('Mia', 'Ada', 'offline', 'same server, level 2')
  await picker('Cleo', 'Ada', 'online+vanished', 'level 3 sees her, and she is marked vanished')
  await picker('Ada', 'Ada', 'online+vanished', 'herself')
  await looks('Alice', 'Ada', false, 'no level'); await looks('Hana', 'Ada', false, 'level 1'); await looks('Mia', 'Ada', false, 'level 2')
  await looks('Cleo', 'Ada', true, 'level 3')
  await completes('Alice', 'Ada', false); await completes('Mia', 'Ada', false); await completes('Cleo', 'Ada', true)
  await completes('Alice', 'Bob', true, 'an ordinary player is still completed')

  log('=== 3. Moe (use level 2) vanishes on the lobby')
  await vanish('Moe')
  await picker('Alice', 'Moe', 'offline', 'same server, no level')
  await picker('Hana', 'Moe', 'offline', 'same server, level 1')
  await picker('Bob', 'Moe', 'offline', 'across servers, no level')
  await picker('Mia', 'Moe', 'online+vanished', 'across servers, level 2')
  await picker('Cleo', 'Moe', 'online+vanished', 'same server, level 3')
  await looks('Hana', 'Moe', false, 'level 1'); await looks('Mia', 'Moe', true, 'level 2'); await looks('Cleo', 'Moe', true, 'level 3')
  await completes('Hana', 'Moe', false); await completes('Mia', 'Moe', true)

  log('=== 4. a level changes while online: the staff tools follow after the viewer rejoins (PremiumVanish reads levels on join)')
  fs.writeFileSync(L + '/proxy/in', `lpv user ${uuidOf('Hana')} permission set pv.see.level3 true\n`); await wait(2500)
  mods.Hana.bot.quit(); await wait(2500); mods.Hana = new Mod('Hana'); await mods.Hana.join()
  await picker('Hana', 'Ada', 'online+vanished', 'Hana was given pv.see.level3')
  await looks('Hana', 'Ada', true)
  fs.writeFileSync(L + '/proxy/in', `lpv user ${uuidOf('Hana')} permission unset pv.see.level3\n`); await wait(2500)
  mods.Hana.bot.quit(); await wait(2500); mods.Hana = new Mod('Hana'); await mods.Hana.join()
  await picker('Hana', 'Ada', 'offline', 'taken away again')

  log('=== 5. both are shown again')
  await vanish('Ada'); await vanish('Moe')
  for (const v of ['Alice', 'Hana', 'Bob']) { await picker(v, 'Ada', 'online'); await picker(v, 'Moe', 'online') }
  await looks('Alice', 'Ada', true)

  for (const m of Object.values(mods)) try { m.bot.quit() } catch (e) {}
  await wait(500)
}
