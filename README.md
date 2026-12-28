# Pluginy Krzywego dla Paper

Gotowe JAR-y są w Releases. Repo zawiera KrzywyItems, KrzywyScoreboard,
KrzywyEvents, KrzywyLootboxes i KrzywyCoins. Kod i konfiguracje są w katalogu plugins/.
Po zmianie źródeł pluginów na `main` workflow buduje je poleceniem
`gradle assemble` (JDK 25), sprawdza JAR-y i publikuje je jako wydanie
`plugins-<12 znaków SHA>`. Workflow publikacji można też uruchomić ręcznie.
JAR-y z kompilacji pojawiają się w `plugins/<nazwa>/build/libs/`.

## Wdrożenie przez GitHub Actions

W Settings → Environments utwórz środowisko `minecraft`. Dodaj sekrety
`SFTP_HOST`, `SFTP_PORT`, `SFTP_USER`, `SFTP_PASSWORD` i `SFTP_HOST_KEY`.
Ostatnia wartość to pełny publiczny klucz hosta w formacie OpenSSH
(typ i Base64), potwierdzony u hostingu. Port domyślny to 22.
Jeśli katalog z folderem plugins nie jest głównym katalogiem SFTP, ustaw
zmienną środowiska `SFTP_ROOT` na ścieżkę widoczną w WinSCP.

W Actions → Wgraj pluginy przez SFTP → Run workflow wpisz tag wydania
i wybierz `eventy-monety-panel`, aby wgrać eventy, monety i saldo na tablicy,
`eventy-monety` dla samych eventów i monet albo jeden plugin/wszystkie. Odznaczone pole apply tylko pokazuje plan. Przed wgraniem zatrzymaj Paper w panelu i zaznacz apply.
Po udanym wdrożeniu uruchom Paper w panelu. Nowe pliki sprawdzane są
przed podmianą, a poprzednie wersje JAR trafiają do katalogu kopii obok
plugins/. Konfiguracje i dane pluginów są edytowane osobno.

### Aktualizuj pluginy serwera

W **Actions → Aktualizuj pluginy serwera** wpisz wersję Paper (domyślnie
`26.3`). Uruchom podgląd z odznaczonym **Apply**. Akcja czyta JAR-y
z `plugins/` i pokazuje dostępne aktualizacje. Własne pluginy pobiera
z wydań tego repozytorium, a zewnętrzne z rozpoznanych projektów na Modrinth.
Wydanie musi deklarować zgodność ze wskazaną wersją serwera. Nieznane źródła,
nieporównywalne wersje i brakujące zależności wymagają ręcznej kontroli.
Geyser i Floodgate zostają w obsłudze GeyserUpdatera.

Żeby wgrać aktualizacje, zatrzymaj serwer i uruchom akcję z **Apply**.
Workflow korzysta z istniejącego środowiska `minecraft` i tych samych
sekretów SFTP. Sprawdza sumy kontrolne, a stare JAR-y zachowuje w katalogu
`krzywy-plugin-backup-…` obok `plugins/`. Kopia zawiera pliki JAR,
więc dla migracji danych pluginów zrób też backup w panelu hostingu.
