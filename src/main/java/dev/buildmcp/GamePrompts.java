package dev.buildmcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class GamePrompts {
    private static final long TIMEOUT = Duration.ofMinutes(3).toNanos();

    record Job(String id, UUID world, String text, Object context, long submitted) {}
    record Status(String headline, String detail, String plan) {}

    private Job job;
    private boolean claimed;
    private Status status = new Status("Descreva a edição que você quer fazer.", "", "");

    synchronized Status status() {
        if (job != null && System.nanoTime() - job.submitted > TIMEOUT) {
            job = null;
            status = new Status("O agente local não respondeu a tempo.", "Envie o pedido novamente.", "");
        }
        return status;
    }

    synchronized void submit(UUID world, String text, Object context) {
        status();
        if (job != null) throw new IllegalArgumentException("Já existe um pedido em andamento.");
        job = new Job(UUID.randomUUID().toString(), world, text, context, System.nanoTime());
        claimed = false;
        status = new Status("Aguardando o agente local…", "A prévia aparecerá aqui e no chat.", "");
    }

    synchronized Object next() {
        status();
        if (job == null || claimed) return Map.of();
        claimed = true;
        return Map.of("id", job.id, "text", job.text, "context", job.context);
    }

    synchronized void validate(String id, UUID world) {
        status();
        if (job == null || !claimed || !job.id.equals(id) || !job.world.equals(world)) {
            throw new IllegalArgumentException("O pedido expirou ou o jogador mudou de mundo.");
        }
    }

    synchronized void finish(JsonObject result) {
        long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - job.submitted);
        job = null;
        if (result.has("error") || result.has("question")) {
            String message = Input.string(result, result.has("error") ? "error" : "question", "Confira o pedido.");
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
        if (timings == null || !timings.has("model")) return "";
        String plan = timings.has("plan") ? " · prévia " + timings.get("plan").getAsInt() + " ms" : "";
        return "\nModelo " + timings.get("model").getAsInt() + " ms" + plan + " · total " + elapsed + " ms";
    }
}
