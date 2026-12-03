# PLAN.md — VolumeManager

Projectgeheugen. Elke sessie begint bij nul en leest dit bestand eerst.

## Wat is dit

Android-app (Kotlin, Jetpack Compose) om het volume van elke app apart te regelen.
Gebruikt Shizuku voor toegang tot privileged audio-APIs. Vereist Android 13 (minSdk 33).

- Fork van `yume-chan/VolumeManager` (remote `upstream`); Donalds werk staat op `origin` = `donalddop/VolumeManager`.
- Package: `moe.chensi.volume` · compileSdk 36 · targetSdk 35
- Build: `.\gradlew assembleDebug` en `.\gradlew test` (Gradle wrapper, Java 21)
- CI: `.github/workflows/build.yml`

## Waar de app nu staat

Werkend en in gebruik. Opgebouwd bovenop de upstream-app:

- Perceptuele volumecurve (`data/VolumeCurve.kt`, 40 dB slider-curve)
- Instellingenscherm: paneel, positie, volumetoetsen, zwevende knop (`SettingsActivity.kt`)
- Compact paneel in One UI-stijl: brede tracksliders met het icoon in de track, opent ingeklapt met een chevron, ringslider volgt de tril-/stilstand en is aan meldingen gelinkt, uitvoerkiezer en tandwiel in de kop (`compose/CompactVolumePanel.kt`)
- Samsung-achtig geluidspaneel: sound/vibrate/silent, DND, ring/notificatie/media (`compose/SystemVolumePanel.kt`)
- Quick Settings-tile als ingang (`QuickSettingsTileService.kt`)
- Media pauzeren tijdens gesprekken en pauze houden daarna, behalve met koptelefoon/headset op (instelbaar) (`calls/CallMediaPauser.kt`, `calls/MediaListenerService.kt`)
- Alle apps tegelijk afspelen (Instellingen > Geluid, standaard uit): externe audio-focuspolicy via Shizuku die elke focusaanvraag GRANTED geeft, wekker pauzeert anderen, gesprek dempt ze (`audio/MixAllFocusPolicy.kt`, stubs in `hidden-stub/`). Registreert alleen buiten een gesprek: tijdens een gesprek registreren laat een LOCK van Telecom op de focusstack achter waardoor alle focusaanvragen falen tot het volgende gesprek of een herstart.

## Waar het naartoe gaat

Donald bepaalt per ronde wat er gebeurt; er staat géén vaste roadmap.
Wat nog niet geïmplementeerd is (uit de README, ter inspiratie, niet besloten):

- Uitvoerapparaat per app instellen (API bestaat, niet gebouwd)
- Links-rechtsbalans (andere API, niet gebouwd)
- Equalizer
- Er zijn nog geen echte tests: alleen de gegenereerde `ExampleUnitTest` / `ExampleInstrumentedTest`

## Huisregels

- Commits en codecommentaar in het Engels; uitleg aan Donald in het Nederlands.
- Commentaar legt uit *waarom* iets zo is, inclusief wat geprobeerd is en niet werkte.
- Nooit secrets, keystores, `local.properties` of `.env` committen.
- Verifiëren voor "klaar": `.\gradlew assembleDebug` én `.\gradlew test` moeten slagen.
- Gradle-builds duren lang en de verbinding met de pc knipt rond een minuut af:
  start ze losgekoppeld (`Start-Process powershell`) met een sentinel-bestand dat je daarna pollt,
  niet wachten binnen één call.
- De sentinel moet de exit-code uit een scriptbestand schrijven, niet uit een Start-Process-argumentstring:
  daarin wordt `$LASTEXITCODE` ge-escaped en blijft de sentinel leeg (zie de ronde van 2026-11-21).
  Werkende vorm: script naar een .ps1 schrijven met `[IO.File]::WriteAllText`, dan `Start-Process powershell -ArgumentList '-File',$p`.
- Gedrag op een echt toestel kan vanaf hier niet getest worden — dat eerlijk benoemen, nooit "werkt" zeggen.
- Commit-messages BOM-vrij schrijven: `Set-Content -Encoding utf8` zet in PowerShell 5.1 een BOM
  voor de eerste regel, die dan in de commit-titel belandt (zie `c23f4c8` en `a5fe189`).
  Gebruik `git commit -m` of `[IO.File]::WriteAllText($p,$s,(New-Object System.Text.UTF8Encoding $false))`.
- Niet-ASCII in een PowerShell-commando komt via de MCP-route Latin-1-gedecodeerd aan: een letterlijke
  em dash belandt dubbel gecodeerd in het bestand. Bouw zulke tekens in het script op met
  ([char]0x2014).ToString() en controleer na het schrijven de codepoints, niet de console-weergave
  (die rendert soms Latin-1) (ronde 2026-11-25).
- String.Replace(string, char) kiest in PowerShell de (char,char)-overload: een string van meer dan een
  teken geeft dan $null terug en WriteAllText schrijft het bestand leeg. Zo liep PLAN.md op 2026-11-25
  even leeg (hersteld met git checkout). Geef twee strings mee en controleer dat de nieuwe lengte groeide.
- Elke ronde eindigt met een blok `## Nodig van Donald`: genummerde actiepunten die alleen hij kan
  afhandelen (keuze, oordeel, iets op een toestel testen), met tussen haakjes wat er gebeurt als hij
  niets zegt. Niets nodig? Dan letterlijk "Niets - je hoeft nu niets te doen." Zo gevraagd op 22-11-2026.
- Buildscripts, sentinels en ander scratch-materiaal buiten de repo zetten (bijv. in de TEMP-map): .build-sentinel in de projectmap maakte de tree vuil omdat het niet in .gitignore staat (ronde 2026-11-23).
- Lezen moet ook via [IO.File]::ReadAllText: Get-Content -Raw leest in PowerShell 5.1 een UTF-8-bestand
  zonder BOM als Windows-1252, waardoor een em dash dubbel gecodeerd in het bestand belandt.
  Zo ging het mis in de ronde van 2026-11-27 (hersteld met git checkout). Controleer na het schrijven
  altijd de codepoints op 0xC3, 0xE2 en 0xFFFD, niet de console-weergave.
- [IO.File]::ReadAllText/WriteAllText gebruiken de .NET-werkmap, niet die van PowerShell: na een
  Set-Location leest een relatief pad het bestand als 0 bytes (of schrijft naar de verkeerde map), en dat
  ziet eruit als een leeg bestand. Altijd het volledige pad meegeven (ronde 2026-11-29).
- Een app op het toestel zetten: adb staat op C:\Users\donald\AppData\Local\Android\Sdk\platform-tools\adb.exe (niet in PATH),
  de debug-APK op app\build\outputs\apk\debug\app-debug.apk, installeren met adb install -r (bewaart zijn instellingen).
  Let op: adb devices laat de MCP-call vastlopen zolang de adb-server nog moet starten, dus ook adb-commando's
  losgekoppeld starten met een sentinel. Bewijs dat de installatie aankwam is lastUpdateTime uit dumpsys package,
  niet versionName: die staat sinds 0.3-beta.19 stil (ronde 2026-11-29).
- Een MCP-call naar de pc mag niet langer dan ongeveer twee minuten duren: rond 140s knipt de verbinding af en raakt de output van die call verloren (het commando zelf loopt op de pc wel door). Lang wachten of pollen dus opsplitsen in stukken van ongeveer 100 seconden (ronde 2026-12-01).
- Een reboot van het toestel kost twee dingen: draadloze adb krijgt een NIEUWE poort (oude entry
  wordt 'offline'; nieuwe poort opzoeken met `adb mdns services` en dan `adb connect <ip>:<poort>`),
  en Android eist daarna strong auth (`deviceLocked=1`, `strongAuthRequired=0x1`). Tot Donald zijn
  pincode geeft staat de app-storage credential-encrypted en start het app-proces niet, dus
  on-device tests van de UI of van de focuspolicy kunnen dan niet (ronde 2026-12-02, 2e).
- Bij twijfel over AOSP-gedrag: de bron lezen in plaats van gokken. De checkorde in
  requestAudioFocus() (canReassignAudioFocus voor de externe policy) was beslissend voor de fix
  van 2026-12-02 en staat in MediaFocusControl.java op android.googlesource.com.
- Na een reboot (en mogelijk na een herinstallatie) kan Androids AccessibilityManagerService de
  service van deze app laten vallen terwijl `settings get secure enabled_accessibility_services` hem
  nog noemt. Controleer dus `dumpsys accessibility | grep -A 3 'Bound services'` op `AppVolMgr` en
  niet de secure setting: zonder binding zijn per-app volume en de mix stil dood, zonder foutmelding.
  Herstellen zonder UI: de setting herschrijven zonder en daarna weer met
  `moe.chensi.volume/moe.chensi.volume.Service` (ronde 2026-12-02, 2e).
- Niet de UI van het toestel overnemen terwijl Donald het zelf gebruikt: `input keyevent` en
  `am start` vechten dan met hem om de voorgrond en de test wordt onbetrouwbaar. Meten via dumpsys
  en logcat kan altijd; iets echt laten afspelen in zijn eigen apps is aan hem (ronde 2026-12-02, 2e).
- Pushen naar `origin`. Eén onderwerp per ronde; een gemiste dag wordt niet ingehaald.

## Logboek

Nieuwste bovenaan, één regel per ronde.

- 2026-12-03 - Geen code aangeraakt: Donald gevraagd wat hij vandaag verbeterd wilde hebben, geen antwoord tijdens de ronde. Tree schoon en in sync met origin/main op f870156, geen stashes, niets halfafs; de branch mix-all-audio (e43d899) staat nog los maar is al gemerged. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 13s, 10 tests 0 failures (9x MixAllFocusPolicyTest + ExampleUnitTest), sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Toestel deze ronde niet aangeraakt. Open punten onveranderd: de echte mixtest met twee apps tegelijk (muziek starten, tweede app geluid laten maken, kijken of de muziek doorspeelt) kan alleen Donald doen, en het paneel-prototype van 28-11 (relatief slepen, fijnmodus, landscape bovenin) zit nog niet in de app.
- 2026-12-02 (3e ronde) - Geen code aangeraakt: Donald gevraagd wat hij vandaag verbeterd wilde hebben, geen antwoord tijdens de ronde. Derde firing van dezelfde dag; tree schoon en in sync met origin/main op 7574ecd, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 17s, 10 tests 0 failures (9x MixAllFocusPolicyTest + ExampleUnitTest), sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Toestel deze ronde niet aangeraakt. Open punt blijft de echte mixtest met twee apps tegelijk, die alleen Donald kan doen (muziek starten, tweede app geluid laten maken, kijken of de muziek doorspeelt); ook het paneel-prototype van 28-11 (relatief slepen, fijnmodus, landscape bovenin) zit nog niet in de app.
- 2026-12-02 (2e ronde) — Donald meldde "werkt voor geen meter" met de telefoon aan de pc; oorzaak gevonden en gefixt (`7770d90`). De mix-feature van vanmorgen had een Telecom-`LOCK` laten staan bovenop MediaFocusControls eigen focusstack: de policy registreerde tijdens het gesprek van 10:15, waardoor Telecoms abandon naar de policy ging en de entry nooit werd opgeruimd. Gevolg veel groter dan de app: `canReassignAudioFocus()` blijft dan false, dus elke `requestAudioFocus()` zonder `AUDIOFOCUS_FLAG_DELAY_OK` krijgt FAILED en iedere nette speler (YouTube, Instagram, Chrome, Spotify) weigert te spelen - zijn hele telefoon-audio lag plat. Bewijs uit `dumpsys audio`: telecom-LOCK bovenaan met mode NORMAL en mode owner None, en `No external focus policy` (de app weigerde te registreren en bleef elke 60s falen). In AOSP master nagelezen dat `canReassignAudioFocus()` VOOR de externe-policy-call komt, dus registreren kan een vastzittend slot niet maskeren; alleen een reboot (of een gesprek dat eindigt zonder policy) ruimt het op - dat eerst geprobeerde idee is dus dood. Fix: `FocusLock` (None/Call/Stale/Unknown) onderscheidt een echt gesprek van een achtergebleven slot, nieuwe status `FocusStuck` met tekst in en+nl die zegt de telefoon te herstarten in plaats van stil blijven herproberen; en de focusstack wordt direct NA `registerAudioPolicy` nog eens gelezen om de check-dan-registreer-race te dichten (bij een slot meteen terugtrekken, zodat de abandon van dat gesprek op Androids eigen pad blijft). Unknown is conservatief voor registratie en wordt erna juist genegeerd, anders zou een onleesbare dumpsys een register/unregister-lus geven. Parsing afgesplitst als pure `parseFocusLock()` met 9 unit-tests gebouwd uit echte `dumpsys audio`-output van dit toestel, inclusief de vastzittende entry - de eerste echte tests in dit project. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 1m9s, 10 tests 0 failures, sentinel exit=0. APK geinstalleerd 11:33:25, toestel herstart: focusstack daarna leeg en audio weer gezond. Daarna ontgrendelde Donald alsnog, en is de policy op het toestel geverifieerd Active: `has focus policy:true`, `External focus policy: IAudioPolicyCallback$Stub$Proxy@...`, `registerAudioPolicy u/pid:2000/... isFocusPolicy:true` en in de log `Focus policy active`. De nieuwe na-registratie-check trok zich terecht NIET terug, want de focusstack was leeg. Tweede oorzaak gevonden die los staat van de policy: na de reboot stond `moe.chensi.volume/moe.chensi.volume.Service` nog wel in `settings secure enabled_accessibility_services`, maar AccessibilityManagerService had hem uit zijn eigen Enabled/Bound set laten vallen - alleen Baxa was bound. Zonder die binding wordt `mixAllPolicy.setEnabled()` nooit aangeroepen en zijn zowel per-app volume als de mix stil dood, zonder enige foutmelding. Vlak voor de reboot was hij nog wel bound (dus `adb install -r` alleen deed het niet); reboot en herinstallatie zijn hier niet los van elkaar getest. Opgelost door de secure setting te herschrijven (component eruit, dan weer erin), waarna hij meteen bindt; eindwaarde gelijk aan de oorspronkelijke. NIET getest: de echte mixtest met twee apps tegelijk. Alle media-sessies stonden op `NONE`, `cmd media_session dispatch` kent geen `--session`, en VLC met een gepushte testtoon kwam niet op de voorgrond omdat Donald de telefoon zelf in handen had (screensaver, Instellingen, Sleep as Android). Verder zijn UI overnemen zou meer kapotmaken dan opleveren, dus die ene test blijft aan hem: muziek starten, dan een tweede app geluid laten maken, en kijken of de muziek doorspeelt.
- 2026-12-02 - Op Donalds verzoek "alles tegelijk afspelen" gebouwd (branch mix-all-audio, gemerged): AudioPolicy als externe focuspolicy via Shizuku. Op toestel (Pixel 11 Pro XL, Android 17): registratie lukt na fix voor AttributionSource (moet Shizuku-uid 2000 dragen), YouTube bleef doorspelen toen een tweede app focus vroeg. Misstap: policy registreerde tijdens een lopend gesprek, waardoor een Telecom-LOCK op de focusstack bleef staan en focusaanvragen falen tot een herstart of volgend gesprek; nu gecheckt via audio mode + dumpsys. Code is in de cloud geschreven en als base64-patch met git am op de pc gezet (pushen vanuit de cloudsessie mag niet). Echte mixtest met muziek + video nog niet gedaan door die lock.

- 2026-12-01 — Geen code aangeraakt: Donald gevraagd wat hij vandaag verbeterd wilde hebben, geen antwoord tijdens de ronde (tweede stille ronde sinds zijn laatste antwoord op 29-11). Tree schoon en in sync met origin/main op f9322e0, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 16s, sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Wel een misstap: een MCP-call met Start-Sleep 170 liep in de time-out (de verbinding knipt rond 140s af) en de output van die call ging verloren; huisregel daarover aangescherpt. Laatste echte codewerk blijft 28-11 (muziek doorspelen met headset tijdens een gesprek); open punt blijft het paneel-prototype (relatief slepen, fijnmodus, landscape bovenin), dat nog niet in de app zit. Voorstel blijft deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-30 — Geen code aangeraakt: Donald gevraagd wat hij vandaag verbeterd wilde hebben, geen antwoord tijdens de ronde (laatste keer dat hij wel antwoordde was 29-11, met het verzoek de APK op zijn toestel te zetten). Tree schoon en in sync met origin/main op 36dbdbc, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 14s, sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Laatste echte codewerk blijft 28-11 (muziek doorspelen met headset tijdens een gesprek); open punt blijft het paneel-prototype (relatief slepen, fijnmodus, landscape bovenin), dat nog niet in de app zit. Voorstel blijft deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-29 — Donald vroeg halverwege de ronde de nieuwste versie op zijn telefoon te zetten; app-debug.apk (van commit 8667500, de laatste die app/ raakte) geinstalleerd op zijn Pixel 11 Pro XL via adb install -r: Success, lastUpdateTime 18:18, gestart zonder crash (MainActivity displayed +238ms, geen FATAL in logcat). Zijn toestel liep nog op de build van 08-11, dus het One UI-compactpaneel (15-11) en de headset-tijdens-gesprek-instelling (28-11) staan nu pas op het toestel. versionName bleef 0.3-beta.19 (versionCode 23): die wordt niet gebumpt, dus aan de versie is niet te zien dat het nieuw is. Geen app-code gewijzigd deze ronde. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 16s, sentinel exit=0. Twee vallen als huisregel vastgelegd: [IO.File] volgt Set-Location niet, en adb laat de MCP-call vastlopen. Open punt blijft het paneel-prototype (relatief slepen, fijnmodus, landscape bovenin), dat nog niet in de app zit.
- 2026-11-28 (2e ronde) — Tweede firing van dezelfde dag; geen code aangeraakt. Tree schoon en in sync met origin/main op 8667500, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 12s, sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Donald gevraagd wat hij wil verbeteren en of het paneel-prototype ingebouwd moet worden; geen antwoord tijdens de ronde. Open punt blijft dat prototype (relatief slepen, fijnmodus, landscape bovenin), dat nog niet in de app zit.
- 2026-11-28 — Op Donalds verzoek: muziek blijft doorspelen bij een gesprek als hij een koptelefoon/headset op heeft (call-route of verbonden headset met mic; JBL-achtige A2DP-speaker pauzeert nog wel), nieuwe instelling standaard aan (`CallMediaPauser.usingHeadset`). Ook een interactief prototype voor een nieuw volumepaneel gemaakt (relatief slepen, fijnmodus, landscape bovenin), nog niet in de app gebouwd. Gedrag tijdens echte gesprekken niet op toestel getest.
- 2026-11-27 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (veertiende ronde op rij). Tree schoon en in sync met origin/main op 94c2982, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 13s, sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Laatste echte codewerk blijft 15-11; veertien stille rondes op rij — voorstel blijft deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-26 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (dertiende ronde op rij). Tree schoon en in sync met origin/main op 66f7f90, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 14s, sentinel exit=0 via de .ps1-route uit de huisregels; script, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Laatste echte codewerk blijft 15-11; dertien stille rondes op rij — voorstel blijft deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-25 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (twaalfde ronde op rij). Tree schoon en in sync met origin/main op 9ec9159, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 12s, sentinel exit=0 via de .ps1-route uit de huisregels; buildscript, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Laatste echte codewerk blijft 15-11; twaalf stille rondes op rij — voorstel blijft deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-24 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (elfde ronde op rij). Tree schoon en in sync met origin/main op 0d3ad7d, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 16s, sentinel exit=0 via de .ps1-route uit de huisregels; buildscript, log en sentinel stonden in de TEMP-map, dus de tree bleef schoon. Laatste echte codewerk blijft 15-11; opnieuw voorgesteld deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-23 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (tiende ronde op rij). Tree schoon en in sync met origin/main op 3b452cd, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 13s, sentinel exit=0 via de .ps1-route uit de huisregels. Wel een misstap: het sentinel-mapje .build-sentinel stond in de repo en is niet ge-ignoreerd, dus de tree was tijdelijk vuil; na de build verwijderd en huisregel toegevoegd om zulke scratch-bestanden buiten de repo te zetten. Laatste echte codewerk blijft 15-11; opnieuw voorgesteld deze dagelijkse ronde te pauzeren tot Donald zelf iets vraagt.
- 2026-11-22 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (negende ronde op rij). Tree schoon en in sync met origin/main, geen stashes, niets halfafs. Baseline groen: assembleDebug en test BUILD SUCCESSFUL in 16s, en de sentinel klopte dit keer (exit=0) doordat het buildscript eerst naar een .ps1-bestand gaat in plaats van als argumentstring aan Start-Process; huisregel daarover toegevoegd. Opnieuw gevraagd of hij deze dagelijkse ronde wil pauzeren tot hij zelf iets vraagt; zonder zijn antwoord blijft de taak staan.
- 2026-11-21 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (achtste ronde op rij). Tree schoon en in sync met origin/main, geen stashes, niets halfafs. Baseline gecontroleerd: assembleDebug en test groen (BUILD SUCCESSFUL in 15s). Let op: de exit-code-sentinel bleef leeg doordat LASTEXITCODE in de Start-Process-argumentstring werd ge-escaped en dus niet expandeerde; het buildlog is hier het bewijs, niet de sentinel. Ook gevraagd of hij deze dagelijkse ronde wil pauzeren tot hij zelf weer iets vraagt; zonder zijn antwoord blijft de taak staan.
- 2026-11-20 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (zevende ronde op rij). Tree schoon en in sync met origin/main, niets halfafs, geen stashes. Baseline gecontroleerd: assembleDebug en test groen (BUILD SUCCESSFUL in 12s, exit 0). Zeven stille rondes op rij en het laatste echte codewerk is van 15-11: deze dagelijkse ronde pauzeren tot Donald zelf weer iets vraagt lijkt nu verstandiger dan doorgaan.
- 2026-11-19 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (zesde ronde op rij). Tree schoon en in sync met origin/main, niets halfafs, geen stashes. Baseline gecontroleerd: assembleDebug en test groen (BUILD SUCCESSFUL in 14s, exit 0). Zes stille rondes op rij — pauzeren van deze dagelijkse ronde blijft een reële optie.
- 2026-11-18 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (vijfde ronde op rij). Tree schoon en in sync met origin/main, niets halfafs, geen stashes. Baseline gecontroleerd: assembleDebug en test groen (BUILD SUCCESSFUL in 12s). Ter overweging: vijf stille rondes op rij — deze dagelijkse ronde pauzeren is ook een optie.
- 2026-11-17 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (vierde ronde op rij). Tree schoon en in sync met origin/main, niets halfafs. Baseline gecontroleerd: assembleDebug en test groen (BUILD SUCCESSFUL).
- 2026-11-16 — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde (derde ronde op rij). Tree schoon en in sync met origin/main, niets halfafs. Baseline wel gecontroleerd: assembleDebug en test groen (BUILD SUCCESSFUL).
- 2026-11-15 (2e ronde) — Geen code aangeraakt: Donald gevraagd wat hij verbeterd wilde hebben, geen antwoord tijdens de ronde. Wel veilig opgeruimd: ongedateerde duplicaatregel onderaan dit logboek weg (`5d1a97d`), en de regel die daarbij per ongeluk ook uit `Waar de app nu staat` verdween teruggezet (`429f9a7`). assembleDebug en test groen op deze tree.
- 2026-11-15 — Compact paneel gelijkgetrokken met One UI (`0713c99`): brede trackslider met het icoon in de onderkant (geen bolletje meer), paneel opent ingeklapt met een slider plus chevron, ringslider volgt de tril-/stilstand en is aan meldingen gelinkt, uitvoerkiezer en tandwiel naar de kop. assembleDebug en test groen; uiterlijk en belgedrag niet op een toestel getest.
- 2026-11-14 — PLAN.md aangelegd (bestond nog niet). Tree schoon, in sync met origin/main, niets halfafs. Donald gevraagd wat hij vandaag verbeterd wil hebben; geen antwoord tijdens de ronde, dus niets gebouwd.
- 2026-11-08 — `bc8b214` Media pauzeren tijdens gesprekken en pauze houden daarna.
- 2026-11-06 — `e60a5c9` Samsung-achtig geluidspaneel: sound/vibrate/silent, DND, ring/notificatie/media.
