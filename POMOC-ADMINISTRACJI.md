# Armia Krzywego · pomoc administracji

W grze wpisz `/serwerpomoc admin`. Pomoc pokazuje polecenia zgodnie z uprawnieniami.

| Polecenie | Zastosowanie | Uprawnienie |
|---|---|---|
| `/event start <scenariusz\|losowy>` | Start gotowego zrzutu. Domyślne scenariusze to `mikolajki`, `zaopatrzenie`, `goraczka-zlota` i `blysk`. | `krzywyevents.admin` |
| `/event start zrzuty czas:30m co:5m obszar:spawn` | Własny zrzut. Opcjonalnie `lup:<pula>`, `prezent:usun\|zostaw\|10m` i na końcu `nazwa:<tekst>`. | `krzywyevents.admin` |
| `/event status`, `/event stop` | Sprawdź lub zakończ aktywny zrzut. | `krzywyevents.admin` |
| `/monety daj\|zabierz\|ustaw <gracz> <ilosc>` | Zmień saldo. Można wskazać nick lub UUID. | `krzywycoins.admin` |
| `/monety nagroda <gracz> <ilosc> <id>` | Wypłać nagrodę jednokrotnie dla pary gracz i ID. | `krzywycoins.admin` |
| `/lootbox daj <gracz> <typ> [ilosc]` | Wydaj skrzynki do schowka gracza online. | `krzywylootboxes.give` |
| `/krzywyitems give <gracz> <id> [ilosc]` | Wydaj specjalny przedmiot. | `krzywyitems.give` |

Typy lootboxów z domyślnej konfiguracji to `podstawowa`, `lepsza`, `epicka`,
`legendarna` i `oktawowa`. ID specjalnych przedmiotów to `holy_water`,
`holy_water_random`, `kremowka` i `grzegorz_florida`.

Ceny ustawia się w sekcji `sklep` pliku `plugins/KrzywyCoins/config.yml`.
Zapis ofert, przesyłek i schowków jest w `plugins/KrzywyCoins/monety.yml`.
Stare fizyczne lootboxy można dalej stawiać, otwierać komendą albo przenosić
do wirtualnego schowka przez `/lootbox schowaj`.
