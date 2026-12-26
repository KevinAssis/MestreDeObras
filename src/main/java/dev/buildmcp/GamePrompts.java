package dev.buildmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class GamePrompts {
    private static final long TIMEOUT = Duration.ofMinutes(3).toNanos();
    private static final long REPLY_TIMEOUT = Duration.ofMinutes(10).toNanos();
    private static final int MAX_ANSWERS = 6;

    record Choice(String id, String label) {}
    record Exchange(String question, String answer) {}
    record Job(String id, UUID world, String text, Object context, List<Exchange> history,
               JsonObject resume, long submitted) {}
    record Question(Job source, String text, List<Choice> choices, JsonObject resume, long created) {}
    record Status(String headline, String detail, String plan, String questionId, List<Choice> choices, boolean canDelegate) {
        Status(String headline, String detail, String plan) { this(headline, detail, plan, "", List.of(), false); }
        boolean awaitsReply() { return !questionId.isEmpty(); }
    }

    private Job job;
    private Question question;
    private String draft = "";
    private boolean claimed;
    private Status status = new Status("Descreva a edição que você quer fazer.", "", "");

    synchronized Status status() {
        if (job != null && System.nanoTime() - job.submitted > TIMEOUT) {
            job = null;
            status = new Status("O agente local não respondeu a tempo.", "Envie o pedido novamente.", "");
        }
        if (question != null && System.nanoTime() - question.created > REPLY_TIMEOUT) {
            question = null;
            status = new Status("A pergunta expirou.", "Você pode reenviar o pedido original.", "");
        }
        return status;
    }

    synchronized String draft() { return draft; }

    synchronized void submit(UUID world, String text, Object context) {
        status();
        if (job != null) throw new IllegalArgumentException("Já existe um pedido em andamento.");
        draft = text;
        question = null;
        enqueue(world, text, context, List.of(), null);
    }

    private void enqueue(UUID world, String text, Object context, List<Exchange> history, JsonObject resume) {
        job = new Job(UUID.randomUUID().toString(), world, text, context, history, resume, System.nanoTime());
        claimed = false;
        status = new Status("Aguardando o agente local…", "A prévia aparecerá aqui e no chat.", "");
    }

    synchronized void reply(UUID world, String expected, String answer, Integer choice) {
        status();
        if (question == null || (expected != null && !expected.equals(question.source.id))) {
            throw new IllegalArgumentException("Essa pergunta não está mais aberta.");
        }
        var source = question.source;
        if (!world.equals(source.world)) throw new IllegalArgumentException("O jogador mudou de mundo. Envie um novo pedido.");
        if (choice != null) {
            if (choice < 1 || choice > question.choices.size()) throw new IllegalArgumentException("Escolha um número da lista.");
            answer = question.choices.get(choice - 1).id;
        }
        if (answer == null || answer.isBlank() || answer.length() > 350) {
            throw new IllegalArgumentException("Responda com 1 a 350 caracteres ou escolha um item da lista.");
        }
        if (source.history.size() >= MAX_ANSWERS) throw new IllegalArgumentException("Reúna os detalhes num novo pedido.");
        var history = new ArrayList<>(source.history);
        history.add(new Exchange(question.text, answer.strip()));
        var resume = question.resume;
        question = null;
        enqueue(world, source.text, source.context, List.copyOf(history), resume);
    }

    synchronized Object next() {
        status();
        if (job == null || claimed) return Map.of();
        claimed = true;
        var payload = new LinkedHashMap<String, Object>();
        payload.put("id", job.id);
        payload.put("text", job.text);
        payload.put("context", job.context);
        payload.put("history", job.history);
        if (job.resume != null) payload.put("resume", job.resume);
        return payload;
    }

    synchronized void validate(String id, UUID world) {
        status();
        if (job == null || !claimed || !job.id.equals(id) || !job.world.equals(world)) {
            throw new IllegalArgumentException("O pedido expirou ou o jogador mudou de mundo.");
        }
    }

    synchronized void finish(JsonObject result) {
        Job completed = job;
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - completed.submitted);
        job = null;
        if (result.has("question")) {
            String message = Input.string(result, "question", "Confira o pedido.");
            var choices = new ArrayList<Choice>();
            JsonArray values = result.getAsJsonArray("choices");
            if (values != null) {
                for (int i = 0; i < Math.min(8, values.size()); i++) {
                    var value = values.get(i).getAsJsonObject();
                    choices.add(new Choice(Input.string(value, "id", ""), Input.string(value, "label", "")));
                }
            }
            var resume = result.getAsJsonObject("resume");
            question = new Question(completed, message, List.copyOf(choices), resume, System.nanoTime());
            boolean canDelegate = !choices.isEmpty() && resume != null && !"match".equals(Input.string(resume, "field", ""));
            status = new Status(message, "", "", completed.id, question.choices, canDelegate);
            return;
        }
        if (result.has("error")) {
            String message = Input.string(result, "error", "Confira o pedido.");
            status = new Status(message, timing(result, elapsed), "");
            return;
        }
        var preview = result.getAsJsonObject("preview");
        if (preview == null || preview.has("error")) {
            String message = preview == null ? "Este pedido não gerou um plano de blocos. Veja o chat ou o MCP."
                : Input.string(preview, "error", "Não foi possível gerar a prévia.");
            status = new Status(message, timing(result, elapsed), "");
            return;
        }
        var operation = result.getAsJsonObject("operation");
        String op = operation == null ? "" : Input.string(operation, "op", "");
        op = switch (op) {
            case "wall_opening" -> "Vão de janela";
            case "remove_door" -> "Remover porta";
            case "remove_tree" -> "Remover árvore";
            case "level_ground" -> "Baixar camada do terreno";
            default -> op;
        };
        String headline = op + " · " + preview.get("changed").getAsInt() + " blocos";
        var bound = preview.getAsJsonObject("bounds");
        String area = point(bound.getAsJsonArray("from")) + " até " + point(bound.getAsJsonArray("to"));
        var missing = preview.getAsJsonArray("missing_materials");
        var costs = preview.getAsJsonArray("materials");
        var amounts = new ArrayList<String>();
        boolean shortage = missing != null && !missing.isEmpty();
        var rows = shortage ? missing : costs;
        if (rows != null) {
            for (int i = 0; i < Math.min(4, rows.size()); i++) {
                var row = rows.get(i).getAsJsonObject();
                amounts.add(row.get(shortage ? "quantity" : "required").getAsInt() + "× " + row.get("item").getAsString());
            }
            if (rows.size() > 4) amounts.add("+" + (rows.size() - 4) + " tipos");
        }
        boolean ready = preview.get("can_apply").getAsBoolean();
        String reason = Input.string(preview, "reason", "");
        String materials = amounts.isEmpty() ? "" : "\n" + (shortage ? "Falta: " : "Materiais: ") + String.join(", ", amounts);
        if (!ready && reason.equals("occupied")) materials += "\nHá obstáculos na área.";
        if (!ready && reason.equals("no_changes")) materials += "\nA área já está na configuração pedida.";
        status = new Status(headline, area + materials + timing(result, elapsed),
            ready ? preview.get("plan_id").getAsString() : "");
    }

    synchronized void applied(String message, String detail) { status = new Status(message, detail, ""); }

    private static String point(JsonArray point) {
        return "(" + point.get(0).getAsInt() + ", " + point.get(1).getAsInt() + ", " + point.get(2).getAsInt() + ")";
    }

    private static String timing(JsonObject result, long elapsed) {
        var timings = result.getAsJsonObject("timings_ms");
        if (timings == null) return "";
        String model = timings.has("model") ? "Modelo " + timings.get("model").getAsInt() + " ms" : "Modelo não consultado";
        String plan = timings.has("plan") ? " · prévia " + timings.get("plan").getAsInt() + " ms" : "";
        return "\n" + model + plan + " · total " + elapsed + " ms";
    }
}
