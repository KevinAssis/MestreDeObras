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
            .append(new KeyedCodec<>("@Reply", Codec.STRING), (a, v) -> a.reply = v, a -> a.reply).add()
            .append(new KeyedCodec<>("@QuestionId", Codec.STRING), (a, v) -> a.questionId = v, a -> a.questionId).add()
            .append(new KeyedCodec<>("Option", Codec.STRING), (a, v) -> a.option = v, a -> a.option).add()
            .build();
        String action;
        String prompt;
        String reply;
        String questionId;
        String option;
    }

    private final BuildPlugin plugin;

    PromptPage(PlayerRef player, BuildPlugin plugin) {
        super(player, CustomPageLifetime.CanDismiss, Action.CODEC);
        this.plugin = plugin;
    }

    @Override
    public void build(Ref<EntityStore> ref, UICommandBuilder commands, UIEventBuilder events, Store<EntityStore> store) {
        commands.append("MestreDeObrasPrompt.ui");
        commands.set("#Prompt.Value", plugin.promptDraft(playerRef));
        render(commands, plugin.promptStatus(playerRef));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Send",
            EventData.of("Action", "send").put("@Prompt", "#Prompt.Value"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Apply", EventData.of("Action", "apply"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Answer",
            EventData.of("Action", "reply").put("@Reply", "#Reply.Value").put("@QuestionId", "#QuestionId.Value"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#ChooseForMe",
            EventData.of("Action", "any").put("@QuestionId", "#QuestionId.Value"));
        for (int i = 1; i <= 8; i++) {
            events.addEventBinding(CustomUIEventBindingType.Activating, "#Choice" + i,
                EventData.of("Action", "choose").put("Option", Integer.toString(i)).put("@QuestionId", "#QuestionId.Value"));
        }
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
            if ("reply".equals(data.action) || "choose".equals(data.action) || "any".equals(data.action)) {
                if (data.questionId == null || data.questionId.isBlank()) throw new IllegalArgumentException("Atualize a pergunta antes de responder.");
                String answer = "any".equals(data.action) ? "qualquer um" : data.reply;
                Integer option = "choose".equals(data.action) ? Integer.valueOf(data.option) : null;
                plugin.replyPrompt(playerRef, ref, store, data.questionId, answer, option);
                var commands = new UICommandBuilder();
                commands.set("#Reply.Value", "");
                sendUpdate(commands);
            }
            refresh();
        } catch (IllegalArgumentException error) {
            var commands = new UICommandBuilder();
            render(commands, plugin.promptStatus(playerRef));
            commands.set("#Status.Text", error.getMessage());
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
        commands.set("#Detail.Visible", !status.awaitsReply());
        commands.set("#Apply.Visible", !status.plan().isEmpty());
        commands.set("#QuestionId.Value", status.questionId());
        commands.set("#Clarification.Visible", status.awaitsReply());
        commands.set("#Choices.Visible", !status.choices().isEmpty());
        commands.set("#ChooseForMe.Visible", status.canDelegate());
        for (int i = 1; i <= 8; i++) {
            boolean available = i <= status.choices().size();
            commands.set("#Choice" + i + ".Visible", available);
            if (available) {
                String label = status.choices().get(i - 1).label();
                if (label.length() > 42) label = label.substring(0, 39) + "...";
                commands.set("#Choice" + i + ".Text", label);
            }
        }
    }
}
