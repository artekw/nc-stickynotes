# Karteczki

**Polski** | [English](README.en.md)

Notatnik na Androida w stylu Google Keep, który synchronizuje się z Twoim Nextcloud. Każda notatka to zwykły plik Markdown, więc otworzysz ją też w przeglądarce i w innych programach.

<p>
  <img src="docs/lista.png" width="24%" alt="Lista notatek jako kolorowe karty">
  <img src="docs/zdjecia.png" width="24%" alt="Notatka ze zdjęciami, przypomnieniem i listą zadań">
  <img src="docs/pasek-lista.png" width="24%" alt="Edytor z paskiem formatowania">
  <img src="docs/ciemny.png" width="24%" alt="Ciemny motyw i kolory notatek">
</p>

## Funkcje

- **Notatki i listy zadań** z kolorami, wzorami tła, kilkoma etykietami naraz, przypinaniem, archiwum i wyszukiwaniem
- **Wygodne listy zadań**: przeciąganie pozycji razem z podpunktami, odhaczone na dole, usuwanie odhaczonych jednym ruchem
- **Zaznaczanie wielu notatek** przytrzymaniem karty i **sortowanie** według daty edycji lub tytułu
- **Formatowanie Markdown na żywo**: znaczniki widać tylko w linii, którą piszesz
- **Pasek formatowania** z cofaniem i ponawianiem zmian
- **Dyktowanie**: nagranie zamienia się w tekst w telefonie, a po słowach „zrób listę” w listę do odhaczania
- **Zdjęcia** z aparatu, galerii i przez „Udostępnij”
- **Przypomnienia** jednorazowe, codzienne, tygodniowe, miesięczne i roczne
- **Widżety**: „Notatki” (wszystkie, przypięte albo jedna etykieta) i „Notatka”, w której odhaczasz listę na ekranie głównym
- **Import z Joplin** z pliku JEX, razem ze zdjęciami
- **Praca offline**: zmiany wysyłają się, gdy wróci sieć
- **Jasny i ciemny motyw**, zgodnie z ustawieniem telefonu albo wybrany w ustawieniach
- **Po polsku i po angielsku**, zgodnie z językiem telefonu (po angielsku aplikacja nazywa się StickyNotes); od Androida 13 język tej aplikacji wybierzesz też w ustawieniach systemu

<p>
  <img src="docs/widget-notatki.png" width="38%" alt="Widżet Notatki">
  <img src="docs/widget-notatka.png" width="30%" alt="Widżet Notatka z listą">
</p>

## Na Linuksie

<img src="docs/linux.png" width="70%" alt="Karteczki w Cinnamon: lista notatek i menu ikony w zasobniku">

Ten sam program działa na komputerze: te same notatki, etykiety, przypomnienia i zdjęcia. Bez dyktowania i widżetów.

- **Zasobnik:** zamknięcie okna chowa Karteczki do ikony w zasobniku. Kliknięcie ją otwiera, a w menu są nowa notatka, nowa lista, synchronizacja i **Zakończ**.
- **Przypomnienia** pokazują się, gdy program działa. Aby startował z komputerem, dodaj do programów startowych `/opt/karteczki/bin/Karteczki --tray`.
- **Klawisze:** Ctrl+N to nowa notatka, Esc wraca do listy. Prawy przycisk myszy zaznacza kartę.
- **Instalacja (Fedora):** `sudo dnf install ./karteczki-1.9.2-1.x86_64.rpm`
- **Dane** leżą w `~/.local/share/karteczki`, razem z hasłem aplikacji w pliku dostępnym tylko dla Ciebie.

## Na Windows

Ten sam program co na Linuksie, z ikoną w zasobniku. Potrzebuje 64-bitowego Windows 10 lub 11.

- **Instalacja:** uruchom `karteczki-1.9.2-setup.exe`. Nie potrzebuje praw administratora, a start razem z Windows zaznaczasz w instalatorze. Plik nie jest podpisany, więc SmartScreen może ostrzec: wybierz **Więcej informacji** i **Uruchom mimo to**.
- **Przypomnienia** pokazują się jako powiadomienia Windows, gdy program działa.
- **Dane** leżą w `%LOCALAPPDATA%\karteczki`, razem z hasłem aplikacji, i zostają po odinstalowaniu. Aby usunąć też je, najpierw wyloguj się w programie, a potem usuń ten folder.

## Wymagania

- Android 9 lub nowszy
- Nextcloud z włączoną aplikacją [Notes](https://apps.nextcloud.com/apps/notes) 4.1 lub nowszą (zdjęcia wymagają 4.12.3), dostępny przez HTTPS

## Pierwsze kroki

1. Zainstaluj i włącz Notes w Nextcloud.
2. Pobierz APK z [najnowszego wydania](https://github.com/artekw/nc-stickynotes/releases/latest) i zainstaluj go na telefonie.
3. W aplikacji podaj adres serwera i zaloguj się w przeglądarce. Karteczki dostają osobne hasło aplikacji, które w każdej chwili unieważnisz w ustawieniach Nextcloud.

Komunikat „Nie znaleziono API” oznacza zwykle, że aplikacja Notes nie jest zainstalowana lub włączona.

## Jak notatki wyglądają w Nextcloud

| W Karteczkach | W Nextcloud |
|---|---|
| tytuł | nazwa pliku; gdy nie da się jej zapisać dokładnie (np. `?`) albo jest taka sama jak pierwsza linia, także komentarz `<!-- title:Co dalej? -->` na końcu pliku |
| pierwsza etykieta | podfolder / kategoria |
| kolejne etykiety | komentarz `<!-- labels:Praca\|Pilne -->` na końcu pliku |
| przypięcie | ulubiona |
| archiwum | folder `Archiwum/`, w każdym języku |
| kolor lub wzór tła | komentarz `<!-- color:red -->` na końcu pliku |
| przypomnienie | komentarz `<!-- reminder:2026-11-10T18:00 weekly -->` na końcu pliku |
| zdjęcia | pliki w `.attachments.<id>/`, w notatce `![](…)` |
| lista zadań | `- [ ]` / `- [x]` |
| usunięcie | kosz Nextcloud |

- **Etykiety:** dodanie kolejnej nie przenosi pliku. Gdy usuniesz pierwszą, plik trafia do folderu następnej. Karteczki 1.7 i starsze pokazują komentarz z kolejnymi etykietami jako tekst.
- **Konflikty:** gdy ta sama notatka zmieni się w dwóch miejscach naraz, zostają obie wersje, a lokalna dostaje dopisek „(konflikt)”.
- **Blokady:** notatka otwarta w edytorze Nextcloud w przeglądarce bywa zablokowana, czasem także po zamknięciu karty. Zmiana czeka wtedy w telefonie. Jeśli nikt już nie edytuje notatki w przeglądarce, stuknij **Odblokuj** w komunikacie nad listą.
- **Zdjęcia** są zmniejszane do 2048 px i tracą dane EXIF, także położenie. Usunięcie zdjęcia z notatki nie kasuje pliku w Nextcloud; znika on razem z notatką.

## Dyktowanie

Stuknij mikrofon w notatce i mów. Tekst trafia na koniec notatki, a nagranie jest potem usuwane. Jeśli zamiana na tekst się nie uda, nagranie zostaje i możesz spróbować ponownie.

- **Lista:** zacznij od „zrób listę” i podaj produkty. „Zrób listę zakupów” i „zrób listę zadań” wpisują też tytuł, jeśli jest pusty. Gdy nazwa się rozpadnie (np. „ser feta”), mów między produktami „przecinek”. Gdy notatka kończy się listą, nowe pozycje dopiszą się do niej.
- **Język:** taki sam jak język aplikacji.
- **Wymagania:** Android 12 lub nowszy i telefon obsługiwany przez [ML Kit](https://developers.google.com/ml-kit/genai/speech-recognition/android). Za pierwszym razem może pobrać się model mowy.
- **Prywatność:** nagranie i tekst są przetwarzane w telefonie i nie trafiają do Google. Biblioteka ML Kit wysyła do Google [dane o swoim działaniu i użyciu](https://developers.google.com/ml-kit/terms).

## Import z Joplin

Wyeksportuj notatki z Joplina do pliku JEX, a potem wybierz w Karteczkach **Ustawienia → Importuj z Joplin**.

| W Joplinie | W Karteczkach |
|---|---|
| notatnik (także zagnieżdżony) | etykieta, np. `Dom/Kuchnia` |
| tytuł | tytuł; pierwsza linia, która go powtarza, znika z treści |
| tagi | `#tag` na końcu notatki |
| zadanie | pole wyboru z tytułem zadania |
| termin zadania | przypomnienie |
| obrazy | zdjęcia (do 2048 px, JPEG) |
| inne załączniki | sama nazwa w tekście |

Ponowny import na tym samym telefonie pomija notatki, które już są. Notatki zaszyfrowane i zablokowane są pomijane.

## Budowanie

Potrzebne są JDK 21 i Android SDK (zmienna `ANDROID_HOME`), albo po prostu Android Studio.

```sh
./gradlew assembleRelease
```

APK trafia do `app/build/outputs/apk/release/`. Podpisuje go lokalny klucz debug, więc przed publikacją podstaw własny. Aktualizacja zainstaluje się na starszej wersji tylko wtedy, gdy obie mają ten sam podpis.

Paczka dla Linuksa (potrzebny jest też `rpmbuild`) trafia do `desktop/build/compose/binaries/main/rpm/`:

```sh
./gradlew :desktop:packageRpm
```

Moduł `desktop` kompiluje te same pliki z `app/src/main/java`. Różnice między systemami są w `Platform.kt` (Android), `Linux.kt` i `Windows.kt`.

Instalator dla Windows powstaje na Linuksie: `desktop/windows/build.sh KATALOG_JDK_DLA_WINDOWS`. Czego potrzebuje, jest opisane na początku skryptu.

## Testy

```sh
./gradlew testDebugUnitTest :desktop:test
```

Działają bez emulatora, na atrapie API. Aby scenariusze synchronizacji przeszły też na prawdziwym serwerze, ustaw `NC_URL`, `NC_USER` i `NC_PASSWORD`.

> **Uwaga:** użyj konta testowego. Testy usuwają z niego wszystkie notatki.

## Licencja

[MIT](LICENSE). Czcionki DM Sans i Playfair Display (OFL) oraz ikony Lucide (ISC) mają licencje w `app/src/main/assets/licenses`.

---

Program powstał przy wsparciu AI.
