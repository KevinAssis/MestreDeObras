package dev.buildmcp;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import org.joml.Vector3d;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

final class Recovery {
    record Receipt(Map<String, Integer> recovered, Map<String, Integer> dropped, Map<String, Integer> unconfirmed) {}

    private final Map<ItemStack, Integer> stacks = new LinkedHashMap<>();

    void collect(BlockType block) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        var soft = gathering == null ? null : gathering.getSoft();
        int quantity = breaking == null ? 1 : breaking.getQuantity();
        if (quantity <= 0) return;
        String item = breaking != null ? breaking.getItemId() : soft != null ? soft.getItemId() : null;
        String dropList = breaking != null ? breaking.getDropListId() : soft != null ? soft.getDropListId() : null;
        for (ItemStack stack : BlockHarvestUtils.getDrops(block, quantity, item, dropList)) {
            if (!ItemStack.isEmpty(stack)) stacks.merge(stack.withQuantity(1), stack.getQuantity(), Math::addExact);
        }
    }

    Receipt deliver(BuildSession.Actor actor) {
        var recovered = new TreeMap<String, Integer>();
        var dropped = new TreeMap<String, Integer>();
        var unconfirmed = new TreeMap<String, Integer>();
        if (stacks.isEmpty()) return new Receipt(recovered, dropped, unconfirmed);

        var inventory = InventoryComponent.getCombined(actor.store(), actor.ref(),
            InventoryComponent.Storage.getComponentType(), InventoryComponent.Hotbar.getComponentType(),
            InventoryComponent.Backpack.getComponentType());
        var pos = new Vector3d(actor.user().getTransform().getPosition()).add(0, .4, 0);
        for (var entry : stacks.entrySet()) {
            var unit = entry.getKey();
            int maxStack = Math.max(1, unit.getItem().getMaxStack());
            for (int remaining = entry.getValue(); remaining > 0; remaining -= Math.min(remaining, maxStack)) {
                int amount = Math.min(remaining, maxStack);
                int pending = amount;
                try {
                    var stack = unit.withQuantity(amount);
                    var transaction = inventory.addItemStack(stack, false, false, true);
                    var remainder = transaction.getRemainder();
                    pending = ItemStack.isEmpty(remainder) ? 0 : remainder.getQuantity();
                    if (amount > pending) recovered.merge(unit.getItemId(), amount - pending, Integer::sum);
                    if (pending == 0) continue;
                    var entities = ItemComponent.generateItemDrops(actor.store(), java.util.List.of(remainder), pos, new Rotation3f());
                    int count = 0;
                    for (var ref : actor.store().addEntities(entities, AddReason.SPAWN)) {
                        if (ref != null && ref.isValid()) {
                            var item = actor.store().getComponent(ref, ItemComponent.getComponentType());
                            if (item != null) count += item.getItemStack().getQuantity();
                        }
                    }
                    if (count > 0) dropped.merge(unit.getItemId(), count, Integer::sum);
                    if (count < pending) unconfirmed.merge(unit.getItemId(), pending - count, Integer::sum);
                } catch (RuntimeException error) {
                    unconfirmed.merge(unit.getItemId(), pending, Integer::sum);
                    actor.world().getLogger().atWarning().withCause(error).log("Falha ao entregar materiais recuperados pelo Mestre de Obras");
                }
            }
        }
        return new Receipt(recovered, dropped, unconfirmed);
    }
}
