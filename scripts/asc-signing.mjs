#!/usr/bin/env node
// App Store Connect API calls for the TestFlight workflow (TT-154, D47). Node 20 or later, no packages.
//
//   node scripts/asc-signing.mjs setup <dir>   creates an Apple Distribution certificate from <dir>/csr.pem and an
//                                              App Store profile for the app and one for its widget extension
//                                              (TT-174), registering the extension's App ID the first time; writes
//                                              cert.cer, profile.mobileprovision, widgets.mobileprovision and
//                                              state.json to <dir>
//   node scripts/asc-signing.mjs wait          waits until build $BUILD_NUMBER has finished processing
//   node scripts/asc-signing.mjs cleanup [dir] deletes the profiles and revokes the certificate (ids from
//                                              <dir>/state.json, or $ASC_PROFILE_ID, comma-separated, and
//                                              $ASC_CERTIFICATE_ID)
//
// Needs an App Store Connect API key with the Admin role: ASC_KEY_ID, ASC_ISSUER_ID and ASC_KEY_P8 (the .p8 contents).
// Each run makes its own certificate and revokes it once its build is processed, so no certificate is kept in secrets.
// Revoking does not affect builds already in TestFlight or the App Store, which Apple re-signs.
import { createPrivateKey, sign } from 'node:crypto'
import { appendFileSync, existsSync, readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'

const BUNDLE_ID = 'ca.traintimes.TrainTimes'
// The widget extension (TT-174, D67): its own App ID and profile, embedded in the app.
const WIDGETS_BUNDLE_ID = `${BUNDLE_ID}.Widgets`
const API = process.env.ASC_API_BASE ?? 'https://api.appstoreconnect.apple.com'

function env(name) {
  const value = process.env[name]?.trim()
  if (!value) throw new Error(`Missing ${name}. Add it under Settings › Secrets and variables › Actions.`)
  return value
}

function token() {
  const now = Math.floor(Date.now() / 1000)
  const part = (object) => Buffer.from(JSON.stringify(object)).toString('base64url')
  const input = `${part({ alg: 'ES256', kid: env('ASC_KEY_ID'), typ: 'JWT' })}.${part({
    iss: env('ASC_ISSUER_ID'), iat: now, exp: now + 15 * 60, aud: 'appstoreconnect-v1'
  })}`
  const key = createPrivateKey(env('ASC_KEY_P8').replace(/\\n/g, '\n'))
  return `${input}.${sign('sha256', Buffer.from(input), { key, dsaEncoding: 'ieee-p1363' }).toString('base64url')}`
}

async function api(method, path, body) {
  const response = await fetch(API + path, {
    method,
    headers: { Authorization: `Bearer ${token()}`, 'Content-Type': 'application/json' },
    body: body && JSON.stringify(body)
  })
  if (response.status === 204) return null
  const json = await response.json().catch(() => ({}))
  if (!response.ok) {
    const detail = (json.errors ?? []).map((e) => `${e.title ?? e.code}: ${e.detail ?? ''}`).join('; ')
    const error = new Error(`${method} ${path} → ${response.status} ${detail}`)
    error.status = response.status
    throw error
  }
  return json
}

function output(name, value) {
  if (process.env.GITHUB_OUTPUT) appendFileSync(process.env.GITHUB_OUTPUT, `${name}=${value}\n`)
}

async function setup(dir) {
  const statePath = join(dir, 'state.json')
  const state = {}
  const save = () => writeFileSync(statePath, JSON.stringify(state, null, 2))

  const certificate = await api('POST', '/v1/certificates', {
    data: { type: 'certificates', attributes: { certificateType: 'DISTRIBUTION', csrContent: readFileSync(join(dir, 'csr.pem'), 'utf8') } }
  })
  state.certificateId = certificate.data.id
  save()
  output('certificate', state.certificateId)
  writeFileSync(join(dir, 'cert.cer'), Buffer.from(certificate.data.attributes.certificateContent, 'base64'))
  console.log(`Created certificate ${state.certificateId} (${certificate.data.attributes.name})`)

  state.profiles = []
  for (const [identifier, name, file] of [
    [BUNDLE_ID, 'Train Times', 'profile.mobileprovision'],
    [WIDGETS_BUNDLE_ID, 'Train Times Widgets', 'widgets.mobileprovision']
  ]) {
    const bundle = await bundleId(identifier, name)
    if (identifier === BUNDLE_ID) {
      await ensureWeatherKit(bundle)
      await ensureAssociatedDomains(bundle)
    }
    const profile = await api('POST', '/v1/profiles', {
      data: {
        type: 'profiles',
        attributes: { name: `${name} TestFlight ${Date.now()}`, profileType: 'IOS_APP_STORE' },
        relationships: {
          bundleId: { data: { type: 'bundleIds', id: bundle.id } },
          certificates: { data: [{ type: 'certificates', id: state.certificateId }] }
        }
      }
    })
    const { name: profileName, uuid } = profile.data.attributes
    state.profiles.push({ id: profile.data.id, bundleId: identifier, name: profileName, uuid })
    save()
    writeFileSync(join(dir, file), Buffer.from(profile.data.attributes.profileContent, 'base64'))
    console.log(`Created profile ${profileName}`)
  }
  // testflight.sh reads the app's profile from profileName/profileUuid and the extension's from widgets*.
  const [app, widgets] = state.profiles
  Object.assign(state, {
    profileName: app.name, profileUuid: app.uuid, widgetsProfileName: widgets.name, widgetsProfileUuid: widgets.uuid
  })
  save()
  output('profile', state.profiles.map((p) => p.id).join(','))
}

/// The App ID for `identifier`, registered first if the team does not have it yet (the widget extension's, TT-174).
async function bundleId(identifier, name) {
  const bundles = await api('GET', `/v1/bundleIds?filter[identifier]=${identifier}&limit=200`)
  const found = bundles.data.find((b) => b.attributes.identifier === identifier)
  if (found) return found
  if (identifier === BUNDLE_ID) throw new Error(`No App ID ${BUNDLE_ID} in this team`)
  const created = await api('POST', '/v1/bundleIds', {
    data: { type: 'bundleIds', attributes: { identifier, name, platform: 'IOS' } }
  })
  console.log(`Registered App ID ${identifier}`)
  return created.data
}

/// WeatherKit (TT-226, D105): the app's `com.apple.developer.weatherkit` entitlement needs the capability on its App ID
/// before the profile is made. The API documents no capability type for it, so this tries the portal's name and, if Apple
/// refuses, says where to tick it; it never stops the build itself.
async function ensureWeatherKit(bundle) {
  try {
    const capabilities = await api('GET', `/v1/bundleIds/${bundle.id}/bundleIdCapabilities?limit=200`)
    if (capabilities.data.some((c) => /WEATHER/i.test(c.attributes?.capabilityType ?? ''))) return
    await api('POST', '/v1/bundleIdCapabilities', {
      data: {
        type: 'bundleIdCapabilities',
        attributes: { capabilityType: 'WEATHERKIT' },
        relationships: { bundleId: { data: { type: 'bundleIds', id: bundle.id } } }
      }
    })
    console.log(`Switched on WeatherKit for ${BUNDLE_ID}`)
  } catch (error) {
    console.log(`::warning::WeatherKit could not be checked or switched on for ${BUNDLE_ID} (${error.message}). ` +
      'If signing fails on com.apple.developer.weatherkit: developer.apple.com › Certificates, Identifiers & Profiles › ' +
      `Identifiers › ${BUNDLE_ID} › tick WeatherKit under Capabilities and App Services › Save.`)
  }
}

/// Associated Domains (TT-291, D160): the app's `applinks:traintimes.ca` opens a shared train's traintimes.ca link as its
/// Trip details, and needs the capability on its App ID before the profile is made. Like WeatherKit, it never stops the
/// build itself.
async function ensureAssociatedDomains(bundle) {
  try {
    const capabilities = await api('GET', `/v1/bundleIds/${bundle.id}/bundleIdCapabilities?limit=200`)
    if (capabilities.data.some((c) => c.attributes?.capabilityType === 'ASSOCIATED_DOMAINS')) return
    await api('POST', '/v1/bundleIdCapabilities', {
      data: {
        type: 'bundleIdCapabilities',
        attributes: { capabilityType: 'ASSOCIATED_DOMAINS' },
        relationships: { bundleId: { data: { type: 'bundleIds', id: bundle.id } } }
      }
    })
    console.log(`Switched on Associated Domains for ${BUNDLE_ID}`)
  } catch (error) {
    console.log(`::warning::Associated Domains could not be checked or switched on for ${BUNDLE_ID} (${error.message}). ` +
      'If signing fails on com.apple.developer.associated-domains: developer.apple.com › Certificates, Identifiers & ' +
      `Profiles › Identifiers › ${BUNDLE_ID} › tick Associated Domains under Capabilities › Save.`)
  }
}

async function wait() {
  const build = env('BUILD_NUMBER')
  const apps = await api('GET', `/v1/apps?filter[bundleId]=${BUNDLE_ID}`)
  const app = apps.data.find((a) => a.attributes.bundleId === BUNDLE_ID)
  if (!app) throw new Error(`No App Store Connect app for ${BUNDLE_ID}`)
  const deadline = Date.now() + 50 * 60 * 1000
  let last = ''
  while (Date.now() < deadline) {
    const builds = await api('GET', `/v1/builds?filter[app]=${app.id}&filter[version]=${build}&limit=1`)
    const state = builds.data[0]?.attributes.processingState ?? 'not visible yet'
    if (state !== last) console.log(`Build ${build}: ${state}`)
    last = state
    if (state === 'VALID') return console.log(`Build ${build} is processed and ready in TestFlight.`)
    if (state === 'FAILED' || state === 'INVALID') throw new Error(`Build ${build} is ${state}; Apple emails the reason.`)
    await new Promise((resolve) => setTimeout(resolve, 60_000))
  }
  throw new Error(`Build ${build} was still processing after 50 minutes; check TestFlight.`)
}

async function cleanup(dir) {
  const state = dir && existsSync(join(dir, 'state.json')) ? JSON.parse(readFileSync(join(dir, 'state.json'), 'utf8')) : {}
  const profileIds = state.profiles?.map((p) => p.id) ?? (process.env.ASC_PROFILE_ID ?? '').split(',').filter(Boolean)
  const certificateId = state.certificateId ?? process.env.ASC_CERTIFICATE_ID
  const removals = [
    ...profileIds.map((id) => [`/v1/profiles/${id}`, 'profile']),
    [certificateId && `/v1/certificates/${certificateId}`, 'certificate']
  ]
  for (const [path, label] of removals) {
    if (!path) continue
    try {
      await api('DELETE', path)
      console.log(`Removed the ${label}`)
    } catch (error) {
      if (error.status !== 404 && error.status !== 409) throw error
      console.log(`The ${label} was already gone (${error.status})`)
    }
  }
}

const [command, dir] = process.argv.slice(2)
const commands = { setup: () => setup(dir), wait, cleanup: () => cleanup(dir) }
if (!commands[command]) {
  console.error('Usage: asc-signing.mjs setup <dir> | wait | cleanup [dir]')
  process.exit(2)
}
commands[command]().catch((error) => {
  console.error(`::error::${error.message}`)
  process.exit(1)
})
