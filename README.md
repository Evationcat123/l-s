# LAN Chess (Android)

Kotlin + Jetpack Compose + Material 3, minSdk 26. Lokales Multiplayer-Schach über TCP, Host-Erkennung per UDP-Broadcast und manuelle IPv4-Eingabe.

## Build
Android Studio: Projekt öffnen und Gradle synchronisieren. JDK 17 und Android SDK 35 erforderlich.
```bash
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions baut bei Push und manuell (`workflow_dispatch`) und veröffentlicht das Debug-APK-Artefakt.

## Hotspot-Ablauf
1. Host aktiviert den persönlichen Hotspot, startet SERVER.
2. Client verbindet sich mit diesem WLAN, wählt CLIENT und sucht.
3. Wenn UDP-Broadcast vom Hotspot blockiert wird, die IPv4-Adresse des Host-Geräts manuell eingeben (in den WLAN-/Hotspot-Details des Android-Geräts prüfen).
4. Port 38471/TCP, Discovery 38472/UDP.

## Hinweise
- Die App benötigt keine Internetverbindung oder externen Server. Google/Maven-Repositories werden nur beim Build benötigt.
- UDP-Erkennung ist best-effort: Android-Hotspot-Firmware und Client-Isolation können Broadcasts verhindern. Manuelle IP ist der Fallback.
- TCP-JSON-Nachrichten sind größenbegrenzt; für den Einsatz in nicht vertrauenswürdigen Netzen sollte zusätzlich eine Sitzungskennung/Authentisierung und ein explizites Heartbeat-/Reconnect-Protokoll ergänzt werden.
- Die Regel-Engine enthält legale Zugfilterung, Rochade, En-passant, Umwandlung, Schach, Matt, Patt, 50-Züge-Regel, dreifache Wiederholung und unzureichendes Material. Für FIDE-Ansprüche auf Remis (z. B. dreifache Wiederholung/50 Züge) erfolgt hier automatische Adjudikation.
