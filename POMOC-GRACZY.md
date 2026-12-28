# Armia Krzywego · pomoc dla graczy

W grze wpisz `/serwerpomoc`. Kategorie są klikalne.

| Komenda | Co robi |
|---|---|
| `/event`, `/event lobby` | Menu wydarzeń i wejście do lobby z monumentem lootboxów. |
| `/event pvp <1v1\|ffa\|druzyny>` | Zapisuje do kolejki na arenę. |
| `/event ogladaj` | Przenosi na widownię trwającego meczu na jednej z gotowych aren. |
| `/event parkour` | Włącza Parkour dnia. |
| `/event labirynt [1\|2\|3]` | Wybiera labirynt. Bez numeru losuje mapę. Każda mapa ma trzy mety. |
| `/event opusc`, `/event wyjdz` | Opuszcza rozgrywkę lub świat eventów. |
| `/lootbox`, `/lootbox otworz <typ>` | Otwiera schowek skrzynek lub losuje nagrody z wybranego typu. |
| `/lootbox schowaj` | Przenosi trzymany stos fizycznych skrzynek do schowka. |
| `/lootbox miesiac`, `/lootbox oktawa` | Pokazuje miesięczny postęp lub daty Oktawy i gwarancję nagrody. |
| `/monety`, `/monety top`, `/monety czas` | Saldo, ranking monet i aktywny czas gry. |
| `/codzienna`, `/gacha` | Kalendarz aktywnej gry i losowanie za bilety. Nagrody z losowań odbierzesz w `/sklep odbior`. |
| `/sklep` lub `/shop` | Rynek graczy oraz oficjalny sklep z przedmiotami specjalnymi. |
| `/sklep wystaw <cena>` | Wystawia cały stos z głównej ręki za podaną łączną cenę. |
| `/sklep odbior` | Odbiera zakupy lub wycofane oferty. |
| `/plecak`, `/plecak powieksz` | Otwiera plecak lub kupuje kolejne 9 miejsc. |
| `/schowek` | Otwiera 27 miejsc z płatnym oknem dostępu. |
| `/krscoreboard [nick]` | Przełącza panel lub pokazuje profil gracza. |
| `/krtop [czas\|smierci\|moby\|pvp]` | Pokazuje ranking. |
| `/kranking <czas\|smierci\|moby\|pvp>` | Wybiera ranking w panelu. |

Na rynku użyj Shift + klik, żeby kupić cudzą ofertę lub wycofać własną.
W oficjalnym sklepie jedno kliknięcie kupuje jedną sztukę. Schowek pobiera
opłatę przy otwarciu nowej sesji. Każde kolejne otwarcie w trakcie sesji
przesuwa jej koniec do 5 minut od tego otwarcia, maksymalnie do 20 minut
od opłacenia sesji. Po zamknięciu dostępu przedmioty czekają w schowku.

## Kalendarz i losowania

Po 20 minutach aktywnej gry odbierz nagrodę przez `/codzienna`. Liczy się
jeden odbiór dziennie według strefy czasu serwera. Opuszczony dzień nie cofa
postępu. Siedem odbiorów zamyka cykl. Ostatni daje 75 monet i 3 bilety.

W `/gacha` jedno losowanie zużywa jeden bilet. Szansa na rzadką nagrodę
wynosi 5%, a po dziewięciu zwykłych wynikach kolejny jest gwarantowanie
rzadki. Każdy przedmiot trafia do `/sklep odbior`.
