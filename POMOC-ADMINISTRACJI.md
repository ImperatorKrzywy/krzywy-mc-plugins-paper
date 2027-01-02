# Armia Krzywego · pomoc administracji

W grze wpisz `/serverhelp admin`. Pomoc pokazuje polecenia zgodnie z uprawnieniami.

| Polecenie | Zastosowanie | Uprawnienie |
|---|---|---|
| `/event start <scenariusz\|random>` | Start gotowego zrzutu. Domyślne scenariusze to `mikolajki`, `zaopatrzenie`, `goraczka-zlota` i `blysk`. | `krzywyevents.admin` |
| `/event start drops duration:30m interval:5m area:spawn` | Własny zrzut. Opcjonalnie `lup:<pula>`, `prezent:usun\|zostaw\|10m` i na końcu `nazwa:<tekst>`. | `krzywyevents.admin` |
| `/event status`, `/event stop` | Sprawdź lub zakończ aktywny zrzut. | `krzywyevents.admin` |
| `/coins add\|take\|set <gracz> <ilosc>` | Zmień saldo. Można wskazać nick lub UUID. | `krzywycoins.admin` |
| `/coins reward <gracz> <ilosc> <id>` | Wypłać nagrodę jednokrotnie dla pary gracz i ID. | `krzywycoins.admin` |
| `/lootbox give <gracz> <typ> [ilosc]` | Wydaj skrzynki do schowka gracza online. | `krzywylootboxes.give` |
| `/krzywyitems give <gracz> <id> [ilosc]` | Wydaj specjalny przedmiot. | `krzywyitems.give` |

Typy lootboxów z domyślnej konfiguracji to `podstawowa`, `lepsza`, `epicka`,
`legendarna` i `oktawowa`. ID specjalnych przedmiotów to `holy_water`,
`holy_water_random`, `kremowka` i `grzegorz_florida`.

Ceny ustawia się w sekcji `sklep` pliku `plugins/KrzywyCoins/config.yml`.
Zapis ofert, przesyłek i schowków jest w `plugins/KrzywyCoins/monety.yml`.
Stare fizyczne lootboxy można dalej stawiać, otwierać komendą albo przenosić
do wirtualnego schowka przez `/lootbox store`.


## Sylwester i Nowy Rok

- `/event start zegar` otwiera dwuminutowe zapisy do głównego Wyścigu Zegara. Wymaga
  co najmniej dwóch graczy. Po zapisach Miedź i Szron jednocześnie startują na
  dwóch równoległych trasach. Każda ma trzy sektory po cztery lampy. Pierwsza
  drużyna, która uruchomi komplet, wygrywa. Limit rundy to 14 minut. Po limicie
  wygrywa drużyna z większą liczbą zapalonych lamp, a przy równej liczbie jest remis.
- `/event stop zegar` przerywa wyścig i odsyła uczestników.
- `/event start sylwester` uruchamia osobno półgodzinny mini-event Ostatni Zrzut
  Roku. Zrzuty przy spawnie pojawiają się co pięć minut, a po 20 minutach
  następuje fala finałowa. Skrzynie są dostępne przez 12 minut od zrzutu.

## Quiz i nakrycia głowy

- `/event quiz start [kategoria] [rundy]` otwiera minutę zapisów. Bez dodatkowych argumentów pytania są mieszane, a quiz ma trzy rundy. Przy jednej kategorii z niewielką pulą wybierz jedną lub dwie rundy.
- `/event quiz add <kategoria> <easy|hard> <true|false> <treść>` zapisuje pytanie w grze lub z konsoli. Możesz podać nazwę nowej kategorii. Przykład: `/event quiz add minecraft easy false Złoty kilof wydobędzie diament z rudy diamentu.`
- Krótszy zapis to `/event quiz add false <treść>`. Pytanie trafi do kategorii ogólnej jako łatwe.
- `/event quiz questions [strona]` pokazuje numery i odpowiedzi. `/event quiz set <numer> <true|false> [treść]` edytuje pytanie. `/event quiz remove <numer>` je usuwa.
- `/event quiz stop` kończy sesję i przywraca graczy na miejsca sprzed wejścia.
- `/krzywyitems hat <gracz> <random|mitra|kocie_uszka|weeb_blysk|weeb_spirale>` wydaje nakrycie graczowi online. `mitra` losuje jeden z trzech kolorów. Modele znajdują się w paczce `KrzywyMC-Tekstury-1.2.1.zip`.

### Nakrycia i źródło wyglądu

W `plugins/KrzywyItems/config.yml` sekcja `models` przyjmuje identyfikatory
`namespace:model` z dowolnej wgranej paczki. Puste pole pozostawia domyślny model.
Model noszonego nakrycia aktualizuje się po założeniu. Przedmioty użytkowe
otrzymują nowy model przy kolejnym wydaniu, zakupie lub losowaniu.
Plik ZIP paczki możesz serwować z innego adresu. W `server.properties`
uzupełnij odpowiednio `resource-pack` oraz `resource-pack-sha1`.

`headwear.dynamic-light` steruje oświetleniem otoczenia przez Weeb okulary #1.
Wersja paczki 1.2.1 zawiera rozjaśnione soczewki. Weeb okulary #2 podbijają
łup z rud. Ich poziom dodaje się do Fortuny kilofa, a Jedwabny Dotyk działa normalnie. Siła efektu zmienia się
między II a IV co 6000 ticków świata.

Po ukończonym quizie każdy gracz na pierwszym miejscu losuje nakrycie niezależnie.
Wylosowanie tego samego modelu przez kilku graczy jest możliwe.

## Polowanie noworoczne

Terminy, promień zrzutów i odstęp między falami są w `new-year-hunt` w konfiguracji
KrzywyEvents. Zrzut odbywa się w pobliżu spawnu, gdy obie drużyny mają zapisanych graczy,
ktoś jest online i są dwa wolne miejsca w załadowanych chunkach poza działkami.
Dane składu, punktów i odbiorów zapisują się w `polowanie-2026-27.yml`.
Zegar działa po restarcie i nie nadrabia fal pominiętych w czasie postoju.


## Punkty plecaka i schowka

Postaw beczkę na spawnie, spójrz na nią i wpisz `/plecak set`. Dla schowka
postaw skrzynię Endu i użyj `/schowek set`. Podpisz oba punkty tabliczkami.
Polecenia `/plecak remove` i `/schowek remove` odłączają punkty obsługi.

## Punkt Giełdy XP

Postaw stół do zaklinania, spójrz na niego i wpisz `/shop xp set`.
Polecenie `/shop xp remove` odłącza punkt.

## Szturm Hordy

Użyj `/event horde open <normal|hard|nightmare>`, a po zapisach
`/event horde start`. `/event horde stop` kończy Szturm i rozlicza wynik.
Areny powstają na żądanie w świecie eventowym. Rozgrywka wymaga trudności świata
innej niż Peaceful. Parametr `horde.caritas-percent` określa szansę na Dźidę za
ukończenie Koszmaru. Domyślna wartość to 8%. Na potrzeby testu wydaj
`/krzywyitems give <gracz> dzida_caritas` lub
`/krzywyitems give <gracz> pastylka_oddechu`.
