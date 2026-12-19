# Pluginy Krzywego dla Paper

Gotowe JAR-y są w Releases. Repo zawiera KrzywyItems, KrzywyScoreboard,
KrzywyEvents, KrzywyLootboxes i KrzywyCoins. Kod i konfiguracje są w katalogu plugins/.
Workflow publikacji pakuje zweryfikowane JAR-y z jars/ do wydania oznaczonego
commitem. Źródła pluginów można budować poleceniem `gradle assemble` (JDK 25); JAR-y pojawią się w `plugins/<nazwa>/build/libs/`.

## Wdrożenie przez GitHub Actions

W Settings → Environments utwórz środowisko `minecraft`. Dodaj sekrety
`SFTP_HOST`, `SFTP_PORT`, `SFTP_USER`, `SFTP_PASSWORD` i `SFTP_HOST_KEY`.
Ostatnia wartość to pełny publiczny klucz hosta w formacie OpenSSH
(typ i Base64), potwierdzony u hostingu. Port domyślny to 22.
Jeśli katalog z folderem plugins nie jest głównym katalogiem SFTP, ustaw
zmienną środowiska `SFTP_ROOT` na ścieżkę widoczną w WinSCP.

W Actions → Wgraj pluginy przez SFTP → Run workflow wpisz tag wydania
i wybierz jeden plugin albo wszystkie. Odznaczone pole apply tylko
pokazuje plan. Przed wgraniem zatrzymaj Paper w panelu i zaznacz apply.
Po udanym wdrożeniu uruchom Paper w panelu. Nowe pliki sprawdzane są
przed podmianą, a poprzednie wersje JAR trafiają do katalogu kopii obok
plugins/. Konfiguracje i dane pluginów są edytowane osobno.
