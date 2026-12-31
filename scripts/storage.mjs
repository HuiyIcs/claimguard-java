import { randomBytes } from 'node:crypto'
import { join } from 'node:path'
import { createConnection } from 'node:net'
import { spawn, execFileSync } from 'node:child_process'
import {
  existsSync,
  mkdirSync,
  readFileSync,
  writeFileSync,
  unlinkSync,
  openSync,
  closeSync,
} from 'node:fs'
import { setTimeout as wait } from 'node:timers/promises'

const home = join(process.env.LOCALAPPDATA, 'ClaimGuard', 'runtime')
const bin = join(process.env.ProgramFiles, 'MySQL', 'MySQL Server 8.0', 'bin')
const file = (key) => join(home, key)
const mysql = (key) => join(bin, key + '.exe')
const mysqlPort = 13317,
  redisPort = 16387
const opt = { cwd: home, windowsHide: true, stdio: 'pipe', timeout: 10000 }
const secret = () => randomBytes(24).toString('hex')
function config() {
  mkdirSync(home, { recursive: true })
  const name = file('local.json')
  if (!existsSync(name))
    writeFileSync(name, JSON.stringify({ root: secret(), db: secret(), redis: secret() }), {
      flag: 'wx',
    })
  return JSON.parse(readFileSync(name, 'utf8'))
}
function listening(port) {
  return new Promise((resolve) => {
    const s = createConnection({ host: '127.0.0.1', port, timeout: 1500 })
    const end = (value) => {
      s.destroy()
      resolve(value)
    }
    s.once('connect', () => end(true))
      .once('error', () => end(false))
      .once('timeout', () => end(false))
  })
}
function launch(name, exe, args) {
  const out = openSync(file(name + '.log'), 'a')
  const child = spawn(exe, args, {
    cwd: home,
    detached: true,
    windowsHide: true,
    stdio: ['ignore', out, out],
  })
  closeSync(out)
  child.on('error', (e) => console.error(e.message))
  child.unref()
  writeFileSync(file(name + '.pid'), String(child.pid))
  return child
}
function owns(name) {
  if (!existsSync(file(name + '.pid'))) return false
  const id = Number(readFileSync(file(name + '.pid'), 'utf8'))
  if (!Number.isSafeInteger(id) || id <= 0) return false
  try {
    process.kill(id, 0)
    return true
  } catch {
    return false
  }
}
function redis(args, c) {
  return execFileSync('redis-cli.exe', ['-h', '127.0.0.1', '-p', String(redisPort), ...args], {
    ...opt,
    env: { ...process.env, REDISCLI_AUTH: c.redis },
  })
    .toString()
    .trim()
}
function sql(c, statement) {
  return execFileSync(
    mysql('mysql'),
    [
      '--no-defaults',
      '--host=127.0.0.1',
      '--port=' + mysqlPort,
      '-u',
      'cgapp',
      '-N',
      '-B',
      'claimguard_workspace',
      '-e',
      statement,
    ],
    { ...opt, env: { ...process.env, MYSQL_PWD: c.db } },
  )
    .toString()
    .trim()
}
async function ready(processHandle, check, label) {
  for (let i = 0; i < 140; i++) {
    if (processHandle && (processHandle.exitCode != null || !processHandle.pid)) break
    try {
      if (check()) return
    } catch {}
    await wait(500)
  }
  throw Error(label + ' startup failed. Check ' + home)
}
export async function startStorage() {
  const c = config()
  const base = [
    '--no-defaults',
    '--datadir=' + file('mysql'),
    '--bind-address=127.0.0.1',
    '--mysqlx=OFF',
    '--port=' + mysqlPort,
    '--innodb-buffer-pool-size=64M',
    '--skip-log-bin',
    '--max-connections=40',
    '--console',
  ]
  let child
  if (!(await listening(mysqlPort))) {
    if (!existsSync(file('mysql'))) {
      console.log('Initializing a separate local MySQL instance...')
      execFileSync(mysql('mysqld'), [...base, '--initialize-insecure'], { ...opt, timeout: 180000 })
      writeFileSync(
        file('bootstrap.sql'),
        [
          "ALTER USER 'root'@'localhost' IDENTIFIED BY '" + c.root + "';",
          'CREATE DATABASE IF NOT EXISTS claimguard_workspace CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;',
          "CREATE USER IF NOT EXISTS 'cgapp'@'127.0.0.1' IDENTIFIED BY '" + c.db + "';",
          "GRANT ALL PRIVILEGES ON claimguard_workspace.* TO 'cgapp'@'127.0.0.1';",
        ].join('\n') + '\n',
      )
    }
    if (existsSync(file('bootstrap.sql'))) base.push('--init-file=' + file('bootstrap.sql'))
    child = launch('mysql', mysql('mysqld'), base)
  } else if (!owns('mysql')) throw Error('Local MySQL port occupied')
  await ready(child, () => sql(c, 'SELECT 1') === '1', 'MySQL')
  if (existsSync(file('bootstrap.sql'))) unlinkSync(file('bootstrap.sql'))
  let cache
  if (!(await listening(redisPort))) {
    writeFileSync(
      file('cg-redis.conf'),
      [
        'bind 127.0.0.1',
        'protected-mode yes',
        'port ' + redisPort,
        'requirepass ' + c.redis,
        'appendonly yes',
        'appendfsync everysec',
        'save ""',
        'maxmemory 128mb',
        'maxmemory-policy volatile-lru',
      ].join('\n') + '\n',
    )
    cache = launch('redis', 'redis-server.exe', ['cg-redis.conf'])
  } else if (!owns('redis')) throw Error('Local Redis port occupied')
  await ready(cache, () => redis(['PING'], c) === 'PONG', 'Redis')
  return {
    SPRING_DATASOURCE_URL:
      'jdbc:mysql://127.0.0.1:' +
      mysqlPort +
      '/claimguard_workspace?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&sslMode=PREFERRED',
    SPRING_DATASOURCE_DRIVER_CLASS_NAME: 'com.mysql.cj.jdbc.Driver',
    SPRING_DATASOURCE_USERNAME: 'cgapp',
    SPRING_DATASOURCE_PASSWORD: c.db,
    SPRING_DATA_REDIS_HOST: '127.0.0.1',
    SPRING_DATA_REDIS_PORT: String(redisPort),
    SPRING_DATA_REDIS_PASSWORD: c.redis,
    CLAIMGUARD_REDIS_ENABLED: 'true',
    CLAIMGUARD_HYBRID_ENABLED: 'true',
  }
}
export async function stopStorage() {
  if (!existsSync(file('local.json'))) return
  const c = config()
  if (owns('redis') && (await listening(redisPort)) && redis(['PING'], c) === 'PONG')
    redis(['SHUTDOWN'], c)
  if (owns('mysql') && (await listening(mysqlPort)) && sql(c, 'SELECT 1') === '1') {
    execFileSync(
      mysql('mysqladmin'),
      ['--no-defaults', '-h', '127.0.0.1', '-P', String(mysqlPort), '-u', 'root', 'shutdown'],
      { ...opt, timeout: 60000, env: { ...process.env, MYSQL_PWD: c.root } },
    )
  }
}
