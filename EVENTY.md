# Eventy na KrzywymMC — założenia implementacyjne

## Cel

Rozbudować istniejący KrzywyEvents o różne typy wydarzeń, zachowując obecną funkcję zrzutów. Wydarzenia mogą działać na głównym świecie albo na osobnych mapach. Nagrody są przyznawane na serwerze głównym.

## Wejście gracza

- Charakterystyczny portal/obszar przy spawnie otwiera lobby wyboru wydarzeń.
- Komenda `/event` otwiera ten sam wybór bez konieczności podchodzenia do portalu.
- `/event` dla gracza jest oddzielone od komend administracyjnych. Zarządzanie nadal wymaga uprawnienia `krzywyevents.admin`.
- Portal ma być konfigurowalny przez świat i granice obszaru, bez kolizji z innymi portalami.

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

## Pierwszy tryb: arena PvP

Pierwszym grywalnym typem ma być arena PvP. Będzie działać na osobnej mapie, z odizolowanym EQ i nagrodą przyznawaną po zakończeniu rundy na głównym serwerze. Obecne zrzuty na głównym świecie zostają bez zmian. Format wybierany przez gracza przy dołączaniu: 1v1, każdy na każdego (FFA) lub drużyny. Domyślna i pierwsza implementowana kolejka: 1v1; pozostałe tryby pozostają dostępne do wyboru.

## Zastany zestaw serwera

Na podstawie repozytorium i zrzutu folderu pluginów: Paper 26.3; WorldEdit, GriefPrevention, LuckPerms, Vault, Geyser/Floodgate, EssentialsX oraz własne KrzywyEvents, KrzywyItems, KrzywyLootboxes i KrzywyScoreboard. Nie widać Multiverse, więc osobne światy należy ładować wewnętrznie albo dopiero zdecydować o dodaniu managera światów.

## Waluta i nagrody za aktywność

Docelowo gracze mają zdobywać walutę za rozgrywki, zwycięstwa i osiągnięcia eventowe. Powstaje osobny plugin KrzywyCoins z własnym saldem monet dla każdego UUID gracza. Saldo jest wspólne na całym serwerze (nie zależy od świata), niezależne od pieniędzy EssentialsX/Vault. KrzywyEvents będzie naliczał monety za uczestnictwo, zwycięstwa i osiągnięcia; wallet ma udostępniać komendy i API dla kolejnych pluginów.

## Następny tryb: Parkour dnia

- Stała pozycja w menu eventów; otwiera aktualną trasę parkour.
- Polityka rotacji konfigurowalna: zmiana o północy czasu Europe/Warsaw albo po pierwszym ukończeniu, po konfigurowalnym czasie (propozycja na start: 15 minut). W trybie po ukończeniu można ustawić maksymalny czas życia mapy jako zabezpieczenie, gdy nikt jej nie przejdzie.
- Rotować należy między przygotowanymi, lekkimi trasami/mapami albo zmontowanymi wcześniej segmentami. Nie generować dużego świata losowo w trakcie gry; na serwerze aktywna ma być tylko potrzebna trasa.
- Warunek mety powinien obsługiwać punkty kontrolne w kolejności, aby nie dało się odebrać nagrody przez samo wejście na metę.
- Każdy gracz może dostać jedną losową nagrodę za ukończenie danego obiegu trasy. Wagi nagród i lista są konfigurowalne.
- Pula może zawierać zwykłe itemy, monety KrzywyCoins, skrzynki KrzywyLootboxes i przedmioty KrzywyItems (np. kremówkę, wodę święconą lub napój Florydy). Wydanie musi być idempotentne i działać na koncie głównym po zakończeniu biegu.
- Po rozpoczęciu rotacji gracze będą mieli czas na dokończenie; po przełączeniu stara trasa zamyka wejścia, gracze wracają do lobby, a nowa staje się aktywna.

Mapy parkour na razie nie ma. Pierwszą lekką trasę przygotowujemy we własnym zakresie jako małą, stałą konstrukcję w dedykowanym świecie; później można ją zastępować mapami/schematami WorldEdit.

## Monety za aktywny czas gry

- KrzywyCoins nalicza osobno łączny aktywny czas gracza oraz aktywny czas bieżącego dnia w strefie Europe/Warsaw.
- Naliczanie pauzuje po 5 minutach bez ruchu lub interakcji. Gracz może sprawdzić statystyki przez `/monety czas`.
- Nagrody są wypłacane na progach wykładniczych. Domyślne progi dzienne: 30 min → 5 monet, 1 h → 10, 2 h → 20, 4 h → 40, 8 h → 80. Po 8 h dzienne progi są wyczerpane do następnego dnia.
- Nagrody za łączny aktywny czas zaczynają się po 1 h i kolejne progi podwajają się. Czas zaczyna być liczony od instalacji KrzywyCoins; wcześniejszy AFK-owy czas online nie jest dopisywany.
- Wszystkie wartości, mnożniki i limity etapów są konfigurowalne. Identyfikatory wypłat zabezpieczają przed podwójnym przyznaniem po restarcie.
