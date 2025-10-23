/*
 * This file is part of HuskSync, licensed under the Apache License 2.0.
 *
 *  Copyright (c) William278 <will27528@gmail.com>
 *  Copyright (c) contributors
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package net.william278.husksync.data;

import com.google.gson.reflect.TypeToken;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.DynamicOps;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.*;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.ItemStack;
import net.william278.desertwell.util.Version;
import net.william278.husksync.FabricHuskSync;
import net.william278.husksync.HuskSync;
import net.william278.husksync.api.HuskSyncAPI;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static net.william278.husksync.data.Data.Items.Inventory.*;

@AllArgsConstructor(access = AccessLevel.PRIVATE)
public abstract class FabricSerializer {

    @ApiStatus.Internal
    protected final HuskSync plugin;

    @SuppressWarnings("unused")
    public FabricSerializer(@NotNull HuskSyncAPI api) {
        this.plugin = api.getPlugin();
    }

    @ApiStatus.Internal
    @NotNull
    public HuskSync getPlugin() {
        return plugin;
    }

    public static class Inventory extends FabricSerializer implements Serializer<FabricData.Items.Inventory>,
            ItemDeserializer {

        public Inventory(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public FabricData.Items.Inventory deserialize(@NotNull String serialized, @NotNull Version dataMcVersion)
                throws DeserializationException {
            // Read item NBT from string
            final FabricHuskSync plugin = (FabricHuskSync) getPlugin();
            final CompoundTag root;
            try {
                root = TagParser.parseCompoundFully(serialized);
            } catch (Throwable e) {
                throw new DeserializationException("Failed to read item NBT from string (%s)".formatted(serialized), e);
            }

            final CompoundTag items = root.contains(ITEMS_TAG) ? root.getCompoundOrEmpty(ITEMS_TAG) : null;
            return FabricData.Items.Inventory.from(
                items != null ? getItems(items, dataMcVersion, plugin) : new ItemStack[INVENTORY_SLOT_COUNT],
                root.getIntOr(HELD_ITEM_SLOT_TAG, 0)
            );
        }

        @Override
        public FabricData.Items.Inventory deserialize(@NotNull String serialized) {
            return deserialize(serialized, plugin.getMinecraftVersion());
        }

        @NotNull
        @Override
        public String serialize(@NotNull FabricData.Items.Inventory data) throws SerializationException {
            try {
                final CompoundTag root = new CompoundTag();
                root.put(ITEMS_TAG, serializeItemArray(data.getContents(), (FabricHuskSync) getPlugin()));
                root.putInt(HELD_ITEM_SLOT_TAG, data.getHeldItemSlot());
                return root.toString();
            } catch (Throwable e) {
                throw new SerializationException("Failed to serialize inventory item NBT to string", e);
            }
        }

    }

    public static class EnderChest extends FabricSerializer implements Serializer<FabricData.Items.EnderChest>,
            ItemDeserializer {

        public EnderChest(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public FabricData.Items.EnderChest deserialize(@NotNull String serialized, @NotNull Version dataMcVersion)
                throws DeserializationException {
            final FabricHuskSync plugin = (FabricHuskSync) getPlugin();
            try {
                final CompoundTag items = TagParser.parseCompoundFully(serialized);
                return FabricData.Items.EnderChest.adapt(getItems(items, dataMcVersion, plugin));
            } catch (Throwable e) {
                throw new DeserializationException("Failed to read item NBT from string (%s)".formatted(serialized), e);
            }
        }

        @Override
        public FabricData.Items.EnderChest deserialize(@NotNull String serialized) {
            return deserialize(serialized, plugin.getMinecraftVersion());
        }

        @NotNull
        @Override
        public String serialize(@NotNull FabricData.Items.EnderChest data) throws SerializationException {
            try {
                return serializeItemArray(data.getContents(), (FabricHuskSync) getPlugin()).toString();
            } catch (Throwable e) {
                throw new SerializationException("Failed to serialize ender chest item NBT to string", e);
            }
        }
    }

    private interface ItemDeserializer {

        @NotNull
        default ItemStack[] getItems(@NotNull CompoundTag tag, @NotNull Version mcVersion, @NotNull FabricHuskSync plugin) {
            try {
                if (mcVersion.compareTo(plugin.getMinecraftVersion()) < 0) {
                    return upgradeItemStacks(tag, mcVersion, plugin);
                }

                final RegistryAccess registryManager = plugin.getMinecraftServer().registryAccess();
                final ItemStack[] contents = new ItemStack[tag.getIntOr("size", 0)];
                final ListTag itemList = tag.getListOrEmpty("items");
                itemList.forEach(element -> {
                    final CompoundTag compound = (CompoundTag) element;
                    int i = compound.getIntOr("Slot", -1);
                    if (i >= 0) {
                        contents[i] = decodeNbt(element, registryManager);
                    }
                });

                return contents;
            } catch (Throwable e) {
                throw new Serializer.DeserializationException("Failed to read item NBT string (%s)".formatted(tag), e);
            }
        }

        // Serialize items slot-by-slot
        @NotNull
        default CompoundTag serializeItemArray(@Nullable ItemStack @NotNull [] items, @NotNull FabricHuskSync plugin) {
            final CompoundTag container = new CompoundTag();
            container.putInt("size", items.length);
            final ListTag itemList = new ListTag();
            final RegistryAccess registryManager = plugin.getMinecraftServer().registryAccess();
            final List<ItemStack> skipped = new ArrayList<>();
            for (int i = 0; i < items.length; i++) {
                final ItemStack item = items[i];
                if (item == null || item.isEmpty() || item.getCount() < 1 || item.getCount() > 99) {
                    continue;
                }

                final CompoundTag entry = encodeNbt(item, registryManager);
                if (entry == null) {
                    skipped.add(item);
                    continue;
                }
                entry.putInt("Slot", i);
                itemList.add(entry);
            }
            if (!skipped.isEmpty()) {
                plugin.debug("Skipped serializing items in array: %s".formatted(Arrays.toString(skipped.toArray())));
            }
            container.put(ITEMS_TAG, itemList);
            return container;
        }

        @NotNull
        private ItemStack @NotNull [] upgradeItemStacks(@NotNull CompoundTag items, @NotNull Version mcVersion,
                                                        @NotNull FabricHuskSync plugin) {
            final int size = items.getIntOr("size", 0);
            final ListTag list = items.getListOrEmpty("items");
            final ItemStack[] itemStacks = new ItemStack[size];
            final RegistryAccess registryManager = plugin.getMinecraftServer().registryAccess();
            Arrays.fill(itemStacks, ItemStack.EMPTY);
            for (int i = 0; i < size; i++) {
                final CompoundTag compound = list.getCompoundOrEmpty(i);
                if (compound.isEmpty()) {
                    continue;
                }
                final int slot = compound.getIntOr("Slot", -1);
                if (slot >= 0) {
                    itemStacks[slot] = decodeNbt(upgradeItemData(compound, mcVersion, plugin), registryManager);
                }
            }
            return itemStacks;
        }

        @NotNull
        @SuppressWarnings({"rawtypes", "unchecked"}) // For NBTOps lookup
        private CompoundTag upgradeItemData(@NotNull CompoundTag tag, @NotNull Version mcVersion,
                                            @NotNull FabricHuskSync plugin) {
            return (CompoundTag) plugin.getMinecraftServer().getFixerUpper().update(
                    References.ITEM_STACK, new Dynamic<Object>((DynamicOps) NbtOps.INSTANCE, tag),
                    plugin.getDataVersion(mcVersion), plugin.getDataVersion(plugin.getMinecraftVersion())
            ).getValue();
        }

        @Nullable
        private CompoundTag encodeNbt(@NotNull ItemStack item, @NotNull RegistryAccess reg) {
            try {
                return (CompoundTag) ItemStack.CODEC.encodeStart(reg.createSerializationContext(NbtOps.INSTANCE), item).getOrThrow();
            } catch (Throwable e) {
                return null;
            }
        }

        @NotNull
        private ItemStack decodeNbt(@NotNull Tag item, @NotNull RegistryAccess reg) {
            final @Nullable ItemStack stack = ItemStack.CODEC.decode(reg.createSerializationContext(NbtOps.INSTANCE), item).getOrThrow().getFirst();
            if (stack == null) {
                throw new IllegalStateException("Failed to decode item NBT (decode got null): (%s)".formatted(item));
            }
            return stack;
        }

    }

    public static class PotionEffects extends FabricSerializer implements Serializer<FabricData.PotionEffects> {

        private static final TypeToken<List<Data.PotionEffects.Effect>> TYPE = new TypeToken<>() {
        };

        public PotionEffects(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public FabricData.PotionEffects deserialize(@NotNull String serialized) throws DeserializationException {
            return FabricData.PotionEffects.adapt(
                    plugin.getGson().fromJson(serialized, TYPE.getType())
            );
        }

        @NotNull
        @Override
        public String serialize(@NotNull FabricData.PotionEffects element) throws SerializationException {
            return plugin.getGson().toJson(element.getActiveEffects());
        }

    }

    public static class Advancements extends FabricSerializer implements Serializer<FabricData.Advancements> {

        private static final TypeToken<List<Data.Advancements.Advancement>> TYPE = new TypeToken<>() {
        };

        public Advancements(@NotNull HuskSync plugin) {
            super(plugin);
        }

        @Override
        public FabricData.Advancements deserialize(@NotNull String serialized) throws DeserializationException {
            return FabricData.Advancements.from(
                    plugin.getGson().fromJson(serialized, TYPE.getType())
            );
        }

        @NotNull
        @Override
        public String serialize(@NotNull FabricData.Advancements element) throws SerializationException {
            return plugin.getGson().toJson(element.getCompleted());
        }
    }

}
