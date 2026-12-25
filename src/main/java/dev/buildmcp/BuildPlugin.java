package dev.buildmcp;

import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class BuildPlugin extends JavaPlugin {
    private static final String OPEN_PANEL_ACTION = "MestreDeObras_OpenPanel";
    private record Link(UUID player, BuildSession session, GamePrompts prompts) {}
    private volatile Link link;
    private volatile Mailbox mailbox;

    public BuildPlugin(JavaPluginInit init) { super(init); }

    @Override
    protected void setup() {
        getCommandRegistry().registerCommand(new LinkCommand("mestredobras", "buildmcp", true));
        getCommandRegistry().registerCommand(new LinkCommand("mestredobrasoff", "buildmcpoff", false));
        getCommandRegistry().registerCommand(new PromptCommand());
        getCommandRegistry().registerCommand(new ReplyCommand());
        getCommandRegistry().registerCommand(new PromptActionCommand("obras", true));
        getCommandRegistry().registerCommand(new PromptActionCommand("obraaplicar", false));
        getEventRegistry().register(PlayerInputActionEvent.Started.class, OPEN_PANEL_ACTION, event -> {
            var user = event.getPlayerRefComponent();
            var ref = event.getPlayerRef();
            if (ref == null || !ref.isValid()) return;
            try {
                openPromptPanel(user, ref, ref.getStore());
            } catch (IllegalArgumentException error) {
                user.sendMessage(Message.raw(error.getMessage()));
            }
        });
        getEventRegistry().registerGlobal(PlayerDisconnectEvent.class, event -> detach(event.getPlayerRef().getUuid()));
    }

    @Override
    protected void start() {
        try {
            mailbox = new Mailbox(this::handle, this::logError);
            getLogger().atInfo().log("Mestre de Obras: %s", mailbox.path());
        } catch (IOException | RuntimeException error) {
            logError(error);
        }
    }

    @Override
    protected synchronized void shutdown() {
        link = null;
        Mailbox current = mailbox;
        mailbox = null;
        if (current != null) {
            try {
                current.close();
            } catch (IOException error) {
                logError(error);
            }
        }
    }

    private synchronized void detach(UUID player) {
        if (link != null && link.player.equals(player)) link = null;
    }

    private static boolean authorized(PlayerRef user) {
        return user.hasPermission("buildmcp.use")
            || PermissionsModule.get().getGroupsForUser(user.getUuid()).contains("hytale:Admin");
    }

    private Object handle(String tool, JsonObject input) {
        if (input == null) throw new IllegalArgumentException("arguments deve ser um objeto JSON.");
        Link current = link;
        if (tool.equals("prompt_next")) return current == null ? Map.of() : current.prompts.next();
        if (current == null) throw new IllegalArgumentException("Nenhum jogador vinculado. Use /mestredobras no Hytale.");
        var universe = Universe.get();
        PlayerRef user = universe.getPlayer(current.player);
        UUID worldId = user == null ? null : user.getWorldUuid();
        World world = worldId == null ? null : universe.getWorld(worldId);
        if (world == null || !world.isAlive()) throw new IllegalArgumentException("O jogador vinculado não está em um mundo ativo.");

        var result = new CompletableFuture<Object>();
        var claimed = new AtomicBoolean();
        world.execute(() -> {
            if (!claimed.compareAndSet(false, true)) return;
            try {
                if (current != link || !Objects.equals(worldId, user.getWorldUuid()) || !authorized(user)) {
                    throw new IllegalArgumentException("O vínculo, o mundo ou a permissão do jogador mudou.");
                }
                Ref<EntityStore> ref = user.getReference();
                if (ref == null || !ref.isValid()) throw new IllegalArgumentException("O jogador está desconectado.");
                Store<EntityStore> store = world.getEntityStore().getStore();
                if (ref.getStore() != store) throw new IllegalArgumentException("O jogador mudou de mundo.");
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player == null || (player.getGameMode() != GameMode.Creative && player.getGameMode() != GameMode.Adventure)) {
                    throw new IllegalArgumentException("O jogador precisa estar em Criativo ou Aventura.");
                }
                var actor = new BuildSession.Actor(world, user, store, ref, player);
                result.complete(dispatch(current, tool, input, actor, worldId));
            } catch (RuntimeException error) {
                result.completeExceptionally(error);
            }
        });

        try {
            try {
                return result.get(6, TimeUnit.SECONDS);
            } catch (TimeoutException timeout) {
                if (claimed.compareAndSet(false, true)) {
                    throw new IllegalArgumentException("O mundo não respondeu. Retome o jogo se estiver pausado.");
                }
                return result.get();
            }
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof RuntimeException error) throw error;
            throw new CompletionException(exception.getCause());
        } catch (InterruptedException interrupted) {
            claimed.compareAndSet(false, true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("O servidor está encerrando o vínculo.");
        }
    }

    private Object dispatch(Link current, String tool, JsonObject input, BuildSession.Actor actor, UUID worldId) {
        if (!tool.equals("prompt_tool") && !tool.equals("prompt_done")) {
            return current.session.dispatch(tool, input, actor);
        }
        current.prompts.validate(Input.string(input, "id", ""), worldId);
        if (tool.equals("prompt_done")) {
            current.prompts.finish(input.getAsJsonObject("result"));
            publishStatus(actor.user(), actor.player(), current.prompts.status());
            return Map.of("status", "received");
        }
        String name = Input.string(input, "tool", "");
        var arguments = input.getAsJsonObject("arguments");
        if (!Set.of("plan", "blocks", "inspect", "context", "native").contains(name)
            || (name.equals("native") && !Input.flag(arguments, "help"))) {
            throw new IllegalArgumentException("O agente do jogo só pode preparar a prévia.");
        }
        return current.session.dispatch(name, arguments, actor);
    }

    private synchronized Link linkPlayer(PlayerRef user) {
        if (!authorized(user)) throw new IllegalArgumentException("É necessário ser operador ou ter buildmcp.use.");
        if (mailbox == null) throw new IllegalArgumentException("O Mestre de Obras não iniciou. Consulte o log.");
        if (link != null && !link.player.equals(user.getUuid())) {
            throw new IllegalArgumentException("Outro jogador já vinculou este servidor.");
        }
        if (link == null) link = new Link(user.getUuid(), new BuildSession(), new GamePrompts());
        return link;
    }

    GamePrompts.Status promptStatus(PlayerRef user) {
        Link current = link;
        return current != null && current.player.equals(user.getUuid())
            ? current.prompts.status() : new GamePrompts.Status("Abra /obras para vincular o agente.", "", "");
    }

    String promptDraft(PlayerRef user) {
        Link current = link;
        return current != null && current.player.equals(user.getUuid()) ? current.prompts.draft() : "";
    }

    void submitPrompt(PlayerRef user, Ref<EntityStore> ref, Store<EntityStore> store, String prompt) {
        if (prompt == null || prompt.isBlank() || prompt.length() > 1500) {
            throw new IllegalArgumentException("Envie um pedido de 1 a 1500 caracteres.");
        }
        var current = linkPlayer(user);
        var actor = actor(user, ref, store);
        var snapshot = current.session.dispatch("context", new JsonObject(), actor);
        current.prompts.submit(actor.world().getWorldConfig().getUuid(), prompt.strip(), snapshot);
        user.sendMessage(Message.raw("Pedido recebido. Aguardando natural.py --serve."));
    }

    void replyPrompt(PlayerRef user, Ref<EntityStore> ref, Store<EntityStore> store,
                     String expected, String answer, Integer option) {
        var current = linkPlayer(user);
        var actor = actor(user, ref, store);
        if (expected == null && answer != null && answer.strip().matches("[0-9]{1,2}")
            && !current.prompts.status().choices().isEmpty()) {
            option = Integer.parseInt(answer.strip());
        }
        current.prompts.reply(actor.world().getWorldConfig().getUuid(), expected, answer, option);
        publishStatus(user, actor.player(), current.prompts.status());
    }

    void applyPrompt(PlayerRef user, Ref<EntityStore> ref, Store<EntityStore> store) {
        var current = linkPlayer(user);
        var status = current.prompts.status();
        if (status.plan().isEmpty()) throw new IllegalArgumentException("Ainda não há uma prévia pronta para aplicar.");
        var args = new JsonObject();
        args.addProperty("plan_id", status.plan());
        long start = System.nanoTime();
        var actor = actor(user, ref, store);
        var result = (Map<?, ?>) current.session.dispatch("apply", args, actor);
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        if ("applied".equals(result.get("status"))) {
            current.prompts.applied("Aplicado · " + result.get("changed") + " blocos",
                "Aplicação " + elapsed + " ms · consumidos " + result.get("consumed")
                    + "\nRecuperados " + result.get("recovered") + " · drops " + result.get("dropped"));
        } else {
            throw new IllegalArgumentException("O inventário mudou. Materiais necessários: " + result.get("materials"));
        }
        publishStatus(user, actor.player(), current.prompts.status());
    }

    private static BuildSession.Actor actor(PlayerRef user, Ref<EntityStore> ref, Store<EntityStore> store) {
        var player = store.getComponent(ref, Player.getComponentType());
        if (player == null || (player.getGameMode() != GameMode.Creative && player.getGameMode() != GameMode.Adventure)) {
            throw new IllegalArgumentException("O jogador precisa estar em Criativo ou Aventura.");
        }
        return new BuildSession.Actor(store.getExternalData().getWorld(), user, store, ref, player);
    }

    private static void publishStatus(PlayerRef user, Player player, GamePrompts.Status status) {
        var message = new StringBuilder(status.headline());
        if (!status.detail().isBlank()) message.append('\n').append(status.detail().stripLeading());
        if (status.awaitsReply()) {
            for (int i = 0; i < status.choices().size(); i++) {
                message.append('\n').append(i + 1).append(". ").append(status.choices().get(i).label());
            }
            message.append("\nUse /obraresponder e digite a resposta ou o número da opção.");
        }
        if (!status.plan().isEmpty()) message.append("\nUse /obraaplicar para confirmar.");
        user.sendMessage(Message.raw(message.toString()));
        if (player.getPageManager().getCustomPage() instanceof PromptPage page) page.refresh();
    }

    private void openPromptPanel(PlayerRef user, Ref<EntityStore> ref, Store<EntityStore> store) {
        linkPlayer(user);
        var pages = actor(user, ref, store).player().getPageManager();
        if (!(pages.getCustomPage() instanceof PromptPage)) {
            pages.openCustomPage(ref, store, new PromptPage(user, this));
        }
    }

    private final class PromptCommand extends AbstractPlayerCommand {
        private final RequiredArg<String> prompt = withRequiredArg("texto", "Pedido de construção", ArgTypes.GREEDY_STRING);

        PromptCommand() {
            super("obra", "Envia um pedido em linguagem natural para a prévia local");
            requireNoPermission();
        }

        @Override
        protected void execute(CommandContext context, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef user, World world) {
            try {
                submitPrompt(user, ref, store, context.get(prompt));
            } catch (IllegalArgumentException error) {
                context.sendMessage(Message.raw(error.getMessage()));
            }
        }
    }

    private final class ReplyCommand extends AbstractPlayerCommand {
        private final RequiredArg<String> reply = withRequiredArg("resposta", "Resposta ou número da opção", ArgTypes.GREEDY_STRING);

        ReplyCommand() {
            super("obraresponder", "Responde à última pergunta do agente");
            requireNoPermission();
        }

        @Override
        protected void execute(CommandContext context, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef user, World world) {
            try {
                replyPrompt(user, ref, store, null, context.get(reply), null);
            } catch (IllegalArgumentException error) {
                context.sendMessage(Message.raw(error.getMessage()));
            }
        }
    }

    private final class PromptActionCommand extends AbstractPlayerCommand {
        private final boolean panel;

        PromptActionCommand(String name, boolean panel) {
            super(name, panel ? "Abre o painel do Mestre de Obras" : "Aplica a última prévia feita pelo agente do jogo");
            this.panel = panel;
            requireNoPermission();
        }

        @Override
        protected void execute(CommandContext context, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef user, World world) {
            try {
                if (panel) {
                    openPromptPanel(user, ref, store);
                } else {
                    applyPrompt(user, ref, store);
                }
            } catch (IllegalArgumentException error) {
                context.sendMessage(Message.raw(error.getMessage()));
            }
        }
    }

    private void logError(Exception error) {
        getLogger().atWarning().withCause(error).log("Falha no Mestre de Obras");
    }

    private final class LinkCommand extends AbstractPlayerCommand {
        private final boolean enable;

        LinkCommand(String name, String alias, boolean enable) {
            super(name, enable ? "Vincula o agente local ao jogador" : "Desvincula o agente local");
            this.enable = enable;
            addAliases(alias);
            requireNoPermission();
        }

        @Override
        protected void execute(CommandContext context, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef user, World world) {
            if (!enable) {
                detach(user.getUuid());
                context.sendMessage(Message.raw("Seu vínculo local está desligado."));
                return;
            }
            try {
                linkPlayer(user);
                context.sendMessage(Message.raw("Agente local vinculado. Use /mestredobrasoff para desconectar."));
            } catch (IllegalArgumentException error) {
                context.sendMessage(Message.raw(error.getMessage()));
            }
        }
    }
}
