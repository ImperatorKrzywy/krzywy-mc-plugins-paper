# Eventy na KrzywymMC — założenia implementacyjne

## Cel

Rozbudować istniejący KrzywyEvents o różne typy wydarzeń, zachowując obecną funkcję zrzutów. Wydarzenia mogą działać na głównym świecie albo na osobnych mapach. Nagrody są przyznawane na serwerze głównym.

## Wejście gracza

- KrzywyEvents automatycznie buduje przy spawnie charakterystyczną bramę z płonącego obsydianu, ametystu i animowanych cząsteczek. Stawia ją wyłącznie w pustym, równym miejscu; lokalizację zapamiętuje w konfiguracji.
- Komenda `/event` otwiera ten sam wybór bez konieczności podchodzenia do portalu.
- `/event` dla gracza jest oddzielone od komend administracyjnych. Zarządzanie nadal wymaga uprawnienia `krzywyevents.admin`.
- Brama nie jest portalem Netheru ani Endu: wejście otwiera menu eventów. Jeśli nie znajdzie bezpiecznego miejsca, plugin zostawia świat bez zmian, a gracze nadal mogą użyć `/event`.

## Typy i lokalizacja wydarzeń

Każdy wpis wydarzenia konfiguruje lokalizację, harmonogram, ekwipunek, warunek ukończenia i nagrodę.

- **Stałe** — dostępne cały czas.
- **Okresowe** — dostępne w podanym przedziale dat.
- **O określonej porze** — start i koniec według harmonogramu; opcjonalne okno dołączenia.
- Lokalizacja: główny świat albo osobny świat/mapa.
- Zrzuty skrzynek pozostają typem eventu na głównym świecie.

## Ekwipunek

Reguła wybierana dla każdego wydarzenia:

- **Kopia EQ** — zapisanie oryginalnego ekwipunku, oddzielenie ekwipunku eventowego i odtworzenie oryginału przy wyjściu.
- **Zestaw eventowy** — wyczyszczenie wyposażenia na czas eventu i wydanie zestawu skonfigurowanego dla trybu.
- **Wspólny EQ** — brak izolacji, jeśli event ma odbywać się na głównym świecie.

Odtwarzanie kopii musi działać także po śmierci, wyjściu z serwera, restarcie i ponownym wejściu. Przywracanie oryginalnego EQ ma następować przed wydaniem nagrody, żeby nie nadpisać nagrody ani nie umożliwić wynoszenia rzeczy z areny.

## Mapy

- WorldEdit jest zainstalowany na serwerze.
- Schematy mogą być wklejane do przygotowanego świata; gotowe mapy mogą być ładowane jako osobne światy.
- Każde wydarzenie ma własny punkt wejścia/odrodzenia i ustawienia dostępu.
- Nie zakładamy Multiverse: repozytorium i zrzut pluginów go nie pokazują. Sposób ładowania osobnych światów należy dobrać w implementacji.
- Reset mapy musi być jawnie włączony dla konkretnego wydarzenia; nie wolno resetować mapy, na której gracze są obecni.

## Nagrody

- Nagrody trafiają na główny serwer dopiero po spełnieniu warunku ukończenia.
- Konfiguracja powinna wspierać token KrzywyLootboxes i podstawowe przedmioty.
- Nagrody muszą być przyznawane najwyżej raz za jedno ukończenie danego uruchomienia eventu.
- W przypadku wyjścia gracza przed odbiorem nagroda nie może zniknąć ani zostać wydana wielokrotnie.

## Pierwszy zakres

1. Nie zmieniać działania obecnych zrzutów.
2. Dodać katalog wydarzeń oraz wejście dla graczy przez `/event` i portal.
3. Dodać obsługę osobnej mapy z konfiguracją spawnu i zasad EQ.
4. Dodać mechanizm nagród i warunek ukończenia możliwy do wywołania przez konkretny tryb.
5. Harmonogramy i dodatkowe minigry konfigurować jako kolejne tryby na tym samym szkielecie.

## Rzeczy do ustalenia przed pierwszym eventem na mapie

- Jaka ma być pierwsza konkretna mapa/aktywność (np. parkour, labirynt, PvP)?
- Czy portal ma prowadzić prosto do lobby eventów czy je otwierać w miejscu?
- Czy kopia EQ obejmuje także XP, efekty, zdrowie i punkty głodu?

## Gotowe lobby i areny PvP

Po wgraniu KrzywyEvents 1.4.0 i restarcie plugin tworzy świat `krzywy_eventy`.
Wejdź przez bramę eventową przy spawnie lub użyj `/event lobby`. Tabliczki prowadzą
do menu PvP, Parkouru dnia i wyjścia. Możesz też wyjść przez `/event wyjdz`;
po restarcie wyjście prowadzi na spawn głównego świata.

Trzy areny zmieniają się co rozpoczęty mecz. Twierdza Bazaltowa ma centralny
bastion, Zatopiony Dziedziniec ma cztery filary, a Ruiny na Wydmach mają
dwa równoległe mury. Każda arena ma osiem miejsc. Dołącz przez
`/event pvp 1v1`, `/event pvp ffa` albo `/event pvp druzyny`.
Jeśli skonfigurowano własną działającą arenę, plugin używa jej do meczów.

## Pierwszy tryb: arena PvP

Pierwszym grywalnym typem ma być arena PvP. Będzie działać na osobnej mapie, z odizolowanym EQ i nagrodą przyznawaną po zakończeniu rundy na głównym serwerze. Obecne zrzuty na głównym świecie zostają bez zmian. Format wybierany przez gracza przy dołączaniu: 1v1, każdy na każdego (FFA) lub drużyny. Domyślna i pierwsza implementowana kolejka: 1v1; pozostałe tryby pozostają dostępne do wyboru.

## Zastany zestaw serwera

Na podstawie repozytorium i zrzutu folderu pluginów: Paper 26.3; WorldEdit, GriefPrevention, LuckPerms, Vault, Geyser/Floodgate, EssentialsX oraz własne KrzywyEvents, KrzywyItems, KrzywyLootboxes i KrzywyScoreboard. Nie widać Multiverse, więc osobne światy należy ładować wewnętrznie albo dopiero zdecydować o dodaniu managera światów.

## Waluta i nagrody za aktywność

Docelowo gracze mają zdobywać walutę za rozgrywki, zwycięstwa i osiągnięcia eventowe. Powstaje osobny plugin KrzywyCoins z własnym saldem monet dla każdego UUID gracza. Saldo jest wspólne na całym serwerze (nie zależy od świata), niezależne od pieniędzy EssentialsX/Vault. KrzywyEvents będzie naliczał monety za uczestnictwo, zwycięstwa i osiągnięcia; wallet ma udostępniać komendy i API dla kolejnych pluginów.

## Następny tryb: Parkour dnia

- Stała pozycja w menu eventów; otwiera aktualną trasę parkour.
- Parkour zmienia się o północy czasu Europe/Warsaw wyłącznie wtedy, gdy co najmniej jedna osoba ukończyła aktualną trasę. Jeśli nikt jej nie przejdzie, następnego dnia pozostaje ta sama.
- Pierwsza mapa nie jest gotowa. Plugin tworzy mały, płaski świat i lekką trasę z platform; nie generuje rozległego terenu. W przyszłości można podmienić trasę na mapę lub schemat WorldEdit.
- Warunek mety powinien obsługiwać punkty kontrolne w kolejności, aby nie dało się odebrać nagrody przez samo wejście na metę.
- Każdy gracz może dostać jedną losową nagrodę za ukończenie danego obiegu trasy. Wagi nagród i lista są konfigurowalne.
- Pula może zawierać zwykłe itemy, monety KrzywyCoins, skrzynki KrzywyLootboxes i wszystkie typy KrzywyItems: holy_water, holy_water_random, kremowka oraz grzegorz_florida. Wydanie następuje po powrocie gracza z biegu.
- Przy zmianie dnia aktywni gracze są bezpiecznie wyprowadzani, a stara trasa jest usuwana dopiero przy tworzeniu nowej.

Pierwsza trasa jest budowana automatycznie jako mała konstrukcja w dedykowanym świecie. Nie trzeba przygotowywać mapy, żeby zacząć.

## Monety za aktywny czas gry

- KrzywyCoins nalicza osobno łączny aktywny czas gracza oraz aktywny czas bieżącego dnia w strefie Europe/Warsaw.
- Aktywny czas jest liczony co sekundę; po 10 minutach bez ruchu lub interakcji naliczanie pauzuje. Gracz może sprawdzić statystyki przez `/monety czas`.
- Nagrody są wypłacane na progach wykładniczych. Domyślne progi dzienne: 30 min → 8 monet, 1 h → 16, 2 h → 32, 4 h → 64, 8 h → 128. Po 8 h dzienne progi są wyczerpane do następnego dnia.
- Nagrody za łączny aktywny czas zaczynają się po 1 h: 15, 30, 60 monet itd. Kolejne progi podwajają czas i wypłatę. Czas zaczyna być liczony od instalacji KrzywyCoins; wcześniejszy AFK-owy czas online nie jest dopisywany.
- Wszystkie wartości, mnożniki i limity etapów są konfigurowalne. Identyfikatory wypłat zabezpieczają przed podwójnym przyznaniem po restarcie.

## Oktawowe Lootboxy

KrzywyLootboxes 1.2.4 rozdaje skrzynie w survivalu od 27 grudnia 2026 do
3 stycznia 2027 włącznie, według czasu Europe/Warsaw. Daty są w sekcji
`oktawa` w konfiguracji pluginu. Zdobywanie skrzyń nie ma dziennego limitu. Szansa jest losowana osobno przy każdej kwalifikującej się akcji.

| Aktywność | Szansa |
|---|---:|
| Niszczenie zwykłych bloków przez gracza | 0,10% |
| Ruda lub pradawne zgliszcza | 2% |
| Udany połów | 4% |
| Pokonanie wrogiego moba | 1% |

Liczą się także bloki postawione przez graczy, bruk z generatorów oraz niedojrzałe plony.

Postaw skrzynię lub wpisz `/lootbox otworz oktawowa`, mając ją w ekwipunku.
Otwarcie jest darmowe i działa po evencie. Specjalna nagroda z KrzywyItems
ma 15% szansy, a po 9 kolejnych nietrafieniach dziesiąte otwarcie ją
gwarantuje. Postęp jest indywidualny i zapisany razem z graczem.
`/lootbox oktawa` wyświetla termin i postęp. Do próby admin może użyć
`/lootbox daj <gracz> oktawowa`. KrzywyItems jest wymagany do otwierania,
a przy wyłączonym KrzywyCoins zwykła pula wypłaca materiały.
