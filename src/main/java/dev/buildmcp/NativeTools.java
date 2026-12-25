package dev.buildmcp;

import com.google.gson.JsonObject;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandManager;

import java.util.Map;
import java.util.Set;

final class NativeTools {
    private NativeTools() {}

    static Object call(JsonObject input, BuildSession.Actor actor) {
        Input.fields(input, Set.of("command", "help"));
        if (!actor.creative()) throw new IllegalArgumentException("As ferramentas nativas exigem o modo Criativo.");
        var manager = CommandManager.get();
        String raw = Input.string(input, "command", "").strip();
        boolean help = Input.flag(input, "help");
        if (raw.isEmpty()) {
            return manager.getCommandRegistration().values().stream().distinct()
                .filter(NativeTools::allowed).filter(command -> command.hasPermission(actor.user()))
                .sorted(java.util.Comparator.comparing(AbstractCommand::getName))
                .map(command -> Map.of("command", command.getName(), "subcommands", command.getSubCommands().keySet().stream()
                    .filter(child -> !child.equalsIgnoreCase("delete")).sorted().toList()))
                .toList();
        }
        if (raw.length() > 500 || raw.chars().anyMatch(ch -> Character.isISOControl(ch) || ch == ';')) {
            throw new IllegalArgumentException("Envie um único comando nativo de até 500 caracteres.");
        }
        String line = raw.startsWith("/") ? raw.substring(1) : raw;
        String[] words = line.split("\\s+", 3);
        var command = manager.getCommandRegistration().get(words[0].toLowerCase(java.util.Locale.ROOT));
        if (command == null || !allowed(command)) {
            throw new IllegalArgumentException("Comando fora do catálogo nativo. Chame native sem command para consultar.");
        }
        if (!command.hasPermission(actor.user())) throw new IllegalArgumentException("O jogador não tem permissão para este comando.");
        var subcommand = words.length > 1 ? command.getSubCommand(words[1].toLowerCase(java.util.Locale.ROOT)) : null;
        if (command.getName().equalsIgnoreCase("prefab") && words.length > 1
            && (words[1].equalsIgnoreCase("delete") || (subcommand != null && subcommand.getName().equalsIgnoreCase("delete")))) {
            throw new IllegalArgumentException("A exclusão de prefabs não é exposta.");
        }
        if (help) {
            return Map.of("command", command.getName(),
                "usage", (subcommand == null ? command : subcommand).getUsageString(actor.user()).getAnsiMessage());
        }
        String canonical = command.getName() + line.substring(words[0].length());
        manager.handleCommand(actor.user(), canonical).exceptionally(error -> {
            actor.user().sendMessage(com.hypixel.hytale.server.core.Message.raw("O comando nativo encontrou um erro. Consulte o log do servidor."));
            actor.world().getLogger().atWarning().withCause(error).log("Falha no BuilderTools");
            return null;
        });
        return Map.of("status", "submitted", "command", canonical, "feedback", "chat do Hytale");
    }

    private static boolean allowed(AbstractCommand command) {
        String pkg = command.getClass().getPackageName();
        return pkg.equals("com.hypixel.hytale.builtin.buildertools.commands")
            || pkg.equals("com.hypixel.hytale.builtin.buildertools.prefabeditor.commands")
            || pkg.equals("com.hypixel.hytale.builtin.buildertools.scriptedbrushes.commands");
    }
}
