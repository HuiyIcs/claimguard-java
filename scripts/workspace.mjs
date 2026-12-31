// Starts only the loopback demo. Java handles authentication, persistence and all model calls.
import { startStorage, stopStorage } from './storage.mjs'
import { spawn, execFileSync } from 'node:child_process'
import {
  existsSync,
  mkdirSync,
  openSync,
  closeSync,
  readFileSync,
  writeFileSync,
  unlinkSync,
} from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { setTimeout as delay } from 'node:timers/promises'

const root = fileURLToPath(new URL('../', import.meta.url))
process.chdir(root)
const flags = new Set(process.argv.slice(2))
const repo = process.env.CLAIMGUARD_MAVEN_REPO || join(process.env.USERPROFILE, '.m2', 'repository')
const h2 = join(repo, 'com/h2database/h2/2.3.232/h2-2.3.232.jar')
const jar = 'target/claimguard-0.1.0-SNAPSHOT.jar'
const url = 'http://127.0.0.1:5173/'
const entry = url + (flags.has('--finance') ? '#finance' : flags.has('--employee') ? '#employee' : '')
const api = 'http://127.0.0.1:18080/'
mkdirSync('target', { recursive: true })
const services = {
  workspace: {
    name: 'java.exe',
    marker: jar,
    port: 18080,
    check: async () => {
      const r = await fetch(api + 'actuator/health', { signal: AbortSignal.timeout(3000) })
      return r.ok && (await r.json()).status === 'UP'
    },
  },
  frontend: {
    name: 'node.exe',
    marker: 'vite/bin/vite.js preview --mode demo',
    port: 5173,
    check: async () => {
      const r = await fetch(url, { signal: AbortSignal.timeout(3000) })
      return r.ok && (await r.text()).includes('ClaimGuard')
    },
  },
}
const pidFile = (key) => 'target/' + key + '.pid'
function managedProcess(key) {
  if (!existsSync(pidFile(key))) return
  const id = Number(readFileSync(pidFile(key), 'utf8').trim())
  if (!Number.isSafeInteger(id) || id <= 0) throw Error('Invalid pid file for ' + key)
  try {
    process.kill(id, 0)
  } catch (e) {
    if (e.code === 'ESRCH') return
    throw e
  }
  const service = services[key]
  const cmd =
    'Get-CimInstance Win32_Process -Filter "ProcessId=' +
    id +
    '" | Select-Object Name,CommandLine | ConvertTo-Json -Compress'
  const raw = execFileSync('powershell.exe', ['-NoProfile', '-NonInteractive', '-Command', cmd], {
    encoding: 'utf8',
    windowsHide: true,
  })
  if (!raw.trim()) return
  const info = JSON.parse(raw)
  if (
    info.Name.toLowerCase() === service.name &&
    info.CommandLine?.includes(service.marker) &&
    (key !== 'workspace' || info.CommandLine.includes('--server.port=18080'))
  )
    return id
}
async function stop(key) {
  const id = managedProcess(key)
  if (id) {
    process.kill(id)
    console.log('Stopped ' + key + ' (' + id + ')')
  }
  if (existsSync(pidFile(key))) unlinkSync(pidFile(key))
}
async function online(key) {
  try {
    return await services[key].check()
  } catch {
    return false
  }
}
async function ensure(key, executable, args, cwd, env) {
  const service = services[key]
  let id = managedProcess(key)
  if (!id && (await online(key)))
    throw Error('Port ' + service.port + ' already in use. Check the existing service.')
  if (!id) {
    console.log('Starting ' + key + '...')
    const out = openSync('target/' + key + '.log', 'w')
    const err = openSync('target/' + key + '-error.log', 'w')
    const child = spawn(executable, args, {
      cwd,
      env,
      detached: true,
      windowsHide: true,
      stdio: ['ignore', out, err],
    })
    closeSync(out)
    closeSync(err)
    await new Promise((resolve, reject) => {
      child.once('spawn', resolve)
      child.once('error', reject)
    })
    id = child.pid
    writeFileSync(pidFile(key), String(id))
    child.unref()
  }
  for (let i = 0; i < 120; i++) {
    try {
      process.kill(id, 0)
    } catch {
      break
    }
    if (await online(key)) return
    await delay(700)
  }
  throw Error('Cannot start ' + key + '. Check target/' + key + '.log and target/' + key + '-error.log')
}
function buildOcr() {
  if (process.platform !== 'win32') return
  const framework = join(process.env.SystemRoot, 'Microsoft.NET', 'Framework64', 'v4.0.30319')
  const refs = ['Foundation', 'Graphics', 'Storage', 'Media', 'Globalization'].map(
    (n) => '/r:' + join(process.env.SystemRoot, 'System32', 'WinMetadata', 'Windows.' + n + '.winmd'),
  )
  try {
    execFileSync(
      join(framework, 'csc.exe'),
      [
        '/nologo',
        '/out:target\\ReceiptOcr.exe',
        '/r:' + join(framework, 'System.Runtime.WindowsRuntime.dll'),
        '/r:' + join(framework, 'System.Runtime.dll'),
        ...refs,
        'scripts\\ReceiptOcr.cs',
      ],
      { windowsHide: true },
    )
  } catch {
    console.warn('Windows OCR unavailable. Manual entry is enabled.')
  }
}
async function start() {
  buildOcr()
  if (!existsSync(jar) || (flags.has('--h2') && !existsSync(h2)))
    throw Error('Missing jar or H2. Follow docs/WORKSPACE.md to build with Maven.')
  const storage = flags.has('--h2') ? { MANAGEMENT_HEALTH_REDIS_ENABLED: 'false' } : await startStorage()
  await ensure(
    'workspace',
    'java.exe',
    [
      '-cp',
      jar,
      'org.springframework.boot.loader.launch.PropertiesLauncher',
      '--spring.profiles.active=local',
      '--server.port=18080',
      '--claimguard.desktop=true',
      '--spring.web.resources.add-mappings=true',
      '--server.address=127.0.0.1',
    ],
    root,
    {
      ...process.env,
      ...(flags.has('--h2') ? { LOADER_PATH: h2 } : {}),
      SPRING_DATASOURCE_URL: 'jdbc:h2:file:./data/private/workbench;MODE=MySQL;DATABASE_TO_LOWER=TRUE',
      SPRING_DATASOURCE_DRIVER_CLASS_NAME: 'org.h2.Driver',
      SPRING_DATASOURCE_USERNAME: 'sa',
      SPRING_DATASOURCE_PASSWORD: '',
      ...storage,
      CLAIMGUARD_ACCOUNTS_MANAGER: 'Manager-2026',
      CLAIMGUARD_ACCOUNTS_MARKETING: 'Market-2026',
      CLAIMGUARD_ACCOUNTS_DIRECTOR: 'Director-2026',
      CLAIMGUARD_ACCOUNTS_ADMIN: 'Admin-2026',
      CLAIMGUARD_ACCOUNTS_EMPLOYEE: 'Claim-2026',
      CLAIMGUARD_ACCOUNTS_FINANCE: 'Review-2026',
      CLAIMGUARD_ACCOUNTS_COLLEAGUE: 'Other-2026',
    },
  )
  if (flags.has('--backend-only')) return
  if (!existsSync('frontend/node_modules/vite'))
    throw Error('Missing Vue build. Follow docs/WORKSPACE.md to build the UI.')
  if (!existsSync('frontend/dist/index.html') ||
      !readFileSync('frontend/dist/index.html', 'utf8').includes('data-demo="true"')) {
    console.log('Building Vue demo...')
    execFileSync(process.execPath, ['node_modules/vite/bin/vite.js', 'build', '--mode', 'demo'],
      {cwd: join(root, 'frontend'), windowsHide: true, stdio: 'inherit'})
  }
  await ensure(
    'frontend',
    process.execPath,
    ['node_modules/vite/bin/vite.js', 'preview', '--mode', 'demo'],
    join(root, 'frontend'),
    process.env,
  )
  console.log('ClaimGuard ' + entry)
  if (!flags.has('--no-browser'))
    spawn('explorer.exe', [entry], { stdio: 'ignore', windowsHide: true }).unref()
}
try {
  if (flags.has('stop')) {
    await stop('frontend')
    await stop('workspace')
    await stopStorage()
  } else await start()
} catch (e) {
  console.error(e.message)
  process.exitCode = 1
}



