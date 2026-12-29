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
