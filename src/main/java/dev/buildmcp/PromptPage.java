package dev.buildmcp;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

final class PromptPage extends InteractiveCustomUIPage<PromptPage.Action> {
    static final class Action {
        static final BuilderCodec<Action> CODEC = BuilderCodec.builder(Action.class, Action::new)
            .append(new KeyedCodec<>("Action", Codec.STRING), (a, v) -> a.action = v, a -> a.action).add()
            .append(new KeyedCodec<>("@Prompt", Codec.STRING), (a, v) -> a.prompt = v, a -> a.prompt).add()
            .build();
        String action;
        String prompt;
    }

    private final BuildPlugin plugin;

    PromptPage(PlayerRef player, BuildPlugin plugin) {
        super(player, CustomPageLifetime.CanDismiss, Action.CODEC);
        this.plugin = plugin;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder commands, UIEventBuilder events, Store<EntityStore> store) {
        commands.append("MestreDeObrasPrompt.ui");
        render(commands, plugin.promptStatus(playerRef));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Send",
            EventData.of("Action", "send").put("@Prompt", "#Prompt.Value"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Apply", EventData.of("Action", "apply"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Close", EventData.of("Action", "close"));
    }

    @Override
    public void handleDataEvent(Ref<EntityStore> ref, Store<EntityStore> store, Action data) {
        if ("close".equals(data.action)) {
            close();
            return;
        }
        try {
            if ("send".equals(data.action)) plugin.submitPrompt(playerRef, ref, store, data.prompt);
            if ("apply".equals(data.action)) plugin.applyPrompt(playerRef, ref, store);
            refresh();
        } catch (IllegalArgumentException error) {
            var commands = new UICommandBuilder();
            render(commands, new GamePrompts.Status(error.getMessage(), "", ""));
            sendUpdate(commands);
        }
    }

    void refresh() {
        var commands = new UICommandBuilder();
        render(commands, plugin.promptStatus(playerRef));
        sendUpdate(commands);
    }

    private static void render(UICommandBuilder commands, GamePrompts.Status status) {
        commands.set("#Status.Text", status.headline());
        commands.set("#Detail.Text", status.detail());
        commands.set("#Apply.Visible", !status.plan().isEmpty());
    }
}
