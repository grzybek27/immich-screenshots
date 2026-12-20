# Immich Screenshots

Mod kliencki do Minecrafta 1.7.10 (Forge, GT New Horizons). Każdy nowy screenshot wysyła w tle do albumu na Twoim serwerze Immich. Plik na dysku zostaje.

## Instalacja

1. Skopiuj `build/libs/immichscreenshots-1.1.1.jar` do folderu `mods` instancji. Serwer gry nie potrzebuje tego moda.
2. Wybierz sposób logowania: klucz API (poniżej) albo [link do albumu](#link-do-albumu-dla-znajomych).
3. W Immich utwórz klucz API (Ustawienia konta > Klucze API) z uprawnieniami: `asset.upload`, `album.read`, `album.create`, `albumAsset.create`.
4. W grze wpisz `/immich`, podaj adres serwera i klucz, kliknij **Test połączenia**, a potem **Zapisz**.

Album (domyślnie `Minecraft`) powstanie sam przy pierwszym screenshocie.

## Link do albumu, dla znajomych

Znajomi nie potrzebują konta ani klucza API.

1. Właściciel albumu udostępnia go w Immich linkiem, włącza w nim możliwość dodawania zdjęć i nie ustawia hasła.
2. Znajomy instaluje moda, wpisuje `/immich`, wkleja cały link w pole adresu i klika **Zapisz**.

- Zdjęcia należą do właściciela linku i zajmują jego miejsce.
- Kto ma link, ten może dodawać zdjęcia i oglądać album, także opisy ze współrzędnymi i adresem serwera. Opis można wyłączyć.
- `/immich import` wysyła przez link wszystkie stare screenshoty za każdym razem. Duplikaty nie powstaną, ale potrwa to dłużej, a zdjęcia z kosza właściciela nie są pomijane.

## Komendy

| Komenda | Działanie |
| --- | --- |
| `/immich` | otwiera ustawienia |
| `/immich import` | wysyła stare screenshoty, pomijając te, które Immich już ma lub które są w jego koszu |
| `/immich status` | pokazuje liczbę czekających screenshotów |
| `/immich retry` | od razu ponawia wysyłanie |

## Warto wiedzieć

- Gdy serwer nie działa, screenshoty czekają w kolejce (`immichscreenshots/queue.json`), także po restarcie gry.
- Wysyłany jest każdy plik PNG, który pojawi się w folderze `screenshots`, również wklejony ręcznie.
- Opis zdjęcia zawiera świat albo nazwę i adres serwera, nazwę gracza, wymiar, pozycję i biom. Można go wyłączyć w ustawieniach.
- Klucz API lub link jest zapisany otwartym tekstem w `config/immichscreenshots.cfg`. Usuń ten plik, zanim komuś udostępnisz instancję.
- Jeśli Immich stoi za reverse proxy i pojawia się błąd HTTP 413, zwiększ w proxy limit rozmiaru wysyłanych plików.

## Budowanie

Potrzebny jest JDK 25 i Git:

```
set VERSION=1.1.1
gradlew build
```

Część sieciową testuje `gradlew test`, na udawanym serwerze Immich.

## Licencja

[MIT](LICENSE)
