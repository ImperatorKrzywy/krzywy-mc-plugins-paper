# Armia Krzywego · pomoc dla graczy

W grze wpisz `/serverhelp`. Kategorie są klikalne.

| Komenda | Co robi |
|---|---|
| `/event`, `/event lobby` | Menu wydarzeń. Po wejściu do lobby otwiera się samo. |
| `/event pvp <1v1\|ffa\|teams>` | Zapisuje do kolejki na arenę. |
| `/event watch [1\|2\|3]` | Przenosi na widownię wybranej areny, również między meczami. |
| `/event parkour` | Włącza Parkour dnia. Trasy zmieniają układ i motyw. |
| `/event maze [1\|2\|3]` | Wybiera labirynt. Bez numeru losuje mapę. Trzy większe układy mają komnaty, skróty i po trzy mety. |
| `/event join` | Zapisuje do drużynowego Wyścigu Zegara podczas zapisów. |
| `/event leave`, `/event exit` | Opuszcza rozgrywkę lub świat eventów. |
| `/lootbox`, `/lootbox open <typ>` | Otwiera schowek lub uruchamia ruletkę. Po wyniku możesz od razu otworzyć następną skrzynkę. Schowek otworzysz też, klikając skrzynię monumentu w lobby lub przy spawnie. |
| `/lootbox store` | Przenosi trzymany stos fizycznych skrzynek do schowka. |
| `/lootbox month`, `/lootbox oktawa` | Pokazuje miesięczny postęp lub daty Oktawy i gwarancję nagrody. |
| `/coins`, `/coins top`, `/coins playtime` | Saldo, ranking monet i aktywny czas gry. |
| `/daily`, `/gacha` | Kalendarz aktywnej gry i losowanie za bilety. Nagrody z losowań odbierzesz w `/shop claim`. |
| `/sklep` lub `/shop` | Rynek graczy oraz oficjalny sklep z przedmiotami specjalnymi. |
| `/shop sell <cena>` | Wystawia cały stos z głównej ręki za podaną łączną cenę. |
| `/shop claim` | Odbiera zakupy lub wycofane oferty. |
| `/backpack`, `/backpack upgrade` | Otwiera plecak lub kupuje kolejne 9 miejsc. |
| `/storage`, `/storage menu` | Otwiera płatny schowek na 27 miejsc lub pokazuje potwierdzenie ceny. |
| `/krscoreboard [nick]` | Przełącza panel lub pokazuje profil gracza. |
| `/krtop [playtime\|deaths\|mobs\|pvp]` | Pokazuje ranking. |
| `/kranking <playtime\|deaths\|mobs\|pvp>` | Wybiera ranking w panelu. |

Kliknij prawym trzymany przedmiot **Plecak**, żeby otworzyć dodatkowe sloty w dowolnym miejscu poza rozgrywką. Kucnij i kliknij prawym, aby dokupić sloty lub odebrać przedmiot. To samo menu otwiera punkt plecaka na spawnie lub `/plecak menu`. Punkt schowka na spawnie pokazuje cenę przed pierwszą opłatą.

Na rynku użyj Shift + klik, żeby kupić cudzą ofertę lub wycofać własną.
W oficjalnym sklepie jedno kliknięcie kupuje jedną sztukę. Schowek pobiera
opłatę przy otwarciu nowej sesji. Każde kolejne otwarcie w trakcie sesji
przesuwa jej koniec do 5 minut od tego otwarcia, maksymalnie do 20 minut
od opłacenia sesji. Po zamknięciu dostępu przedmioty czekają w schowku.

## Kalendarz i losowania

Po 20 minutach aktywnej gry odbierz nagrodę przez `/daily`. Liczy się
jeden odbiór dziennie według strefy czasu serwera. Opuszczony dzień nie cofa
postępu. Siedem odbiorów zamyka cykl. Ostatni daje 75 monet i 3 bilety.

W `/gacha` jedno losowanie zużywa jeden bilet. Szansa na rzadką nagrodę
wynosi 5%, a po dziewięciu zwykłych wynikach kolejny jest gwarantowanie
rzadki. Każdy przedmiot trafia do `/shop claim`.

## Quiz Prawda/Fałsz

Wejdź przez `/event quiz join` w czasie zapisów. Na każde pytanie wybierz
zielone pole PRAWDA albo czerwone FAŁSZ. Inni uczestnicy są ukryci do
końca odliczania. Błędne pole opada po odsłonięciu odpowiedzi.

Po odpadnięciu możesz odpowiadać z trybun przez klikalny czat albo przez
`/event quiz true` i `/event quiz false`. Poprawne odpowiedzi z trybun
dają po 5 monet i nie zmieniają miejsca. Za udział w co najmniej jednym
pytaniu jest 75 monet raz na quiz. Kolejna runda przywraca wszystkich do gry.

## Polowanie na Skrzynie

Zapisy otwierają się 30 grudnia 2026 o 12:00, a event trwa od 31 grudnia o 13:00
do 1 stycznia 2027 o 20:00, według czasu polskiego. `/event hunt` pokazuje stan
i składy, a przyciski wybierają drużynę. Po starcie przydział jest stały.
Nowi gracze nadal mogą dołączyć, a większa drużyna nie przyjmuje kolejnych osób,
dopóki druga jej nie dogoni.

Drużyny mają osobne skrzynie w każdej fali. Pierwsze otwarcie własnej skrzyni
daje punkt drużynie, a każde osobiste otwarcie zalicza udział. Po evencie
wpisz `/event hunt claim`, nawet jeśli nie było Cię na serwerze w chwili finału.

Po zakończeniu Polowania nagroda trafia automatycznie do ekwipunku online,
gdy jest miejsce. Gracze offline dostają ją po powrocie. Automatyczny odbiór
czeka też na wyjście z osobnej rozgrywki. Komenda odbioru nadal działa.

## Giełda XP

Otwórz `/shop xp` albo kliknij przygotowany stół do zaklinania. Każdy ma
10 swoich ofert. Punkty XP możesz wpłacać w częściach, a po odbiorze przedmiotu
losuje się nowa oferta w tym samym slocie. Kantor wymienia każde pełne
100 punktów XP na 10 KrzywyCoins.

## Szturm i Trening Hordy

Podczas zapisów wpisz `/event horde join` lub kliknij Szturm w menu wydarzeń.
Trening solo otworzysz przez `/event horde train`, a widownię przez
`/event horde watch`. Wyjście to `/event leave`. Na arenie dostajesz zestaw
tymczasowy. Po powrocie odzyskasz poprzedni ekwipunek.

Szturm ma 15 fal. Dostajesz punkty za zabicia do chwili odpadnięcia i bonusy
za wszystkie ukończone fale. Za istotny udział w pokonaniu bossa wpadają punkty
za asystę. Pierwsze pełne ukończenie treningu danego dnia daje 10 monet i 30 XP.
Dzień liczymy według czasu polskiego. Skrzynki sprawdzisz przez `/lootbox`, a
przedmioty z finału odbierzesz przez `/shop claim`.

Pastylka Oddechu przez 15 sekund ogranicza obrażenia od duszenia po Florydzie
o 75%. Wypicie zwykłej Wody Święconej kończy duszenie i Siłę z napoju.
