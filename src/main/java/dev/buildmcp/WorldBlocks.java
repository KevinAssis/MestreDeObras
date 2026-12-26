package dev.buildmcp;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class WorldBlocks {
    record Block(int id, int rotation) {
        static final Block AIR = new Block(0, 0);
        BlockType type() { return id == 0 ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(id); }
    }

    record Cell(Block block, boolean special, int filler, boolean occupiedByData) {
        Point base(Point point) {
            return filler == 0 ? point : point.plus(-FillerBlockUtil.unpackX(filler), -FillerBlockUtil.unpackY(filler),
                -FillerBlockUtil.unpackZ(filler));
        }
    }
    private record Section(Ref<ChunkStore> ref, BlockSection blocks, FluidSection fluids, BlockComponentSection components) {}

    private final ChunkStore chunks;
    private final Map<Point, Section> sections = new HashMap<>();
    private final Map<Block, Boolean> simple = new HashMap<>();

    WorldBlocks(World world) { chunks = world.getChunkStore(); }

    static int id(String name) {
        if (name.equalsIgnoreCase("air") || name.equalsIgnoreCase("empty")) return 0;
        int id = BlockType.getAssetMap().getIndex(name);
        if (id < 0 || BlockType.getAssetMap().getAsset(id) == null || BlockType.getAssetMap().getAsset(id).isUnknown()) {
            throw new IllegalArgumentException("Bloco desconhecido: " + name + ". Use blocks para encontrar o ID.");
        }
        return id;
    }

    Cell get(Point p) {
        Section section = section(p);
        int index = ChunkUtil.indexBlock(p.x(), p.y(), p.z());
        var block = new Block(section.blocks.get(p.x(), p.y(), p.z()), section.blocks.getRotationIndex(index));
        int filler = section.blocks.getFiller(index);
        boolean data = (section.fluids != null && section.fluids.getFluidId(index) != 0)
            || (section.components != null && section.components.hasBlockComponents(index));
        return new Cell(block, filler != 0 || data || !simple(block), filler, data);
    }

    static List<Point> footprint(Point base, Block block) {
        var asset = BlockBoundingBoxes.getAssetMap().getAsset(block.type().getHitboxTypeIndex());
        var boxes = asset == null ? null : asset.get(block.rotation());
        if (boxes == null) throw new IllegalArgumentException("Não foi possível identificar o contorno do bloco.");
        var parts = new ArrayList<Point>();
        FillerBlockUtil.forEachFillerBlock(boxes, (x, y, z) -> {
            if (x != 0 || y != 0 || z != 0) parts.add(base.plus(x, y, z));
        });
        return List.copyOf(parts);
    }

    static boolean tagged(BlockType type, String key) {
        int tag = AssetRegistry.getTagIndex(key);
        return type != null && tag >= 0 && type.hasTag(tag);
    }

    static boolean soil(BlockType type) {
        return type != null && (type.getId().startsWith("Soil_") || tagged(type, "Type=Soil"));
    }

    static boolean trunk(BlockType type) {
        return type != null && (tagged(type, "Type=Trunk")
            || (type.getId().startsWith("Wood_") && type.getId().endsWith("_Trunk")));
    }

    static boolean wood(BlockType type) {
        return type != null && (trunk(type) || tagged(type, "Type=Branch") || tagged(type, "SubType=Branch")
            || (type.getId().startsWith("Wood_") && type.getId().contains("_Branch_")));
    }

    static boolean leaves(BlockType type) {
        return type != null && ("Leaves".equals(type.getGroup()) || tagged(type, "Family=Leaves"));
    }

    boolean simple(Block block) {
        return simple.computeIfAbsent(block, value -> {
            if (value.id == 0) return true;
            var type = value.type();
            if (type == null || type.isUnknown()
                || (!roof(type) && type.getRailConfig(value.rotation) == null && (type.isState() || type.getState() != null))
                || type.getBlockEntity() != null || type.isDoor() || type.getBench() != null) return false;
            var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
            if (boxes == null || boxes.get(value.rotation) == null) return false;
            var bounds = boxes.get(value.rotation).getBoundingBox();
            return bounds != null && bounds.min.x >= 0 && bounds.min.y >= 0 && bounds.min.z >= 0
                && bounds.max.x <= 1 && bounds.max.y <= 1 && bounds.max.z <= 1;
        });
    }

    static boolean roof(BlockType type) {
        if (type == null) return false;
        var group = type.getGroup();
        return group != null && (group.equalsIgnoreCase("Roof") || group.startsWith("Roof_"));
    }

    static String roofFamily(Block block) {
        String root = block.type().getDefaultStateKey();
        return root == null ? block.type().getId() : root;
    }

    static Block retextureRoof(Block before, Block destination) {
        BlockType base = destination.type();
        String shape = before.type().getCurrentInteractionState();
        if (shape == null && before.type().isState()) {
            var beforeBase = BlockType.getAssetMap().getAsset(roofFamily(before));
            if (beforeBase != null) shape = beforeBase.getStateForBlock(before.type());
            if (shape == null) throw new IllegalArgumentException("Variante de telhado desconhecida: " + before.type().getId());
        }
        if (shape != null && !shape.equals("default")) {
            base = base.getBlockForState(shape);
            if (base == null) throw new IllegalArgumentException("O telhado de destino não oferece a variante " + shape + ".");
        }
        return new Block(id(base.getId()), before.rotation());
    }

    boolean set(Point p, Block block) {
        return BlockOperations.setBlock(chunks, section(p).ref, p.x(), p.y(), p.z(), block.id,
            block.type(), block.rotation, 0, 0);
    }

    private Section section(Point p) {
        return sections.computeIfAbsent(new Point(p.x() >> 5, p.y() >> 5, p.z() >> 5), ignored -> {
            var ref = chunks.getChunkSectionReferenceAtBlock(p.x(), p.y(), p.z());
            if (ref == null || !ref.isValid()) throw new IllegalArgumentException("Trecho descarregado em " + p + ". Aproxime-se.");
            var store = chunks.getStore();
            var blocks = store.getComponent(ref, BlockSection.getComponentType());
            if (blocks == null) throw new IllegalArgumentException("Trecho sem dados de blocos em " + p + ".");
            return new Section(ref, blocks, store.getComponent(ref, FluidSection.getComponentType()),
                store.getComponent(ref, BlockComponentSection.getComponentType()));
        });
    }
}
