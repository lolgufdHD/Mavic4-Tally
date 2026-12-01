#!/usr/bin/env node
/*
 * Korrektur für Tally Arbiter (getestet mit 3.3.0):
 *
 * Auf einem Cloud-Server bekommen Listener-Clients (Tally-Lampen, Drone Tally App)
 * für weitergeleitete Cloud-Quellen immer einen leeren Tally. Ursache:
 * getDeviceStates() liest den Tally nur aus lokal angeschlossenen Quellen
 * (SourceClients[...].tally.value). Cloud-Quellen haben dort keinen Eintrag.
 *
 * Die Tally-Daten aller Quellen – lokal und aus der Cloud – liegen aber in
 * currentSourceTallyData (pro Device Source). Dieses Skript ersetzt
 * getDeviceStates() durch eine Variante, die den Zustand daraus berechnet
 * (inkl. "linked busses"). Für lokale Quellen ändert sich am Ergebnis nichts.
 *
 * Aufruf: node patch-cloud-tally.js /app/dist/index.js
 */
const fs = require('fs')

const path = require('path')

// Datei finden: angegebener Pfad oder Suche unter /app
function findIndex(start, depth) {
	if (depth > 4 || !fs.existsSync(start)) return null
	for (const entry of fs.readdirSync(start, { withFileTypes: true })) {
		if (entry.name === 'node_modules' || entry.name === 'ui-dist') continue
		const p = path.join(start, entry.name)
		if (entry.isDirectory()) {
			const found = findIndex(p, depth + 1)
			if (found) return found
		} else if (entry.name === 'index.js' && fs.readFileSync(p, 'utf8').includes('function getDeviceStates(')) {
			return p
		}
	}
	return null
}
let file = process.argv[2] || '/app/dist/index.js'
if (!fs.existsSync(file)) file = findIndex('/app', 0)
if (!file) {
	console.error('patch-cloud-tally: FEHLER – dist/index.js von Tally Arbiter nicht gefunden')
	process.exit(1)
}
let src = fs.readFileSync(file, 'utf8')

const MARKER = '/* drone-tally-patch: getDeviceStates */'
if (src.includes(MARKER)) {
	console.log('patch-cloud-tally: bereits angewendet')
	process.exit(0)
}

function fail(msg) {
	console.error('patch-cloud-tally: FEHLER – ' + msg)
	console.error('Die Tally-Arbiter-Version passt nicht zu diesem Patch. Bitte eine getestete Version (3.3.0) verwenden.')
	process.exit(1)
}

const start = src.indexOf('function getDeviceStates(')
if (start < 0) fail('getDeviceStates() nicht gefunden')
let end = src.indexOf('\nfunction ', start + 10)
if (end < 0) fail('Ende von getDeviceStates() nicht gefunden')
const original = src.slice(start, end)

// Namen der Variablen aus dem kompilierten Original übernehmen
const devicesExpr = (original.match(/=\s*([\w.$]+)\s*\.filter\(\(d\)/) || [])[1]
const configExpr = (original.match(/([\w.$]+)\.bus_options\.map/) || [])[1]
const deviceSourcesExpr = (original.match(/const deviceSources = ([\w.$]+)\.filter/) || [])[1]
if (!devicesExpr || !configExpr || !deviceSourcesExpr) fail('Aufbau von getDeviceStates() unbekannt')
// Je nach Version als Modulvariable oder als Export kompiliert
function resolveVar(name) {
	if (new RegExp('exports\\.' + name + '\\s*=').test(src)) return 'exports.' + name
	if (new RegExp('(let|var|const)\\s+' + name + '\\b').test(src)) return name
	fail(name + ' nicht gefunden')
}
const sourceTally = resolveVar('currentSourceTallyData')

const replacement = `function getDeviceStates(deviceId) {
    ${MARKER}
    return ${devicesExpr}
        .filter((d) => (deviceId ? d.id == deviceId : true))
        .flatMap((d) => ${configExpr}.bus_options.map((b) => {
        const deviceSources = ${deviceSourcesExpr}.filter((s) => s.deviceId == d.id);
        const inBus = deviceSources.filter((s) => ((${sourceTally} && ${sourceTally}[s.id]) || []).includes(b.id));
        const linked = (d.linkedBusses || []).includes(b.id);
        // verknüpfter Bus: alle Quellen müssen aktiv sein, sonst reicht eine
        const active = linked ? (deviceSources.length > 0 && inBus.length === deviceSources.length) : inBus.length > 0;
        return { busId: b.id, deviceId: d.id, sources: active ? inBus.map((s) => s.id) : [] };
    }));
}
`

src = src.slice(0, start) + replacement + src.slice(end)
fs.writeFileSync(file, src)
console.log(
	'patch-cloud-tally: getDeviceStates() ersetzt (' +
		[devicesExpr, configExpr, deviceSourcesExpr, sourceTally].join(', ') +
		')',
)
