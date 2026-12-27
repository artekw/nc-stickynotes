# Karteczki

Notatnik na Androida w stylu Google Keep, który synchronizuje się z Nextcloud. Działa offline, bez własnego serwera: wystarczy oficjalna aplikacja [Notes](https://apps.nextcloud.com/apps/notes) (4.1+) zainstalowana w Nextcloud.

Każda notatka to plik Markdown (`.md`) w folderze Notes, więc można ją edytować też w przeglądarce i innych klientach.

| W Karteczkach | W Nextcloud |
|---|---|
| etykieta (jedna na notatkę) | podfolder / kategoria |
| przypięcie | ulubiona |
| archiwum | folder `Archiwum/` |
| kolor lub wzór tła | komentarz `<!-- color:red -->` na końcu pliku |
| lista zadań | `- [ ]` / `- [x]` |
| usunięcie | kosz Nextcloud |

Gdy ta sama notatka zmieni się w dwóch miejscach naraz, zostają obie wersje, a lokalna dostaje dopisek „(konflikt)”.

Wygląd wzorowany na [Anchor](https://github.com/zhfahim/anchor) (kod własny). Czcionki DM Sans i Playfair Display (OFL), ikony Lucide (ISC); licencje w `app/src/main/assets/licenses`.

## Budowanie

Android Studio albo `./gradlew assembleRelease` (JDK 21, `ANDROID_HOME`). APK trafia do `app/build/outputs/apk/release/`; podpisuje go lokalny klucz debug, więc przed publikacją podstaw własny.

## Testy

`./gradlew testDebugUnitTest` — bez emulatora, na atrapie API. Aby te same scenariusze przeszły na prawdziwym serwerze, ustaw `NC_URL`, `NC_USER`, `NC_PASSWORD`. **Użyj konta testowego: testy usuwają z niego wszystkie notatki.**
