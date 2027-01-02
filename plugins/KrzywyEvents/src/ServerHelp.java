package pl.krzywy.events;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

final class ServerHelp {
    static void send(CommandSender sender, String section) {
        switch (section.toLowerCase(Locale.ROOT)) {
            case "eventy", "events" -> {
                title(sender, "Eventy");
                line(sender, "/event", "menu wydarzeń");
                line(sender, "/event lobby", "lobby i monument lootboxów");
                line(sender, "/event pvp <1v1|ffa|teams>", "dołącz do kolejki");
                line(sender, "/event hunt", "pokaż wynik i składy sylwestrowego Polowania");
                line(sender, "/event hunt claim", "odbierz nagrody po zakończeniu");
                line(sender, "/event watch [1|2|3]", "obejrzyj arenę lub trwającą walkę");
                line(sender, "/event horde train", "pięć fal treningowych solo");
                line(sender, "/event horde join", "dołącz do Szturmu w czasie zapisów");
                line(sender, "/event horde watch", "otwórz widownię Szturmu");
                line(sender, "/event kaucjomat top", "ranking i czas do zamknięcia Ligi");
                line(sender, "/event kaucjomat history", "wyniki ostatniej zamkniętej edycji");
                line(sender, "/event parkour", "Parkour dnia");
                line(sender, "/event maze [1|2|3]", "wybierz labirynt lub wylosuj mapę");
                line(sender, "/event join", "dołącz podczas zapisów do Wyścigu Zegara");
                line(sender, "/event leave", "opuść kolejkę, mecz lub parkour");
                line(sender, "/event exit", "wróć ze świata eventowego");
            }
            case "lootboxy", "lootboxes" -> {
                title(sender, "Lootboxy");
                line(sender, "/lootbox", "osobny schowek i otwieranie");
                line(sender, "/lootbox open <typ>", "otwórz jedną skrzynkę");
                line(sender, "/lootbox store", "przenieś trzymane fizyczne skrzynki do schowka");
                line(sender, "/lootbox month", "aktywność oraz postęp w tym miesiącu");
                line(sender, "/lootbox oktawa", "termin i licznik gwarancji nagrody");
            }
            case "monety", "coins" -> {
                title(sender, "Monety i sklep");
                line(sender, "/coins [balance|top|playtime]", "saldo, ranking lub czas aktywnej gry");
                line(sender, "/shop", "rynek graczy i zakup jednej sztuki w oficjalnym sklepie");
                line(sender, "/shop sell <cena>", "wystaw cały stos trzymany w głównej ręce");
                line(sender, "/shop xp", "giełda przedmiotów i kantor doświadczenia");
                line(sender, "/shop claim", "odbierz kupione i wycofane przedmioty");
                line(sender, "/backpack [upgrade]", "otwórz plecak lub kup kolejne 9 miejsc");
                line(sender, "/daily", "kalendarz nagród za aktywną grę");
                line(sender, "/gacha", "losowanie przedmiotów za bilety z kalendarza");
                line(sender, "/storage", "płatny dostęp do 27 miejsc z ruchomym oknem 5 min do 20 min");
            }
            case "statystyki", "stats" -> {
                title(sender, "Statystyki");
                line(sender, "/krscoreboard [nick]", "przełącz panel albo podejrzyj profil");
                line(sender, "/krtop [playtime|deaths|mobs|pvp]", "zobacz ranking");
                line(sender, "/kranking <playtime|deaths|mobs|pvp>", "przełącz ranking w panelu");
            }
            case "admin" -> admin(sender, true);
            default -> {
                title(sender, "Pomoc serwera");
                link(sender, "events", "Lobby, PvP, parkour i labirynty");
                link(sender, "lootboxes", "Schowek, otwieranie i kalendarz");
                link(sender, "coins", "Rynek, plecak, schowek i monety");
                link(sender, "stats", "Panel gracza i rankingi");
                if (admin(sender, false)) link(sender, "admin", "Zarządzanie eventami, nagrodami i saldami");
            }
        }
    }

    private static boolean admin(CommandSender sender, boolean show) {
        boolean console = sender instanceof ConsoleCommandSender;
        boolean events = console || sender.hasPermission("krzywyevents.admin");
        boolean coins = console || sender.hasPermission("krzywycoins.admin");
        boolean boxes = console || sender.hasPermission("krzywylootboxes.give");
        boolean items = console || sender.hasPermission("krzywyitems.give");
        if (!(events || coins || boxes || items)) {
            if (show) sender.sendMessage("Ta część pomocy jest dostępna dla administracji.");
            return false;
        }
        if (!show) return true;
        title(sender, "Administracja");
        if (events) {
            line(sender, "/event start <scenariusz|random>", "uruchom zrzuty; np. mikolajki, zaopatrzenie, goraczka-zlota, blysk");
            line(sender, "/event start drops duration:30m interval:5m area:spawn", "własny zrzut. Możesz dopisać loot:<pula>, chest:remove|keep|10m i name:<tekst>");
            line(sender, "/event horde open <normal|hard|nightmare>", "otwórz zapisy do Szturmu");
            line(sender, "/event horde start", "rozpocznij Szturm");
            line(sender, "/event horde stop", "zakończ Szturm i rozlicz dotychczasowe wyniki");
            line(sender, "/event start zegar", "otwórz zapisy do drużynowego Wyścigu Zegara");
            line(sender, "/event start sylwester", "osobny mini-event z sylwestrowymi zrzutami");
            line(sender, "/event stop zegar", "zakończ wyścig");
            line(sender, "/event status", "sprawdź aktywny zrzut");
            line(sender, "/event stop", "zakończ zrzut");
        }
        if (coins) {
            line(sender, "/coins add|take|set <gracz> <ilosc>", "zmień saldo");
            line(sender, "/coins reward <gracz> <ilosc> <id>", "przyznaj monetową nagrodę raz dla danego gracza i ID");
        }
        if (boxes) line(sender, "/lootbox give <gracz> <typ> [ilosc]", "wydaj skrzynki do schowka gracza online");
        if (items) {
            line(sender, "/krzywyitems give <gracz> <id> [ilosc]", "wydaj specjalny przedmiot");
            sender.sendMessage("ID przedmiotów: holy_water, holy_water_random, kremowka, grzegorz_florida, pastylka_oddechu, dzida_caritas");
        }
        return true;
    }

    private static void title(CommandSender sender, String label) {
        sender.sendMessage(Component.text("── " + label + " ──", NamedTextColor.GOLD));
    }

    private static void line(CommandSender sender, String command, String detail) {
        sender.sendMessage(Component.text(command, NamedTextColor.AQUA)
            .clickEvent(ClickEvent.suggestCommand(command))
            .append(Component.text("  " + detail, NamedTextColor.GRAY)));
    }

    private static void link(CommandSender sender, String section, String detail) {
        sender.sendMessage(Component.text("/serverhelp " + section, NamedTextColor.AQUA)
            .clickEvent(ClickEvent.runCommand("/serverhelp " + section))
            .append(Component.text("  " + detail, NamedTextColor.GRAY)));
    }
}
