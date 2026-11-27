# Burning Series für Cloudstream

Android-Erweiterung für den Serienkatalog von [Burning Series](https://burningseries.ac/). Die Startseite zeigt neue Serien und Serien mit neuen Folgen. Die Suche berücksichtigt alternative Titel. Die Detailansicht enthält Staffeln, Episoden, Cover und verfügbare Metadaten. Die Folgenliste bevorzugt deutsche Titel, sofern die Staffel eine deutsche Fassung anbietet.

Cloudstream kann direkt verfügbare Videodateien, HLS- und DASH-Quellen sowie unterstützte Hoster-Einbettungen abspielen. Wenn die Website eine interaktive Bestätigung verlangt, wähle im Folgenmenü **Bei Burning Series öffnen**. Bei mehreren Sprachfassungen erscheint eine Sprachauswahl. Den Player und ein gegebenenfalls eingeblendetes CAPTCHA bedienst du im Browser.

## Repository importieren

Der GitHub-Actions-Workflow baut bei einem Push auf `main` die Erweiterung und veröffentlicht `BurningSeries.cs3`, `plugins.json` und `repo.json` im Branch `builds`. Nach dem ersten erfolgreichen Lauf steht die Import-URL in der Zusammenfassung des Runs.

1. Lege das Projekt in einem für Cloudstream per HTTP erreichbaren GitHub-Repository ab und pushe auf `main`.
2. Kopiere die Manifest-URL aus GitHub Actions. Sie hat die Form `https://raw.githubusercontent.com/OWNER/REPO/builds/repo.json`.
3. Wähle in Cloudstream **Einstellungen → Erweiterungen → Repository hinzufügen**, füge die URL ein und installiere **BurningSeries**.

Die Installation per URL benötigt lesbaren Zugriff auf alle drei Dateien. Auf GitHub stellt ein öffentliches Repository diesen Zugriff bereit. Für einen eigenen HTTP-Server kannst du das Repository-Paket lokal erzeugen.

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
