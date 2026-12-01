# Drone Tally – Tally-Rahmen über DJI Fly (DJI RC Pro 2)

Kleiner Cosmostreamer-Nachbau, nur mit der Tally-Funktion: Die App läuft im
Hintergrund auf der DJI RC Pro 2 und legt einen farbigen Rahmen über DJI Fly
(rot = Program, grün = Preview). Der Tally kommt vom ATEM über Tally Arbiter
und eine öffentliche Adresse wie `tally.domain.de`, ohne VPN und ohne Portfreigabe im Studio.

```
ATEM ──LAN── Tally Arbiter (Studio) ──► TLS-Brücke ──HTTPS──► tally.domain.de
                                                              (Caddy + Tally Arbiter)
                                                                      ▲
                                        DJI RC Pro 2: Drone Tally ────┘ HTTPS/WebSocket
```

Beide Seiten bauen nur ausgehende Verbindungen auf.

| Ordner | Inhalt |
|---|---|
| `android/` | App (Kotlin, ohne Zusatzbibliotheken außer socket.io) |
| `server/` | Cloud-Server: Tally Arbiter + Caddy (HTTPS, Passwort) |
| `studio/` | Studio: Tally Arbiter + TLS-Brücke |
| `.github/workflows/` | baut die APKs automatisch auf GitHub |

---

## 1. Cloud-Server (VPS)

Voraussetzungen: ein kleiner Linux-Server mit Docker und ein DNS-A-Record
`tally.domain.de` → IP des Servers. Die Ports 80 und 443 müssen offen sein.

1. Ordner `server/` auf den Server kopieren.
2. In `server/Caddyfile` die Domain eintragen und den Passwort-Hash erzeugen:
   ```bash
   docker run --rm caddy:2 caddy hash-password --plaintext 'DEIN-PASSWORT'
   ```
   Den Hash statt `HASH_HIER_EINTRAGEN` einsetzen.
3. Starten:
   ```bash
   docker compose up -d --build
   ```
   Beim Build läuft `patch-cloud-tally.js`, siehe [Hinweis zu Tally Arbiter](#hinweis-fehler-in-tally-arbiter-330).
4. `https://tally.domain.de` öffnen, mit Benutzer `drohne` und deinem Passwort anmelden.
   Danach erscheint die Tally-Arbiter-Oberfläche.
   - **Settings → Users:** die Standard-Passwörter von `admin` und `producer` ändern.
     Der Server hängt am Internet.
   - **Settings → Cloud Keys:** einen Key anlegen, z.B. eine lange Zufallszeichenkette.

## 2. Studio

1. Ordner `studio/` auf einen Rechner im ATEM-Netz kopieren.
2. In `studio/Caddyfile.bridge` die Domain eintragen (3×) und `benutzer:passwort` als Base64:
   ```bash
   printf 'drohne:DEIN-PASSWORT' | base64
   ```
   PowerShell:
   ```powershell
   [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("drohne:DEIN-PASSWORT"))
   ```
3. `docker compose up -d`, dann `http://<studio-rechner>:4455` öffnen:
   - **Sources:** „Blackmagic ATEM“ mit der IP des ATEM anlegen.
   - **Devices:** ein Device „Drohne“ anlegen. Unter Device Sources die ATEM-Quelle
     und den Eingang wählen, an dem die Drohne hängt.
   - **Cloud Destinations:** Host `tls-bridge`, Port `4456`, Key = der Cloud Key vom Server.
     Der Status sollte auf „connected“ springen.

> Tally Arbiter läuft bei dir schon als Desktop-App? Dann nur den Dienst
> `tls-bridge` starten, in `docker-compose.yml` den Port `127.0.0.1:4456:4456`
> freigeben und als Cloud Destination Host `127.0.0.1` eintragen.

Danach tauchen Quellen und Devices aus dem Studio auch auf dem Cloud-Server auf.

## 3. App bauen

**Variante A – GitHub (ohne eigene Android-Umgebung):** Den Projektordner als
(privates) Repository auf GitHub hochladen. Der Workflow „APK bauen“ läuft automatisch.
Unter **Actions → letzter Lauf → Artifacts → drone-tally-apks** gibt es beide APKs.

**Variante B – Android Studio:** Den Ordner `android/` öffnen. Dann
*Build → Generate App Bundles or APKs → Build APK(s)*. Die Variante wählst du unter
*Build Variants*.

Es gibt zwei APKs:

| APK | Wann |
|---|---|
| `drone-tally-standard.apk` | Normalfall. Braucht die Overlay-Freigabe **oder** die Bedienungshilfe. |
| `drone-tally-legacy.apk` | Wenn beides auf der Fernsteuerung nicht zu finden ist. Android erteilt die Overlay-Freigabe dann bei der Installation automatisch. Funktioniert nur bis Android 13. |

Es lässt sich immer nur eine der beiden Varianten installieren (gleicher Paketname).

## 4. Auf der RC Pro 2 installieren

Die APK auf eine microSD-Karte kopieren, auf der Fernsteuerung mit dem Dateimanager
öffnen und installieren. Alternativ über den Browser der Fernsteuerung herunterladen.

## 5. Rahmen über DJI Fly freischalten

Die App braucht **eine** der folgenden Möglichkeiten. Unten in der App siehst du,
welche aktiv ist („Rahmen wird angezeigt: …“).

1. **Overlay-Freigabe öffnen:** Der Knopf ruft die Einstellungsseite direkt auf.
   Das klappt oft auch dann, wenn der Menüpunkt in DJIs Einstellungen fehlt.
2. **Bedienungshilfen öffnen:** „Drone Tally Rahmen“ einschalten. Der Rahmen wird dann
   als Bedienungshilfe gezeichnet. Die App liest dabei keine Bildschirminhalte.
3. **Legacy-APK** installieren (siehe oben).
4. **adb über USB:** Entwickleroptionen und USB-Debugging müssen aktiv sein.
   ```bash
   adb shell appops set de.dronetally SYSTEM_ALERT_WINDOW allow
   # oder als Bedienungshilfe:
   adb shell settings put secure enabled_accessibility_services de.dronetally/.TallyAccessibilityService
   adb shell settings put secure accessibility_enabled 1
   ```

Mit **„Testrahmen anzeigen“** prüfst du das ohne Server: 3 s rot, dann 3 s grün.

## 6. Benutzung

1. Die Fernsteuerung braucht Internet: Handy-Hotspot oder WLAN.
2. In der App `tally.domain.de`, Benutzer und Passwort eintragen.
3. **Geräte laden**, dann „Drohne“ wählen und **Start** drücken.
4. DJI Fly öffnen. Der Rahmen liegt darüber, Berührungen gehen an DJI Fly durch.

### Automatischer Start

Das Häkchen **„Automatisch starten“** ist ab Werk an. Sobald ein Server eingetragen ist, gilt:

- **Beim Öffnen der App** wird die Geräteliste geladen und der Tally-Dienst direkt verbunden.
  Du musst nicht mehr auf Start drücken.
- **Beim Einschalten der Fernsteuerung** startet der Dienst von selbst im Hintergrund.
  Danach einfach DJI Fly öffnen.
- **Bei aktiver Bedienungshilfe** gibt es einen zweiten Weg: Android startet sie beim Hochfahren
  selbst, und sie startet dann den Tally-Dienst mit.
- **Nach einem Verbindungsabbruch** versucht die App alle paar Sekunden neu zu verbinden.
  Kommt WLAN oder Hotspot zurück, verbindet sie sofort.
- **Nach einem App-Update** läuft der Dienst ebenfalls wieder an.

Wichtig: Android lässt den Autostart erst zu, wenn die App nach der Installation
**einmal von Hand geöffnet** wurde. „Stopp“ beendet den Dienst nur bis zum nächsten Öffnen
der App oder Neustart der Fernsteuerung. Dauerhaft aus geht es über das Häkchen.

| Rahmen | Bedeutung |
|---|---|
| rot | Program (Drohne ist auf Sendung) |
| grün | Preview (abschaltbar) |
| orange blinkend, dünn | keine Verbindung zum Server (abschaltbar) |
| weiß blinkend | „Flash“ aus Tally Arbiter (Producer-Ansicht) |
| kein Rahmen | verbunden, aber nicht im Bild |

- Die Farben kommen aus den Bus-Einstellungen in Tally Arbiter.
- In Tally Arbiter erscheint die Fernsteuerung als Listener „DJI RC Pro 2 (Drone Tally)“.
  Dort kannst du sie flashen oder einem anderen Device zuweisen.

## Hinweis: Fehler in Tally Arbiter 3.3.0

Auf einem Cloud-Server bekommen Listener-Clients in Tally Arbiter 3.3.0 für
weitergeleitete Studio-Quellen **immer** „kein Tally“. Die Daten kommen zwar an,
aber `getDeviceStates()` liest nur lokal angeschlossene Quellen.
`server/patch-cloud-tally.js` ersetzt diese Funktion beim Docker-Build. Sie rechnet den
Zustand dann aus den Tally-Daten, die auch aus der Cloud ankommen.

Getestet mit 3.3.0: Studio → TLS-Brücke → Caddy mit Passwort → Cloud → Client.
Ohne Patch bleibt der Tally leer, mit Patch kommen Preview, Program und Aus korrekt an.
Passt das Skript nicht zu einer neueren Version, bricht der Build mit einer klaren
Meldung ab.
