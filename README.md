# HuPlay TV

YouTube für den Fernseher – als eigene App (APK) für Android TV, Google TV und Fire TV.
Kein Server, kein Docker, keine Werbung. Basis ist die Handy-App **HuPlay** (früher HuTube),
die Funktionsliste ist an **TubeHaus** angelehnt.

> Früher „HuTube TV“. Paketname (de.hutube.tv) und Repo bleiben gleich, damit Updates sich über die alte Version installieren.

## Funktionen

| Bereich | Was die App kann |
|---|---|
| Anmeldung | Google-Konto per Code (Fernseher zeigt Code, Eingabe am Handy unter yt.be/activate). Mehrere Profile mit „Wer schaut?“-Auswahl |
| Startseite | Persönliche YouTube-Empfehlungen in Reihen, „Weiterschauen“ |
| Abos | Leiste der abonnierten Kanäle (blauer Punkt = neue Videos) + neueste Videos |
| Suche | Vorschläge beim Tippen, Suchverlauf, Sprachsuche (falls das Gerät sie anbietet) |
| Kanäle | Videos, Shorts, Live, Playlists; Abonnieren |
| Bibliothek | YouTube-Verlauf, „Später ansehen“, „Videos, die ich mag“, eigene Playlists |
| Player | Steuerung per Fernbedienung, Spulen mit Vorschaubildern, Kapitel, Qualität, Untertitel (auch automatisch übersetzt), Tempo, Sleep-Timer, Warteschlange |
| Konto im Player | Mag ich / Mag ich nicht, Später ansehen, Abonnieren |
| Verlauf | Angeschaute Videos landen im echten YouTube-Verlauf (abschaltbar) |
| Blocker | Keine Werbung, SponsorBlock (Kategorien einzeln wählbar, automatisch oder mit Hinweis), Dislike-Zahlen (Return YouTube Dislike) |
| Shorts | Ein-/ausschaltbar; eigener Bereich, Hoch/Runter blättert |
| Links | YouTube-Links und Zeitmarken aus Beschreibungen öffnen in der App; andere Weblinks werden ignoriert. YouTube-Links aus anderen Apps können geteilt werden |
| Designs | Neon und Klassisch in den HuPlay-Farben (Blau) |

## Bedienung im Player

| Taste | Wirkung |
|---|---|
| OK | Pause/Weiter (zeigt die Bedienleiste) |
| ← / → | 10 s zurück/vor – gedrückt halten spult schneller, mit Vorschaubild |
| ↓ | Bedienleiste (Qualität, Untertitel, Tempo, Kapitel, Sleep-Timer, Mag ich …) |
| ↑ | Details: Beschreibung, Zeitmarken, Kommentare, ähnliche Videos |
| Zurück | Leiste/Details schließen, dann Player beenden |
| OK lange / Menü-Taste auf einer Kachel | Menü (Später ansehen, Kanal öffnen) |

## Damit die App weiterläuft, wenn YouTube etwas ändert

1. **Mehrere Wege zum Video:** zuerst direkt (NewPipe Extractor), dann frisch neu geladen,
   dann über öffentliche Piped- und Invidious-Server.
2. **Einstellungsdatei** `config/remote.json` in diesem Repo: Die App lädt sie bei jedem Start.
   Dort lassen sich ohne neue APK z. B. die TV-Client-Version, Ausweich-Server oder ein Hinweis
   für alle Geräte (`message`) ändern.
3. **Automatische Updates:** Jeder Push auf `main` baut eine APK und veröffentlicht sie als Release.
   Die App prüft beim Start, ob es eine neuere Version gibt, und installiert sie auf Knopfdruck.
4. **NewPipe automatisch aktuell:** Der Workflow „NewPipe Extractor aktualisieren“ prüft täglich
   auf eine neue Version und baut dann selbstständig ein Update.
5. **Proxy** in den Einstellungen als Notlösung, falls YouTube die eigene Adresse sperrt.

## APK bauen

Automatisch über GitHub Actions (siehe oben): *Actions → letzter Lauf → Artifacts* oder unter *Releases*.

Lokal: Ordner in Android Studio öffnen und *Build → Build APK(s)*, oder `./gradlew assembleRelease`.

## Installieren

* **Android TV / Google TV:** APK z. B. mit der App „Send files to TV“ oder per USB-Stick übertragen und öffnen.
* **Fire TV:** Einstellungen → Mein Fire TV → Entwickleroptionen → „Apps unbekannter Herkunft“ für die
  App „Downloader“ erlauben. In „Downloader“ die Adresse der APK aus dem neuesten Release eingeben.
* Funktioniert **nicht** auf Geräten mit Vega OS (z. B. Fire TV Stick 4K Select) – dort lassen sich keine APKs installieren.

## Hinweise

* Inoffizielle YouTube-Apps verstoßen gegen die YouTube-Nutzungsbedingungen. Die App ist für den privaten Gebrauch gedacht.
* Der Signaturschlüssel liegt unter `keystore/` (nötig, damit Updates sich über die alte Version installieren lassen).
* Anmeldung nach dem Vorbild von SmartTube (MIT-Lizenz), YouTube-Zugriff über NewPipe Extractor (GPL-3.0).

## Aufbau

```
app/src/main/java/de/hutube/tv/
├── App.kt              Start: Speicher, Einstellungsdatei, NewPipe, Player, Update-Prüfung
├── account/            TV-Anmeldung (TvAuth), Profile, InnerTube (TV-Client), Feeds, Abos, Likes,
│                       Verlauf-Meldung (WatchReporter), SponsorBlock, Dislikes
├── config/             Einstellungsdatei aus GitHub (RemoteConfig), Updates (Updater)
├── data/               Modelle, Speicher, NewPipe-Zugriff (YouTubeRepo)
├── player/             PlayerManager, Ausweich-Quellen (Piped/Invidious), Spurwahl, Untertitel
└── ui/                 Compose-Oberfläche für die Fernbedienung
```
