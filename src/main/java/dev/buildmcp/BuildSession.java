package dev.buildmcp;

import com.google.gson.JsonObject;
import com.hypixel.hytale.builtin.buildertools.BuilderToolsPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3i;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static dev.buildmcp.WorldBlocks.Block;
import static dev.buildmcp.WorldBlocks.Cell;

final class BuildSession {
    private static final int MAX_EDITS = 8192;
    private static final long PLAN_LIFETIME = Duration.ofMinutes(5).toNanos();
    private static final Set<String> OPS = Set.of("place", "box", "walls", "remove", "remove_walls", "replace",
        "sphere", "cylinder", "pyramid", "line", "formula", "heightmap", "cabin", "tower", "bridge", "stairs", "copy", "scale",
        "remove_wall", "lower_floor", "corners", "replace_roof", "align_roof");

    private record Change(Point point, Block before, Block after) {}
    private record Edit(World world, List<Change> changes) {}
    private record Plan(String id, long created, World world, boolean creative, Box bounds, Box source,
                        Map<Point, Cell> observed, List<Change> changes, Map<String, Integer> need, int blocked) {}

    private final ArrayDeque<Edit> history = new ArrayDeque<>();
    private Plan pending;

    record Actor(World world, PlayerRef user, Store<EntityStore> store, Ref<EntityStore> ref, Player player) {
        boolean creative() { return player.getGameMode() == GameMode.Creative; }

        Point position() {
            var p = user.getTransform().getPosition();
            return new Point((int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()));
        }

        Point origin() {
            var forward = Transform.getDirection(0, user.getHeadRotation().yaw());
            return position().plus((int) Math.round(forward.x() * 3), 0, (int) Math.round(forward.z() * 3));
        }

        Box selection() {
            if (!creative() || BuilderToolsPlugin.get() == null) return null;
            var selection = BuilderToolsPlugin.get().getBuilderState(player, user).getSelection();
            if (selection == null || !selection.hasSelectionBounds()) return null;
            var min = selection.getSelectionMin();
            var max = selection.getSelectionMax();
            return Box.between(new Point(min.x, min.y, min.z), new Point(max.x, max.y, max.z));
        }
    }

    Object dispatch(String tool, JsonObject input, Actor actor) {
        return switch (tool) {
            case "context" -> {
                Input.fields(input, Set.of());
                var result = new LinkedHashMap<String, Object>();
                result.put("world", actor.world.getName());
                result.put("mode", actor.player.getGameMode().name());
                result.put("position", actor.position().array());
                result.put("default_origin", actor.origin().array());
                var site = PlayerSite.locate(actor);
                var world = new WorldBlocks(actor.world);
                var direction = site.direction();
                result.put("look_direction", new double[]{direction.x(), direction.y(), direction.z()});
                if (site.target() != null) {
                    var target = PlayerSite.describe(world, site.target());
                    if (site.face() != null) target.put("face", site.face());
                    result.put("target", target);
                }
                if (site.ground() != null) result.put("ground", PlayerSite.describe(world, site.ground()));
                Box selection = actor.selection();
                if (selection != null) result.put("selection", bounds(selection));
                yield result;
            }
            case "blocks" -> search(input, actor);
            case "inspect" -> inspect(input, actor);
            case "plan" -> plan(input, actor);
            case "apply" -> apply(input, actor);
            case "undo" -> undo(input, actor);
            case "native" -> NativeTools.call(input, actor);
            default -> throw new IllegalArgumentException("Ferramenta desconhecida: " + tool);
        };
    }

    private static Object search(JsonObject input, Actor actor) {
        Input.fields(input, Set.of("query"));
        String query = Input.string(input, "query", "").strip().toLowerCase(java.util.Locale.ROOT);
        if (query.length() < 2 || query.length() > 80) throw new IllegalArgumentException("query deve ter entre 2 e 80 caracteres.");
        var blocks = new WorldBlocks(actor.world);
        return BlockType.getAssetMap().getAssetMap().values().stream()
            .filter(block -> block.getId().toLowerCase(java.util.Locale.ROOT).contains(query) && !block.isUnknown())
            .sorted(java.util.Comparator.comparingInt((BlockType block) -> block.getId().equalsIgnoreCase(query) ? 0 : 1)
                .thenComparing(BlockType::getId))
            .limit(30).map(block -> {
                int id = BlockType.getAssetMap().getIndex(block.getId());
                var item = block.getItem();
                return Map.of("block", block.getId(), "simple", blocks.simple(new Block(id, 0)),
                    "item", item == null ? "" : item.getId());
            }).toList();
    }

    private static Object inspect(JsonObject input, Actor actor) {
        Input.fields(input, Set.of("from", "to", "at", "size"));
        Box area = area(input, actor);
        area.validate(actor.position(), ChunkUtil.HEIGHT);
        var world = new WorldBlocks(actor.world);
        Map<String, Integer> counts = new HashMap<>();
        area.each(p -> {
            Cell cell = world.get(p);
            BlockType type = cell.block().type();
            counts.merge(cell.block().id() == 0 ? "air" : type == null ? "unknown" : type.getId(), 1, Integer::sum);
        });
        var common = counts.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(20).map(e -> Map.of("block", e.getKey(), "count", e.getValue())).toList();
        return Map.of("bounds", bounds(area), "blocks", common, "distinct", counts.size());
    }

    private Object plan(JsonObject input, Actor actor) {
        String op = Input.string(input, "op", "");
        if (!OPS.contains(op)) throw new IllegalArgumentException("Operação inválida: " + op);
        var builder = new Planner(actor);
        Box source = null;
        Box target;
        if (Set.of("remove_wall", "lower_floor", "corners", "replace_roof", "align_roof").contains(op)) {
            target = contextual(op, input, builder);
        } else if (op.equals("copy") || op.equals("scale")) {
            Input.fields(input, op.equals("copy") ? Set.of("op", "from", "to", "at", "overwrite")
                : Set.of("op", "from", "to", "at", "size", "overwrite"));
            source = selection(input, actor);
            source.validate(actor.position(), ChunkUtil.HEIGHT);
            boolean inPlace = op.equals("scale") && !input.has("at");
            Point origin = inPlace ? source.min() : requiredPoint(input, "at");
            Point size = op.equals("copy") ? source.size() : requiredPoint(input, "size");
            target = Box.sized(origin, size);
            target.validate(actor.position(), ChunkUtil.HEIGHT);
            builder.transform(source, target, inPlace, Input.flag(input, "overwrite"));
        } else {
            var fields = new java.util.HashSet<>(Set.of("op", "from", "to", "at", "size"));
            boolean erase = op.equals("remove") || op.equals("remove_walls");
            boolean replace = op.equals("replace");
            boolean formula = op.equals("formula") || op.equals("heightmap");
            if (op.equals("place")) fields = new java.util.HashSet<>(Set.of("op", "at"));
            if (op.equals("line")) fields = new java.util.HashSet<>(Set.of("op", "from", "to"));
            if (!erase) fields.add("block");
            if (!erase && !replace) fields.add("overwrite");
            if (erase || replace) fields.add("match");
            if (Set.of("box", "sphere", "cylinder", "pyramid", "formula", "heightmap").contains(op)) fields.add("hollow");
            if (Set.of("cabin", "bridge", "tower").contains(op)) fields.add("accent");
            if (formula) fields.add("expression");
            if (!op.equals("line")) {
                fields.add("reference");
                fields.add("expected_anchor");
            }
            Input.fields(input, fields);
            input = withReference(input, actor);
            Point start = Input.point(input, "from", null);
            Point end = Input.point(input, "to", null);
            target = switch (op) {
                case "place" -> Box.sized(Input.point(input, "at", actor.origin()), new Point(1, 1, 1));
                case "line" -> Box.between(requiredPoint(input, "from"), requiredPoint(input, "to"));
                case "remove", "remove_walls", "replace" ->
                    input.has("at") || input.has("size") ? area(input, actor) : selection(input, actor);
                default -> area(input, actor);
            };
            target.validate(actor.position(), ChunkUtil.HEIGHT);
            Block main = erase ? Block.AIR : material(input, "block", null, builder.world);
            Block accent = material(input, "accent", main, builder.world);
            String match = Input.string(input, "match", null);
            if (replace && match == null && input.has("reference")) {
                Block referenced = builder.get(target.min()).block();
                match = referenced.id() == 0 ? "air" : referenced.type().getId();
            }
            if (replace && match == null) throw new IllegalArgumentException("replace precisa de match ou reference.");
            Integer matchId = match == null ? null : WorldBlocks.id(match);
            boolean overwrite = erase || replace || Input.flag(input, "overwrite");
            Formula expression = formula ? Formula.parse(Input.string(input, "expression", null)) : null;
            Shapes.draw(op, target, start, end, Input.flag(input, "hollow"), expression, (point, role) -> {
                int previous = builder.get(point).block().id();
                Block after = role == Shapes.ACCENT ? accent : main;
                if (previous != after.id() && (matchId == null || previous == matchId)) {
                    builder.put(point, after, overwrite);
                }
            });
        }

        var materials = new Materials(actor.store, actor.ref);
        var changes = List.copyOf(builder.changes);
        var need = Map.copyOf(builder.need);
        String id = UUID.randomUUID().toString();
        var summary = new LinkedHashMap<String, Object>();
        summary.put("plan_id", id);
        summary.put("bounds", bounds(target));
        if (source != null) summary.put("source", bounds(source));
        summary.put("changed", changes.size());
        summary.put("blocked", builder.blocked);
        if (op.equals("align_roof")) summary.put("without_rotation_consensus", builder.withoutRotationConsensus);
        summary.put("mode", actor.player.getGameMode().name());
        var bill = materials.report(need);
        summary.put("materials", bill);
        summary.put("missing_materials", bill.stream()
            .filter(item -> (int) item.get("missing") > 0 && !actor.creative())
            .map(item -> Map.of("item", item.get("item"), "quantity", item.get("missing"))).toList());
        summary.put("recovery", actor.creative() ? "none" : "inventory_or_drop");
        boolean enough = actor.creative() || materials.enough(need);
        summary.put("can_apply", !changes.isEmpty() && builder.blocked == 0 && enough);
        summary.put("reason", builder.blocked > 0 ? "occupied" : changes.isEmpty() ? "no_changes" : enough ? "ready" : "missing_materials");
        pending = new Plan(id, System.nanoTime(), actor.world, actor.creative(), target, source,
            Map.copyOf(builder.observed), changes, need, builder.blocked);
        return summary;
    }

    private static Box contextual(String op, JsonObject input, Planner builder) {
        Actor actor = builder.actor;
        return switch (op) {
            case "lower_floor" -> {
                Input.fields(input, Set.of("op", "at", "size", "expected_anchor"));
                Point size = Input.point(input, "size", new Point(1, 1, 1));
                if (size.y() != 1) throw new IllegalArgumentException("lower_floor remove uma camada. Use size com altura 1.");
                Point at = Input.point(input, "at", null);
                if (at == null) {
                    Point ground = sitePoint(actor, "ground");
                    confirmAnchor(input, ground);
                    at = ground.plus(-(size.x() - 1) / 2, 0, -(size.z() - 1) / 2);
                }
                Box floor = Box.sized(at, size);
                floor.validate(actor.position(), ChunkUtil.HEIGHT);
                floor.each(point -> builder.put(point, Block.AIR, true));
                yield floor;
            }
            case "corners" -> {
                Input.fields(input, Set.of("op", "from", "to", "at", "size", "block"));
                Box structure = explicitArea(input) ? area(input, actor) : selection(input, actor);
                structure.validate(actor.position(), ChunkUtil.HEIGHT);
                if (structure.size().x() < 2 || structure.size().z() < 2) {
                    throw new IllegalArgumentException("Selecione uma construção com quatro cantos distintos.");
                }
                Block column = material(input, "block", null, builder.world);
                structure.each(point -> {
                    if ((point.x() == structure.min().x() || point.x() == structure.max().x())
                        && (point.z() == structure.min().z() || point.z() == structure.max().z())) {
                        Block current = builder.get(point).block();
                        if (current.id() != 0 && !WorldBlocks.roof(current.type())) builder.put(point, column, true);
                    }
                });
                yield structure;
            }
            case "remove_wall" -> {
                Input.fields(input, Set.of("op", "from", "to", "at", "size", "expected_anchor"));
                if (explicitArea(input)) {
                    Box wall = area(input, actor);
                    wall.validate(actor.position(), ChunkUtil.HEIGHT);
                    if (wall.size().x() != 1 && wall.size().z() != 1) {
                        throw new IllegalArgumentException("A parede precisa ter espessura 1 em X ou Z.");
                    }
                    wall.each(point -> builder.put(point, Block.AIR, true));
                    yield wall;
                }
                var site = PlayerSite.locate(actor);
                if (site.target() == null) throw new IllegalArgumentException("Nenhum bloco na mira. Aponte para a parede.");
                if (site.face() == null || site.face().endsWith("Y")) {
                    throw new IllegalArgumentException("Mire na lateral da parede ou demarque sua área.");
                }
                confirmAnchor(input, site.target());
                var points = SiteEdits.wall(site.target(), builder::get, site.face().endsWith("X"));
                Box wall = SiteEdits.bounds(points);
                wall.validate(actor.position(), ChunkUtil.HEIGHT);
                points.forEach(point -> builder.put(point, Block.AIR, true));
                yield wall;
            }
            case "replace_roof", "align_roof" -> roof(op, input, builder);
            default -> throw new IllegalArgumentException("Operação contextual inválida: " + op);
        };
    }

    private static Box roof(String op, JsonObject input, Planner builder) {
        boolean replacing = op.equals("replace_roof");
        Input.fields(input, replacing ? Set.of("op", "from", "to", "reference", "block", "match", "expected_anchor")
            : Set.of("op", "from", "to", "reference", "expected_anchor"));
        var points = new ArrayList<Point>();
        Box bounds;
        String ref = Input.string(input, "reference", "look");
        if (!ref.equals("look") && !ref.equals("selection")) throw new IllegalArgumentException("Use reference look ou selection.");
        if (explicitArea(input) || ref.equals("selection")) {
            bounds = selection(input, builder.actor);
            bounds.validate(builder.actor.position(), ChunkUtil.HEIGHT);
            bounds.each(point -> {
                if (WorldBlocks.roof(builder.get(point).block().type())) points.add(point);
            });
        } else {
            var aimed = sitePoint(builder.actor, "look");
            confirmAnchor(input, aimed);
            points.addAll(SiteEdits.roof(aimed, builder::get));
            bounds = SiteEdits.bounds(points);
            bounds.validate(builder.actor.position(), ChunkUtil.HEIGHT);
        }
        if (!replacing) {
            for (Point point : points) {
                Block before = builder.get(point).block();
                Integer rotation = SiteEdits.correctedRotation(point, before, builder::get);
                if (rotation == null) builder.withoutRotationConsensus++;
                else builder.put(point, new Block(before.id(), rotation), true);
            }
            return bounds;
        }

        Block destination = material(input, "block", null, builder.world);
        if (!WorldBlocks.roof(destination.type()) || destination.type().isState()) {
            throw new IllegalArgumentException("Use o ID base de um bloco de telhado como destino.");
        }
        String match = Input.string(input, "match", null);
        Set<String> families = new java.util.LinkedHashSet<>();
        for (Point point : points) families.add(WorldBlocks.roofFamily(builder.get(point).block()));
        String family;
        if (match != null) {
            Block old = new Block(WorldBlocks.id(match), 0);
            if (!WorldBlocks.roof(old.type())) throw new IllegalArgumentException("match precisa ser um bloco de telhado.");
            family = WorldBlocks.roofFamily(old);
        } else if (families.size() == 1) {
            family = families.iterator().next();
        } else {
            throw new IllegalArgumentException("Informe o telhado de origem em match. Tipos encontrados: " + families);
        }
        for (Point point : points) {
            Block before = builder.get(point).block();
            if (WorldBlocks.roofFamily(before).equals(family)) {
                builder.put(point, WorldBlocks.retextureRoof(before, destination), true);
            }
        }
        return bounds;
    }

    private static boolean explicitArea(JsonObject input) {
        return input.has("at") || input.has("size") || input.has("from") || input.has("to");
    }

    private static JsonObject withReference(JsonObject input, Actor actor) {
        if (!input.has("reference")) return input;
        if (input.has("at") || input.has("from") || input.has("to")) {
            throw new IllegalArgumentException("Use reference ou coordenadas explícitas.");
        }
        var anchored = input.deepCopy();
        var point = sitePoint(actor, Input.string(input, "reference", ""));
        confirmAnchor(input, point);
        anchored.add("at", new com.google.gson.Gson().toJsonTree(point.array()));
        return anchored;
    }

    private static void confirmAnchor(JsonObject input, Point found) {
        Point expected = Input.point(input, "expected_anchor", null);
        if (expected != null && !expected.equals(found)) {
            throw new IllegalArgumentException("O bloco de referência mudou. Consulte context e gere outra prévia.");
        }
    }

    private static Point sitePoint(Actor actor, String reference) {
        var site = PlayerSite.locate(actor);
        return switch (reference) {
            case "look" -> {
                if (site.target() == null) throw new IllegalArgumentException("Nenhum bloco na mira. Aponte para o alvo.");
                yield site.target();
            }
            case "ground" -> {
                if (site.ground() == null) throw new IllegalArgumentException("Nenhum piso foi encontrado logo abaixo do jogador.");
                yield site.ground();
            }
            default -> throw new IllegalArgumentException("reference deve ser look ou ground.");
        };
    }

    private static final class Planner {
        final Actor actor;
        final WorldBlocks world;
        final Map<Point, Cell> observed = new HashMap<>();
        final List<Change> changes = new ArrayList<>();
        final Map<String, Integer> need = new TreeMap<>();
        int blocked;
        int withoutRotationConsensus;

        Planner(Actor actor) {
            this.actor = actor;
            world = new WorldBlocks(actor.world);
        }

        Cell get(Point point) { return observed.computeIfAbsent(point, world::get); }

        void put(Point point, Block after, boolean overwrite) {
            Cell before = get(point);
            if (before.block().equals(after)) return;
            if (before.special()) throw new IllegalArgumentException("Bloco composto, com estado ou fluido em " + point + ".");
            if (!overwrite && before.block().id() != 0) {
                blocked++;
                return;
            }
            if (changes.size() == MAX_EDITS) throw new IllegalArgumentException("A edição excede 8192 alterações. Divida a área.");
            if (!world.simple(after)) throw new IllegalArgumentException("Variante incompatível em " + point + ".");
            if (after.id() != 0 && after.id() != before.block().id()) {
                var item = after.type().getItem();
                if (item == null) {
                    if (!actor.creative()) throw new IllegalArgumentException(after.type().getId() + " não tem item consumível.");
                } else {
                    need.merge(item.getId(), 1, Integer::sum);
                }
            }
            changes.add(new Change(point, before.block(), after));
        }

        void transform(Box source, Box target, boolean inPlace, boolean overwrite) {
            source.each(point -> {
                if (get(point).special()) throw new IllegalArgumentException("A origem inclui bloco composto, com estado ou fluido em " + point + ".");
            });
            Point old = source.size();
            Point size = target.size();
            target.each(point -> {
                Point sample = source.min().plus(
                    sample(point.x() - target.min().x(), old.x(), size.x()),
                    sample(point.y() - target.min().y(), old.y(), size.y()),
                    sample(point.z() - target.min().z(), old.z(), size.z()));
                Block after = get(sample).block();
                boolean inside = inPlace && source.contains(point);
                if (after.id() != 0 || inside) put(point, after, overwrite || inside);
            });
            if (inPlace) source.each(point -> {
                if (!target.contains(point)) put(point, Block.AIR, true);
            });
        }

        private static int sample(int index, int previous, int size) {
            return (2 * index + 1) * previous / (2 * size);
        }
    }

    private Object apply(JsonObject input, Actor actor) {
        Input.fields(input, Set.of("plan_id"));
        String id = Input.string(input, "plan_id", "");
        Plan plan = pending;
        if (plan == null || !plan.id.equals(id) || System.nanoTime() - plan.created > PLAN_LIFETIME) {
            throw new IllegalArgumentException("Plano ausente ou vencido. Gere outra prévia.");
        }
        if (plan.world != actor.world || plan.creative != actor.creative()) {
            throw new IllegalArgumentException("Mundo ou modo mudou. Gere outra prévia.");
        }
        if (plan.blocked > 0 || plan.changes.isEmpty()) throw new IllegalArgumentException("O plano contém obstáculos ou nenhuma alteração.");
        plan.bounds.validate(actor.position(), ChunkUtil.HEIGHT);
        if (plan.source != null) plan.source.validate(actor.position(), ChunkUtil.HEIGHT);
        var world = new WorldBlocks(actor.world);
        validateObserved(plan, world);
        var materials = new Materials(actor.store, actor.ref);
        if (!actor.creative()) {
            if (!materials.enough(plan.need)) {
                return Map.of("error", "missing_materials", "materials", materials.report(plan.need));
            }
            for (Change change : plan.changes) checkAdventurePermission(actor, change);
            if (actor.creative() != plan.creative || actor.player.getGameMode() != GameMode.Adventure) {
                throw new IllegalArgumentException("O modo de jogo mudou durante a validação.");
            }
            validateObserved(plan, new WorldBlocks(actor.world));
            materials = new Materials(actor.store, actor.ref);
            if (!materials.enough(plan.need)) {
                return Map.of("error", "missing_materials", "materials", materials.report(plan.need));
            }
        }

        var recovery = new Recovery();
        if (!plan.creative) {
            for (Change change : plan.changes) {
                if (breaksBlock(change)) recovery.collect(change.before().type());
            }
        }
        pending = null;
        var debit = actor.creative() ? List.<Materials.Debit>of() : materials.reserve(plan.need);
        commit(new WorldBlocks(actor.world), plan.changes, debit);
        if (actor.creative()) {
            history.push(new Edit(actor.world, plan.changes));
            if (history.size() > 8) history.removeLast();
        }
        var receipt = recovery.deliver(actor);
        return Map.of("status", "applied", "changed", plan.changes.size(),
            "consumed", plan.creative ? Map.of() : plan.need, "recovered", receipt.recovered(),
            "dropped", receipt.dropped(), "recovery_unconfirmed", receipt.unconfirmed());
    }

    private static void validateObserved(Plan plan, WorldBlocks world) {
        for (var observation : plan.observed.entrySet()) {
            if (!world.get(observation.getKey()).equals(observation.getValue())) {
                throw new IllegalArgumentException("A área mudou em " + observation.getKey() + ". Gere outra prévia.");
            }
        }
    }

    private static boolean breaksBlock(Change change) {
        return change.before().id() != 0 && change.before().id() != change.after().id();
    }

    private static void checkAdventurePermission(Actor actor, Change change) {
        Point p = change.point();
        var target = new Vector3i(p.x(), p.y(), p.z());
        var chunks = actor.world.getChunkStore();
        if (breaksBlock(change)) {
            var hand = InventoryComponent.getItemInHand(actor.store, actor.ref);
            var event = new BreakBlockEvent(chunks, hand, new Vector3i(target), change.before().type());
            actor.store.invoke(actor.ref, event);
            if (event.isCancelled() || !target.equals(event.getTargetBlock())) denied(p);
        }
        if (change.after().id() != 0) {
            var event = new PlaceBlockEvent(chunks, new ItemStack(change.after().type().getItem().getId()),
                new Vector3i(target), RotationTuple.get(change.after().rotation()));
            actor.store.invoke(actor.ref, event);
            if (event.isCancelled() || !target.equals(event.getTargetBlock())
                || event.getRotation().index() != change.after().rotation()) denied(p);
        }
    }

    private static void denied(Point p) {
        throw new IllegalArgumentException("O servidor impediu a edição em " + p + ".");
    }

    private Object undo(JsonObject input, Actor actor) {
        Input.fields(input, Set.of());
        if (!actor.creative()) throw new IllegalArgumentException("undo só está disponível no Criativo.");
        Edit edit = history.peek();
        if (edit == null || edit.world != actor.world) {
            throw new IllegalArgumentException("Nenhuma edição criativa do MCP para desfazer neste mundo.");
        }
        var world = new WorldBlocks(actor.world);
        var reverse = new ArrayList<Change>(edit.changes.size());
        for (Change change : edit.changes.reversed()) {
            var point = change.point();
            new Box(point, point).validate(actor.position(), ChunkUtil.HEIGHT);
            Cell current = world.get(point);
            if (!current.block().equals(change.after()) || current.special()) {
                throw new IllegalArgumentException("A área mudou em " + point + ". Não foi possível desfazer.");
            }
            reverse.add(new Change(point, change.after(), change.before()));
        }
        commit(world, reverse, List.of());
        history.pop();
        return Map.of("status", "undone", "changed", reverse.size());
    }

    private static void commit(WorldBlocks world, List<Change> changes, List<Materials.Debit> debit) {
        var taken = new ArrayList<Materials.Debit>();
        var applied = new ArrayList<Change>();
        try {
            for (Materials.Debit entry : debit) {
                if (!entry.take()) throw new IllegalStateException("Falha ao debitar o inventário.");
                taken.add(entry);
            }
            for (Change change : changes) {
                applied.add(change);
                if (!world.set(change.point(), change.after())) throw new IllegalStateException("Falha ao editar " + change.point());
            }
        } catch (RuntimeException failure) {
            boolean restored = true;
            for (Change change : applied.reversed()) {
                try {
                    if (!world.get(change.point()).block().equals(change.before())) {
                        restored &= world.set(change.point(), change.before());
                    }
                } catch (RuntimeException ex) {
                    failure.addSuppressed(ex);
                    restored = false;
                }
            }
            if (restored) {
                for (Materials.Debit entry : taken.reversed()) {
                    try {
                        restored &= entry.restore();
                    } catch (RuntimeException ex) {
                        failure.addSuppressed(ex);
                        restored = false;
                    }
                }
            }
            if (!restored) throw new IllegalStateException("A edição falhou e a reversão foi incompleta. Verifique o mundo e o inventário.", failure);
            throw new IllegalArgumentException("Edição cancelada e revertida: " + failure.getMessage(), failure);
        }
    }

    private static Block material(JsonObject input, String field, Block fallback, WorldBlocks world) {
        String key = Input.string(input, field, null);
        if (key == null && fallback != null) return fallback;
        if (key == null) throw new IllegalArgumentException("Informe " + field + " com o ID de um bloco.");
        var block = new Block(WorldBlocks.id(key), 0);
        if (block.id() == 0) throw new IllegalArgumentException("Para apagar, use remove, remove_walls ou replace com match.");
        if (!world.simple(block)) throw new IllegalArgumentException("O bloco exige ferramentas nativas: " + key);
        return block;
    }

    private static Box area(JsonObject input, Actor actor) {
        if (input.has("from") || input.has("to")) {
            if (input.has("at") || input.has("size")) throw new IllegalArgumentException("Use from/to ou at/size.");
            return selection(input, actor);
        }
        if (input.has("at") || input.has("size")) {
            return Box.sized(Input.point(input, "at", actor.origin()), Input.point(input, "size", new Point(1, 1, 1)));
        }
        Box selection = actor.selection();
        return selection != null ? selection : Box.sized(actor.origin(), new Point(1, 1, 1));
    }

    private static Box selection(JsonObject input, Actor actor) {
        if (input.has("from") || input.has("to")) {
            return Box.between(requiredPoint(input, "from"), requiredPoint(input, "to"));
        }
        Box selection = actor.selection();
        if (selection == null) throw new IllegalArgumentException("Informe from e to ou faça uma seleção nativa no Criativo.");
        return selection;
    }

    private static Point requiredPoint(JsonObject input, String key) {
        Point result = Input.point(input, key, null);
        if (result == null) throw new IllegalArgumentException("Informe " + key + " como [x,y,z].");
        return result;
    }

    private static Map<String, Object> bounds(Box box) {
        return Map.of("from", box.min().array(), "to", box.max().array(), "size", box.size().array());
    }
}
