package dev.buildmcp;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import org.joml.Vector3d;
import org.joml.Vector3i;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

record PlayerSite(Vector3d direction, Point target, String face, Point ground) {
    static PlayerSite locate(BuildSession.Actor actor) {
        var feet = actor.user().getTransform().getPosition();
        var rotation = actor.user().getHeadRotation();
        var look = actor.store().getComponent(actor.ref(), TransformComponent.getComponentType()) != null
            && actor.store().getComponent(actor.ref(), HeadRotation.getComponentType()) != null
            ? TargetUtil.getLook(actor.ref(), actor.store()) : new Transform(feet, rotation);
        Vector3d direction = look.getDirection();
        var eye = look.getPosition();
        var chunks = actor.world().getChunkStore();
        var hit = TargetUtil.getTargetBlock(chunks, (block, fluid) -> block != 0,
            eye.x(), eye.y(), eye.z(), direction.x(), direction.y(), direction.z(), 32);
        var floor = TargetUtil.getTargetBlock(chunks, (block, fluid) -> block != 0,
            feet.x(), feet.y() + .02, feet.z(), 0, -1, 0, 3);
        Point target = loadedBlock(chunks, hit);
        return new PlayerSite(direction, target, target == null ? null : face(eye, direction, target),
            loadedBlock(chunks, floor));
    }

    private static String face(Vector3d eye, Vector3d direction, Point target) {
        double x = entry(eye.x(), direction.x(), target.x());
        double y = entry(eye.y(), direction.y(), target.y());
        double z = entry(eye.z(), direction.z(), target.z());
        double front = Math.max(x, Math.max(y, z));
        if (front < 0) return null;
        if (front == x) return direction.x() > 0 ? "-X" : "+X";
        if (front == y) return direction.y() > 0 ? "-Y" : "+Y";
        return direction.z() > 0 ? "-Z" : "+Z";
    }

    private static double entry(double origin, double velocity, int cell) {
        if (Math.abs(velocity) < 1e-9) return Double.NEGATIVE_INFINITY;
        return ((velocity > 0 ? cell : (double) cell + 1) - origin) / velocity;
    }

    private static Point loadedBlock(ChunkStore chunks, Vector3i point) {
        if (point == null || point.y < 0 || point.y >= ChunkUtil.HEIGHT) return null;
        var section = chunks.getChunkSectionReferenceAtBlock(point.x, point.y, point.z);
        if (section == null || !section.isValid()) return null;
        var blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
        if (blocks == null || blocks.get(point.x, point.y, point.z) == 0) return null;
        return new Point(point.x, point.y, point.z);
    }

    static Map<String, Object> describe(WorldBlocks world, Point point) {
        var block = world.get(point).block();
        var result = new LinkedHashMap<String, Object>();
        result.put("position", point.array());
        result.put("block", block.id() == 0 ? "air" : block.type().getId());
        result.put("yaw_degrees", RotationTuple.get(block.rotation()).yaw().getDegrees());
        if (WorldBlocks.roof(block.type())) result.put("roof", true);
        var type = block.type();
        if (type != null && type.isDoor()) result.put("kind", "door");
        else if (WorldBlocks.wood(type)) result.put("kind", "tree_wood");
        else if (WorldBlocks.leaves(type)) result.put("kind", "tree_leaves");
        else if (WorldBlocks.soil(type)) result.put("kind", "soil");
        return result;
    }

    static Map<String, Object> neighborhood(WorldBlocks world, Point center) {
        var counts = new HashMap<String, Integer>();
        int sampled = 0;
        int air = 0;
        for (int dy = -1; dy <= 1; dy++) {
            int y = center.y() + dy;
            if (y < 0 || y >= ChunkUtil.HEIGHT) continue;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    WorldBlocks.Cell cell;
                    try {
                        cell = world.get(center.plus(dx, dy, dz));
                    } catch (IllegalArgumentException unloaded) {
                        continue;
                    }
                    sampled++;
                    var block = cell.block();
                    if (block.id() == 0) air++;
                    else if (block.type() != null) counts.merge(block.type().getId(), 1, Integer::sum);
                }
            }
        }
        var common = new LinkedHashMap<String, Integer>();
        counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
            .thenComparing(Map.Entry.comparingByKey())).limit(4).forEach(entry -> common.put(entry.getKey(), entry.getValue()));
        return Map.of("sampled", sampled, "air", air, "blocks", common);
    }
}
