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
            case "eventy" -> {
                title(sender, "Eventy");
                line(sender, "/event", "menu wydarzeń");
                line(sender, "/event lobby", "lobby i monument lootboxów");
                line(sender, "/event pvp <1v1|ffa|druzyny>", "dołącz do kolejki");
                line(sender, "/event ogladaj", "wejdź na widownię trwającej walki");
                line(sender, "/event parkour", "Parkour dnia");
                line(sender, "/event labirynt [1|2|3]", "wybierz labirynt lub wylosuj mapę");
                line(sender, "/event opusc", "opuść kolejkę, mecz lub parkour");
                line(sender, "/event wyjdz", "wróć ze świata eventowego");
            }
            case "lootboxy" -> {
                title(sender, "Lootboxy");
                line(sender, "/lootbox", "osobny schowek i otwieranie");
                line(sender, "/lootbox otworz <typ>", "otwórz jedną skrzynkę");
                line(sender, "/lootbox schowaj", "przenieś trzymane fizyczne skrzynki do schowka");
                line(sender, "/lootbox miesiac", "aktywność oraz postęp w tym miesiącu");
                line(sender, "/lootbox oktawa", "termin i licznik gwarancji nagrody");
            }
            case "monety" -> {
                title(sender, "Monety i sklep");
                line(sender, "/monety [saldo|top|czas]", "saldo, ranking lub czas aktywnej gry");
                line(sender, "/sklep", "rynek graczy i zakup jednej sztuki w oficjalnym sklepie");
                line(sender, "/sklep wystaw <cena>", "wystaw cały stos trzymany w głównej ręce");
                line(sender, "/sklep odbior", "odbierz kupione i wycofane przedmioty");
                line(sender, "/plecak [powieksz]", "otwórz plecak lub kup kolejne 9 miejsc");
                line(sender, "/schowek", "płatny dostęp do 27 miejsc z ruchomym oknem 5 min do 20 min");
            }
            case "statystyki" -> {
                title(sender, "Statystyki");
                line(sender, "/krscoreboard [nick]", "przełącz panel albo podejrzyj profil");
                line(sender, "/krtop [czas|smierci|moby|pvp]", "zobacz ranking");
                line(sender, "/kranking <czas|smierci|moby|pvp>", "przełącz ranking w panelu");
            }
            case "admin" -> admin(sender, true);
            default -> {
                title(sender, "Pomoc serwera");
                link(sender, "eventy", "Lobby, PvP, parkour i labirynty");
                link(sender, "lootboxy", "Schowek, otwieranie i kalendarz");
                link(sender, "monety", "Rynek, plecak, schowek i monety");
                link(sender, "statystyki", "Panel gracza i rankingi");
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
            line(sender, "/event start <scenariusz|losowy>", "uruchom zrzuty; np. mikolajki, zaopatrzenie, goraczka-zlota, blysk");
            line(sender, "/event start zrzuty czas:30m co:5m obszar:spawn", "własny zrzut. Możesz dopisać lup:<pula>, prezent:usun|zostaw|10m i nazwa:<tekst>");
            line(sender, "/event status", "sprawdź aktywny zrzut");
            line(sender, "/event stop", "zakończ zrzut");
        }
        if (coins) {
            line(sender, "/monety daj|zabierz|ustaw <gracz> <ilosc>", "zmień saldo");
            line(sender, "/monety nagroda <gracz> <ilosc> <id>", "przyznaj monetową nagrodę raz dla danego gracza i ID");
        }
        if (boxes) line(sender, "/lootbox daj <gracz> <typ> [ilosc]", "wydaj skrzynki do schowka gracza online");
        if (items) {
            line(sender, "/krzywyitems give <gracz> <id> [ilosc]", "wydaj specjalny przedmiot");
            sender.sendMessage("ID przedmiotów: holy_water, holy_water_random, kremowka, grzegorz_florida");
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
        sender.sendMessage(Component.text("/serwerpomoc " + section, NamedTextColor.AQUA)
            .clickEvent(ClickEvent.runCommand("/serwerpomoc " + section))
            .append(Component.text("  " + detail, NamedTextColor.GRAY)));
    }
}
