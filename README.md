# Burning Series für Cloudstream

Android-Erweiterung für den Serienkatalog von [Burning Series](https://burningseries.ac/). Die Startseite zeigt neue Serien und Serien mit neuen Folgen. Die Suche berücksichtigt alternative Titel. Die Detailansicht enthält Staffeln, Episoden, Cover und verfügbare Metadaten. Die Folgenliste bevorzugt deutsche Titel, sofern die Staffel eine deutsche Fassung anbietet.

Bei einem Verbindungsfehler probiert das Plugin die offiziellen Adressen `burningseries.cx` und `bs.cine.to` mit regulärer HTTPS-Zertifikatsprüfung. Wenn die Verbindung wegen DNS- oder TLS-Fehlern auf allen Adressen scheitert, kann Google DNS über HTTPS die Adressen für das Plugin auflösen. Der Webbrowser verwendet seine eigene DNS-Einstellung.

Wähle unter **Einstellungen → Player → Bevorzugter Videoplayer** die Option **Cloudstream mit Burning-Series-Webplayer**. Du kannst sie auch für eine einzelne Folge über deren Folgenmenü auswählen. Wenn eine direkte Videoquelle verfügbar ist, öffnet sich der Cloudstream-Player. Andernfalls öffnet sich die Folgenseite im Browser. Bei mehreren Sprachfassungen erscheint eine Sprachauswahl. Die Auswahl des Hosters und ein gegebenenfalls eingeblendetes CAPTCHA bedienst du im Browser. Bei anderen Anbietern ruft die Option den normalen Cloudstream-Player auf.

## Repository importieren

1. Öffne in Cloudstream **Einstellungen → Erweiterungen → Repository hinzufügen**.
2. Füge die [Repository-URL](https://raw.githubusercontent.com/nerooo190/burningseries-cloudstream/builds/repo.json) ein und installiere **BurningSeries**.

Der GitHub-Actions-Workflow baut die Erweiterung bei einem Push auf `main` und veröffentlicht `BurningSeries.cs3`, `plugins.json` und `repo.json` im Branch `builds`. Für einen eigenen HTTP-Server lässt sich das Repository-Paket lokal erzeugen.

## Fertige CS3-Datei lokal installieren

Cloudstream auf dem Android-Gerät einmal starten und bei Bedarf den Zugriff auf alle Dateien erlauben. Bei verbundenem Gerät und aktivierter USB-Debugging-Option lässt sich die heruntergeladene Datei per ADB installieren.

```sh
adb shell mkdir -p /sdcard/Cloudstream3/plugins
adb push BurningSeries.cs3 /sdcard/Cloudstream3/plugins/
adb shell chmod -w /sdcard/Cloudstream3/plugins/BurningSeries.cs3
```

Starte Cloudstream danach neu.

## Lokal bauen

Voraussetzungen sind JDK 17 oder 21 sowie Android SDK Platform 35 und Build-Tools 35.0.0. Setze `ANDROID_HOME` auf das SDK-Verzeichnis oder hinterlege `sdk.dir` in `local.properties`. Der Build nutzt die Cloudstream-Prerelease-API.

```sh
./gradlew make makePluginsJson
```

Die Erweiterungsdatei liegt in `BurningSeries/build/BurningSeries.cs3`. Mit einem verbundenen Android-Gerät lässt sie sich über `./gradlew :BurningSeries:deployWithAdb` zum lokalen Test installieren.

Ein Repository-Paket für einen eigenen Server erzeugst du mit Python 3. Gib die Verzeichnis-URL an, unter der das Gerät die Dateien erreichen kann.

```sh
python3 scripts/package_repository.py https://example.org/cloudstream build/repository
```

Stelle den Inhalt von `build/repository` unter dieser URL bereit. Im Beispiel ist `https://example.org/cloudstream/repo.json` die Import-URL.

[Cloudstream-Entwicklerdokumentation](https://recloudstream.github.io/csdocs/devs/gettingstarted/)
