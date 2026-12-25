package dev.buildmcp;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class Materials {
    private record Slot(ItemContainer container, short index, ItemStack stack) {}
    record Debit(ItemContainer container, short index, ItemStack before, int quantity) {
        boolean take() {
            return container.removeItemStackFromSlot(index, before, quantity).succeeded();
        }

        boolean restore() {
            return container.setItemStackForSlot(index, before).succeeded();
        }
    }

    private final List<Slot> slots = new ArrayList<>();
    private final Map<String, Integer> available = new TreeMap<>();

    Materials(Store<EntityStore> store, Ref<EntityStore> ref) {
        for (var type : List.of(InventoryComponent.Hotbar.getComponentType(), InventoryComponent.Storage.getComponentType(),
                InventoryComponent.Backpack.getComponentType(), InventoryComponent.Utility.getComponentType())) {
            var component = store.getComponent(ref, type);
            if (component == null) continue;
            var container = component.getInventory();
            for (short i = 0; i < container.getCapacity(); i++) {
                ItemStack stack = container.getItemStack(i);
                if (ItemStack.isEmpty(stack)) continue;
                slots.add(new Slot(container, i, stack));
                available.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
            }
        }
    }

    List<Map<String, Object>> report(Map<String, Integer> required) {
        return required.entrySet().stream().map(entry -> {
            int count = available.getOrDefault(entry.getKey(), 0);
            return Map.<String, Object>of("item", entry.getKey(), "required", entry.getValue(), "available", count,
                "missing", Math.max(0, entry.getValue() - count));
        }).toList();
    }

    boolean enough(Map<String, Integer> required) {
        return required.entrySet().stream().allMatch(entry -> available.getOrDefault(entry.getKey(), 0) >= entry.getValue());
    }

    List<Debit> reserve(Map<String, Integer> required) {
        Map<String, Integer> remaining = new TreeMap<>(required);
        var debits = new ArrayList<Debit>();
        for (Slot slot : slots) {
            String item = slot.stack.getItemId();
            int take = Math.min(remaining.getOrDefault(item, 0), slot.stack.getQuantity());
            if (take == 0) continue;
            debits.add(new Debit(slot.container, slot.index, slot.stack, take));
            remaining.put(item, remaining.get(item) - take);
        }
        return debits;
    }
}
