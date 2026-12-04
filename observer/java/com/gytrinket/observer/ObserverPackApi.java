package com.gytrinket.observer;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.gytrinket.gytrinket.core.attribute.AttributeManager;
import com.gytrinket.gytrinket.core.shield.ShieldManager;
import com.gytrinket.gytrinket.storage.PlayerStoreUtils;
import com.gytrinket.gytrinket.storage.PlayerStoreManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.neoforged.fml.ModList;

import java.util.Map;
import java.util.TreeMap;

/** Pack-authoring diagnostics. All calls are dispatched onto the server thread by the HTTP host. */
final class ObserverPackApi {
    private static final Gson GSON = new Gson();

    private ObserverPackApi() {}

    private static ServerPlayer target(MinecraftServer server, Map<String, String> query) {
        String name = query.get("player");
        ServerPlayer player = name == null || name.isBlank()
                ? server.getPlayerList().getPlayers().stream().findFirst().orElse(null)
                : server.getPlayerList().getPlayerByName(name);
        if (player == null) throw new IllegalArgumentException("no matching online player");
        return player;
    }

    static String player(MinecraftServer server, Map<String, String> query) {
        ServerPlayer player = target(server, query);
        JsonObject out = new JsonObject();
        out.addProperty("name", player.getGameProfile().getName());
        out.addProperty("dimension", player.level().dimension().location().toString());
        out.addProperty("x", player.getX());
        out.addProperty("y", player.getY());
        out.addProperty("z", player.getZ());
        out.addProperty("canFly", player.getAbilities().mayfly);
        out.addProperty("flying", player.getAbilities().flying);
        out.addProperty("fallFlying", player.isFallFlying());
        out.addProperty("health", player.getHealth());
        out.addProperty("maxHealth", player.getMaxHealth());
        out.addProperty("vanillaMaxHealthBase", player.getAttribute(Attributes.MAX_HEALTH).getBaseValue());
        out.addProperty("movementSpeed", player.getAttributeValue(Attributes.MOVEMENT_SPEED));
        out.addProperty("armor", player.getAttributeValue(Attributes.ARMOR));
        out.addProperty("shield", ShieldManager.getCurrentShield(player.getUUID()));
        out.addProperty("shieldMax", ShieldManager.getMaxShield(player.getUUID()));
        out.addProperty("shieldEffectiveMax", ShieldManager.getEffectiveMaxShield(player.getUUID()));
        out.add("attributes", GSON.toJsonTree(new TreeMap<>(AttributeManager.getPlayerAttributes(player))));
        out.addProperty("persistentData", player.getPersistentData().toString());
        JsonArray inventory = new JsonArray();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (!stack.isEmpty()) {
                JsonObject entry = stack(stack);
                entry.addProperty("inventorySlot", i);
                inventory.add(entry);
            }
        }
        out.add("inventory", inventory);
        JsonArray effective = new JsonArray();
        PlayerStoreUtils.getAllEquippedStacks(player).forEach(item -> effective.add(stack(item)));
        out.add("effectiveEquipment", effective);
        JsonArray shields = new JsonArray();
        ShieldManager.getInstances(player.getUUID()).forEach(shield -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("item", shield.getItemId());
            entry.addProperty("type", shield.getShieldTypeName());
            entry.addProperty("current", shield.getCurrentShield());
            entry.addProperty("max", shield.getMaxShield());
            entry.addProperty("broken", shield.isBroken());
            entry.addProperty("cooldownProgress", shield.getCooldownProgress());
            entry.addProperty("maxCooldownTicks", shield.getMaxCooldown());
            shields.add(entry);
        });
        out.add("shieldInstances", shields);
        return out.toString();
    }

    private static JsonObject stack(ItemStack item) {
        JsonObject out = new JsonObject();
        out.addProperty("item", item.isEmpty() ? "minecraft:air" : BuiltInRegistries.ITEM.getKey(item.getItem()).toString());
        out.addProperty("count", item.getCount());
        return out;
    }

    static String recipes(MinecraftServer server, Map<String, String> query) {
        String id = query.get("id");
        String output = query.get("output");
        String prefix = query.getOrDefault("prefix", "");
        int limit = Math.max(1, Math.min(200, Integer.parseInt(query.getOrDefault("limit", "50"))));
        JsonObject out = new JsonObject();
        JsonArray entries = new JsonArray();
        int matched = 0;
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            if (id != null && !holder.id().toString().equals(id)) continue;
            if (!holder.id().toString().startsWith(prefix)) continue;
            ItemStack result = holder.value().getResultItem(server.registryAccess());
            if (output != null && !BuiltInRegistries.ITEM.getKey(result.getItem()).toString().equals(output)) continue;
            matched++;
            if (entries.size() >= limit) continue;
            JsonObject entry = new JsonObject();
            entry.addProperty("id", holder.id().toString());
            entry.addProperty("type", BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType()).toString());
            entry.add("result", stack(result));
            if (holder.value() instanceof ShapedRecipe shaped) {
                entry.addProperty("width", shaped.getWidth());
                entry.addProperty("height", shaped.getHeight());
            }
            JsonArray ingredients = new JsonArray();
            holder.value().getIngredients().forEach(ingredient -> {
                JsonArray choices = new JsonArray();
                for (ItemStack candidate : ingredient.getItems()) choices.add(stack(candidate));
                ingredients.add(choices);
            });
            entry.add("ingredients", ingredients);
            entries.add(entry);
        }
        out.addProperty("matched", matched);
        out.add("recipes", entries);
        return out.toString();
    }

    static String curios(MinecraftServer server, Map<String, String> query) {
        if (!ModList.get().isLoaded("curios")) return "{\"available\":false,\"reason\":\"curios_not_loaded\"}";
        return CuriosAccess.handle(target(server, query), query);
    }

    static String core(MinecraftServer server, Map<String, String> query) {
        ServerPlayer player = target(server, query);
        var store = PlayerStoreManager.getPlayerStore(player);
        if (store == null) return "{\"available\":false,\"reason\":\"core_not_created\"}";
        var handler = store.getItemHandler();
        JsonObject out = new JsonObject();
        out.addProperty("available", true);
        out.addProperty("size", handler.getSlots());
        String operation = query.getOrDefault("op", "get");
        if (!operation.equals("get")) {
            int index = Integer.parseInt(query.getOrDefault("index", "0"));
            if (index < 0 || index >= handler.getSlots()) {
                out.addProperty("accepted", false);
                out.addProperty("reason", "index_out_of_range");
                return out.toString();
            }
            boolean simulate = Boolean.parseBoolean(query.getOrDefault("simulate", "false"));
            out.addProperty("simulate", simulate);
            int count = Math.max(1, Math.min(64, Integer.parseInt(query.getOrDefault("count", "1"))));
            if (operation.equals("insert")) {
                var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(query.getOrDefault("item", "minecraft:air")));
                ItemStack input = item.map(value -> new ItemStack(value, count)).orElse(ItemStack.EMPTY);
                boolean valid = !input.isEmpty() && handler.isItemValid(index, input);
                out.addProperty("isItemValid", valid);
                ItemStack remainder = valid ? handler.insertItem(index, input, simulate) : input;
                int inserted = valid ? input.getCount() - remainder.getCount() : 0;
                out.addProperty("accepted", inserted > 0);
                out.addProperty("inserted", inserted);
                out.add("remainder", stack(remainder));
                if (inserted == 0) out.addProperty("reason", valid ? "slot_full_or_insert_rejected" : "item_not_valid_for_core");
            } else if (operation.equals("extract")) {
                ItemStack removed = handler.extractItem(index, count, simulate);
                out.addProperty("accepted", !removed.isEmpty());
                out.add("extracted", stack(removed));
                if (!simulate && !removed.isEmpty() && !player.getInventory().add(removed)) player.drop(removed, false);
            } else throw new IllegalArgumentException("unknown core operation: " + operation);
        }
        JsonArray slots = new JsonArray();
        for (int i = 0; i < handler.getSlots(); i++) {
            JsonObject entry = stack(handler.getStackInSlot(i));
            entry.addProperty("index", i);
            slots.add(entry);
        }
        out.add("slots", slots);
        return out.toString();
    }

    /** This class is only loaded after the optional-mod guard. */
    private static final class CuriosAccess {
        static String handle(ServerPlayer player, Map<String, String> query) {
            var capability = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(player);
            if (capability.isEmpty()) return "{\"available\":false,\"reason\":\"missing_player_capability\"}";
            var inventory = capability.get();
            String operation = query.getOrDefault("op", "get");
            JsonObject out = new JsonObject();
            out.addProperty("available", true);
            out.addProperty("player", player.getGameProfile().getName());
            out.addProperty("operation", operation);
            if (!operation.equals("get")) {
                String slotName = query.getOrDefault("slot", "shield");
                var optionalSlot = inventory.getStacksHandler(slotName);
                if (optionalSlot.isEmpty()) return reject(out, "unknown_slot");
                var handler = optionalSlot.get().getStacks();
                int index = Integer.parseInt(query.getOrDefault("index", "0"));
                out.addProperty("slotSize", handler.getSlots());
                if (index < 0 || index >= handler.getSlots()) return reject(out, "index_out_of_range");
                boolean simulate = Boolean.parseBoolean(query.getOrDefault("simulate", "false"));
                out.addProperty("simulate", simulate);
                if (operation.equals("insert") || operation.equals("equip")) {
                    ItemStack input;
                    int inventorySlot = -1;
                    if (operation.equals("equip")) {
                        inventorySlot = Integer.parseInt(query.getOrDefault("inventorySlot", "-1"));
                        if (inventorySlot < 0 || inventorySlot >= player.getInventory().getContainerSize()) return reject(out, "invalid_inventory_slot");
                        input = player.getInventory().getItem(inventorySlot).copyWithCount(1);
                    } else {
                        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(query.getOrDefault("item", "minecraft:air")));
                        if (item.isEmpty()) return reject(out, "unknown_item");
                        input = new ItemStack(item.get(), Integer.parseInt(query.getOrDefault("count", "1")));
                    }
                    if (input.isEmpty()) return reject(out, "empty_input");
                    boolean valid = handler.isItemValid(index, input);
                    out.addProperty("isItemValid", valid);
                    if (!valid) return reject(out, "item_not_valid_for_slot");
                    ItemStack remainder = handler.insertItem(index, input, simulate);
                    int inserted = input.getCount() - remainder.getCount();
                    if (operation.equals("equip") && !simulate && inserted > 0) player.getInventory().getItem(inventorySlot).shrink(inserted);
                    out.addProperty("accepted", inserted > 0);
                    out.addProperty("inserted", inserted);
                    out.add("remainder", stack(remainder));
                    if (inserted == 0) out.addProperty("reason", "slot_full_or_equip_rule_rejected");
                } else if (operation.equals("extract")) {
                    ItemStack removed = handler.extractItem(index, Integer.parseInt(query.getOrDefault("count", "1")), simulate);
                    out.addProperty("accepted", !removed.isEmpty());
                    out.add("extracted", stack(removed));
                    if (!simulate && !removed.isEmpty() && !player.getInventory().add(removed)) player.drop(removed, false);
                } else return reject(out, "unknown_operation");
                if (!simulate) player.inventoryMenu.broadcastChanges();
            }
            JsonObject slots = new JsonObject();
            new TreeMap<>(inventory.getCurios()).forEach((name, slot) -> {
                JsonObject entry = new JsonObject();
                entry.addProperty("size", slot.getStacks().getSlots());
                JsonArray items = new JsonArray();
                for (int i = 0; i < slot.getStacks().getSlots(); i++) {
                    JsonObject item = stack(slot.getStacks().getStackInSlot(i));
                    item.addProperty("index", i);
                    items.add(item);
                }
                entry.add("items", items);
                slots.add(name, entry);
            });
            out.add("slots", slots);
            return out.toString();
        }

        private static String reject(JsonObject out, String reason) {
            out.addProperty("accepted", false);
            out.addProperty("reason", reason);
            return out.toString();
        }
    }
}
