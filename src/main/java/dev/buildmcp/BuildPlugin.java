package dev.buildmcp;

import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.io.IOException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class BuildPlugin extends JavaPlugin {
    private record Link(UUID player, BuildSession session) {}
    private volatile Link link;
    private volatile Mailbox mailbox;

    public BuildPlugin(JavaPluginInit init) { super(init); }

    @Override
    protected void setup() {
        getCommandRegistry().registerCommand(new LinkCommand("mestredobras", "buildmcp", true));
        getCommandRegistry().registerCommand(new LinkCommand("mestredobrasoff", "buildmcpoff", false));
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
                result.complete(current.session.dispatch(tool, input, new BuildSession.Actor(world, user, store, ref, player)));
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
            if (!authorized(user)) {
                context.sendMessage(Message.raw("É necessário ser operador ou ter buildmcp.use."));
                return;
            }
            synchronized (BuildPlugin.this) {
                if (mailbox == null) {
                    context.sendMessage(Message.raw("O Mestre de Obras não iniciou. Consulte o log."));
                    return;
                }
                if (link != null && !link.player.equals(user.getUuid())) {
                    context.sendMessage(Message.raw("Outro jogador já vinculou este servidor."));
                    return;
                }
                if (link == null) link = new Link(user.getUuid(), new BuildSession());
                context.sendMessage(Message.raw("Agente local vinculado. Use /mestredobrasoff para desconectar."));
            }
        }
    }
}
