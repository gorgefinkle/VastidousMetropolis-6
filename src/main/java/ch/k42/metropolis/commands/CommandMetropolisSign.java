package ch.k42.metropolis.commands;

import ch.k42.metropolis.grid.urbanGrid.signs.MunicipalSignPlacer;
import ch.k42.metropolis.plugin.MetropolisPlugin;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Gives a CraftEngine street-name or STOP sign item. */
public final class CommandMetropolisSign implements CommandExecutor, TabCompleter {
    private final MetropolisPlugin plugin;

    public CommandMetropolisSign(MetropolisPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("metropolis.command")) {
            sender.sendMessage("You do not have permission to use /metrosign.");
            return true;
        }
        if (args.length > 2) {
            sender.sendMessage("Usage: /metrosign [road|stop|highway] [player]");
            return true;
        }

        String kind = "road";
        int next = 0;
        if (args.length > 0) {
            String first = args[0].toLowerCase(Locale.ROOT);
            if (first.equals("road") || first.equals("street") || first.equals("stop") || first.equals("highway")) {
                kind = first;
                next = 1;
            }
        }

        Player target;
        if (next < args.length) {
            target = Bukkit.getPlayerExact(args[next]);
            if (target == null) {
                sender.sendMessage("No online player named '" + args[next] + "'.");
                return true;
            }
        } else if (next == 0 && args.length == 1) {
            target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("Unknown sign type or offline player. Use /metrosign [road|stop|highway] [player].");
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            sender.sendMessage("Console usage: /metrosign [road|stop|highway] <player>");
            return true;
        }

        MunicipalSignPlacer placer = this.plugin.getMunicipalSignPlacer();
        if (placer == null || !placer.isReady()) {
            sender.sendMessage("CraftEngine municipal signs are still loading. Check the CraftEngine reload log.");
            return true;
        }

        ItemStack item;
        try {
            item = placer.createPreviewItem(kind, target);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            sender.sendMessage(failure.getMessage());
            return true;
        }

        var leftovers = target.getInventory().addItem(item);
        leftovers.values().forEach(leftover ->
                target.getWorld().dropItemNaturally(target.getLocation(), leftover));

        String displayKind = kind.equalsIgnoreCase("stop") ? "STOP"
                : kind.equalsIgnoreCase("highway") ? "highway direction" : "street-name";
        target.sendMessage("Received a Metropolis " + displayKind
                + " block. Place it like a normal block; breaking it returns the same sign type and label.");
        if (target != sender) sender.sendMessage("Gave a Metropolis " + displayKind + " block to " + target.getName() + ".");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> choices = new ArrayList<>(List.of("road", "stop", "highway", "street"));
            for (Player player : Bukkit.getOnlinePlayers()) choices.add(player.getName());
            return choices.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        if (args.length == 2) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        return List.of();
    }
}
