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

import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.google.gson.annotations.SerializedName;
import lombok.*;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.StatType;
import net.minecraft.stats.Stats;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.william278.desertwell.util.ThrowingConsumer;
import net.william278.husksync.FabricHuskSync;
import net.william278.husksync.HuskSync;
import net.william278.husksync.adapter.Adaptable;
import net.william278.husksync.config.Settings.SynchronizationSettings.AttributeSettings;
import net.william278.husksync.mixins.HungerManagerMixin;
import net.william278.husksync.user.FabricUser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.*;
import java.util.logging.Level;

import static net.william278.husksync.util.FabricKeyedAdapter.*;

public abstract class FabricData implements Data {

    @Override
    public void apply(@NotNull UserDataHolder user, @NotNull HuskSync plugin) {
        this.apply((FabricUser) user, (FabricHuskSync) plugin);
    }

    protected abstract void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin);

    @Getter
    public static abstract class Items extends FabricData implements Data.Items {

        private final @Nullable ItemStack @NotNull [] contents;

        private Items(@Nullable ItemStack @NotNull [] contents) {
            this.contents = Arrays.stream(contents.clone())
                    .map(i -> i == null || i.isEmpty() ? null : i)
                    .toArray(ItemStack[]::new);
        }

        @Nullable
        @Override
        public Stack @NotNull [] getStack() {
            return Arrays.stream(contents)
                    .map(stack -> stack != null ? new Stack(
                            stack.getItem().toString(),
                            stack.getCount(),
                            stack.getHoverName().getString(),

                            stack.getComponents().get(DataComponents.LORE).lines().stream()
                                    .map(Component::getString)
                                    .toList(),
                            stack.getEnchantments().keySet().stream()
                                    .map(Holder::getRegisteredName)
                                    .filter(Objects::nonNull)
                                    .toList()
                    ) : null)
                    .toArray(Stack[]::new);
        }

        @Override
        public void clear() {
            Arrays.fill(contents, null);
        }

        @Override
        public void setContents(@NotNull Data.Items contents) {
            this.setContents(((FabricData.Items) contents).getContents());
        }

        public void setContents(@Nullable ItemStack @NotNull [] contents) {
            // Ensure the array is the correct length for the inventory
            if (contents.length != this.contents.length) {
                contents = Arrays.copyOf(contents, this.contents.length);
            }
            System.arraycopy(contents, 0, this.contents, 0, this.contents.length);
        }

        @Override
        public boolean equals(Object obj) {
            if (obj instanceof FabricData.Items items) {
                return Arrays.equals(contents, items.getContents());
            }
            return false;
        }

        @Setter
        @Getter
        public static class Inventory extends FabricData.Items implements Data.Items.Inventory {

            @Range(from = 0, to = 8)
            private int heldItemSlot;

            public Inventory(@Nullable ItemStack @NotNull [] contents, int heldItemSlot) {
                super(contents);
                this.heldItemSlot = heldItemSlot;
            }

            @NotNull
            public static FabricData.Items.Inventory from(@Nullable ItemStack @NotNull [] contents, int heldItemSlot) {
                return new FabricData.Items.Inventory(contents, heldItemSlot);
            }

            @NotNull
            public static FabricData.Items.Inventory from(@NotNull Collection<ItemStack> contents, int heldItemSlot) {
                return from(contents.toArray(ItemStack[]::new), heldItemSlot);
            }

            @NotNull
            public static FabricData.Items.Inventory empty() {
                return new FabricData.Items.Inventory(new ItemStack[INVENTORY_SLOT_COUNT], 0);
            }

            @Override
            public int getSlotCount() {
                return getContents().length;
            }

            @Override
            public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
                final ServerPlayer player = user.getPlayer();
                player.inventoryMenu.getCraftSlots().clearContent();
                player.containerMenu.setCarried(ItemStack.EMPTY);
                final ItemStack[] items = getContents();
                for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                    boolean outOfBounds = slot >= items.length;
                    if (outOfBounds) {
                        plugin.log(Level.SEVERE, "Item index out of bounds (" + player.getScoreboardName() + ") for slot " + slot);
                    }
                    player.getInventory().setItem(slot, outOfBounds || items[slot] == null ? ItemStack.EMPTY : items[slot]);
                }

                player.getInventory().setSelectedSlot(heldItemSlot);
                player.inventoryMenu.broadcastChanges();
                player.getInventory().tick();
            }

        }

        public static class EnderChest extends FabricData.Items implements Data.Items.EnderChest {

            private EnderChest(@Nullable ItemStack @NotNull [] contents) {
                super(contents);
            }

            @NotNull
            public static FabricData.Items.EnderChest adapt(@Nullable ItemStack @NotNull [] contents) {
                return new FabricData.Items.EnderChest(contents);
            }

            @NotNull
            public static FabricData.Items.EnderChest adapt(@NotNull Collection<ItemStack> items) {
                return adapt(items.toArray(ItemStack[]::new));
            }

            @NotNull
            public static FabricData.Items.EnderChest empty() {
                return new FabricData.Items.EnderChest(new ItemStack[ENDER_CHEST_SLOT_COUNT]);
            }

            @Override
            public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
                final ItemStack[] items = getContents();
                for (int slot = 0; slot < user.getPlayer().getEnderChestInventory().getContainerSize(); slot++) {
                    user.getPlayer().getEnderChestInventory().setItem(
                            slot, items[slot] == null ? ItemStack.EMPTY : items[slot]
                    );
                }
            }

        }

        public static class ItemArray extends FabricData.Items implements Data.Items {

            private ItemArray(@Nullable ItemStack @NotNull [] contents) {
                super(contents);
            }

            @NotNull
            public static ItemArray adapt(@NotNull Collection<ItemStack> drops) {
                return new ItemArray(drops.toArray(ItemStack[]::new));
            }

            @NotNull
            public static ItemArray adapt(@Nullable ItemStack @NotNull [] drops) {
                return new ItemArray(drops);
            }

            @Override
            public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
                throw new UnsupportedOperationException("A generic item array cannot be applied to a player");
            }

        }

    }

    @Getter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class PotionEffects extends FabricData implements Data.PotionEffects {

        private final Collection<MobEffectInstance> effects;

        @NotNull
        public static FabricData.PotionEffects from(@NotNull Collection<MobEffectInstance> sei) {
            return new FabricData.PotionEffects(Lists.newArrayList(sei.stream().filter(e -> !e.isAmbient()).toList()));
        }

        @NotNull
        public static FabricData.PotionEffects adapt(@NotNull Collection<Effect> effects) {
            return from(effects.stream()
                    .map(effect -> {
                        final MobEffect type = matchEffectType(effect.type());
                        return type != null ? new MobEffectInstance(
                                Holder.direct(type),
                                effect.duration(),
                                effect.amplifier(),
                                effect.isAmbient(),
                                effect.showParticles(),
                                effect.hasIcon()
                        ) : null;
                    })
                    .filter(Objects::nonNull)
                    .toList()
            );
        }

        @NotNull
        @SuppressWarnings("unused")
        public static FabricData.PotionEffects empty() {
            return new FabricData.PotionEffects(Lists.newArrayList());
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            //todo ambient check
            final List<MobEffect> effectsToRemove = new ArrayList<>(player.getActiveEffectsMap().keySet().stream()
                    .map(Holder::value).toList());
            effectsToRemove.forEach(effect -> player.removeEffect(Holder.direct(effect)));
            getEffects().forEach(player::addEffect);
        }

        @NotNull
        @Override
        @Unmodifiable
        public List<Effect> getActiveEffects() {
            return effects.stream()
                    .map(potionEffect -> {
                        final String key = getEffectId(potionEffect.getEffect().value());
                        return key != null ? new Effect(
                                key,
                                potionEffect.getAmplifier(),
                                potionEffect.getDuration(),
                                potionEffect.isAmbient(),
                                potionEffect.isVisible(),
                                potionEffect.showIcon()
                        ) : null;
                    })
                    .filter(Objects::nonNull)
                    .toList();
        }

    }

    @Getter
    @Setter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Advancements extends FabricData implements Data.Advancements {

        private List<Advancement> completed;

        @NotNull
        public static FabricData.Advancements adapt(@NotNull ServerPlayer player) {
            final MinecraftServer server = Objects.requireNonNull(player.level().getServer(), "Server is null");
            final List<Advancement> advancements = Lists.newArrayList();
            forEachAdvancementEntry(server, advancementEntry -> {
                final AdvancementProgress advancementProgress = player.getAdvancements().getOrStartProgress(advancementEntry);
                final Map<String, Date> awardedCriteria = Maps.newHashMap();

                advancementProgress.getCompletedCriteria().forEach((criteria) -> awardedCriteria.put(
                        criteria,

                        Date.from(advancementProgress.getFirstProgressDate())
                ));

                // Only save the advancement if criteria has been completed
                if (!awardedCriteria.isEmpty()) {
                    advancements.add(Advancement.adapt(
                            advancementEntry.id().asString(),
                            awardedCriteria
                    ));
                }
            });
            return new FabricData.Advancements(advancements);
        }

        @NotNull
        public static FabricData.Advancements from(@NotNull List<Advancement> advancements) {
            return new FabricData.Advancements(advancements);
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            final MinecraftServer server = Objects.requireNonNull(player.level().getServer(), "Server is null");
            plugin.runAsync(() -> forEachAdvancementEntry(server, advancementEntry -> {
                final AdvancementProgress progress = player.getAdvancements().getOrStartProgress(advancementEntry);
                final Optional<Advancement> record = completed.stream()
                        .filter(r -> r.getKey().equals(
                                advancementEntry.id().asString()
                        ))
                        .findFirst();
                if (record.isEmpty()) {
                    return;
                }

                final Map<String, Date> criteria = record.get().getCompletedCriteria();
                final List<String> awarded = Lists.newArrayList(progress.getCompletedCriteria());
                this.setAdvancement(
                        plugin, advancementEntry, player, user,
                        criteria.keySet().stream().filter(key -> !awarded.contains(key)).toList(),
                        awarded.stream().filter(key -> !criteria.containsKey(key)).toList()
                );
            }));
        }

        private void setAdvancement(@NotNull FabricHuskSync plugin,
                                    @NotNull AdvancementHolder advancementEntry,
                                    @NotNull ServerPlayer player,
                                    @NotNull FabricUser user,
                                    @NotNull List<String> toAward,
                                    @NotNull List<String> toRevoke) {
            plugin.runSync(() -> {
                // Track player exp level & progress
                final int expLevel = player.experienceLevel;
                final float expProgress = player.experienceProgress;

                // Award and revoke advancement criteria
                final PlayerAdvancements progress = player.getAdvancements();
                toAward.forEach(a -> progress.award(advancementEntry, a));
                toRevoke.forEach(r -> progress.revoke(advancementEntry, r));

                // Restore player exp level & progress
                if (!toAward.isEmpty()
                        && (player.experienceLevel != expLevel || player.experienceProgress != expProgress)) {
                    player.setExperienceLevels(expLevel);
                    player.setExperiencePoints((int) (player.getXpNeededForNextLevel() * expProgress));
                }
            });
        }

        // Performs a consuming function for every advancement entry registered on the server
        private static void forEachAdvancementEntry(
                @NotNull MinecraftServer server,

                @NotNull ThrowingConsumer<AdvancementHolder> con
        ) {
            server.getAdvancements().getAllAdvancements().forEach(con);
        }

    }

    @Getter
    @Setter
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Location extends FabricData implements Data.Location, Adaptable {
        @SerializedName("x")
        private double x;
        @SerializedName("y")
        private double y;
        @SerializedName("z")
        private double z;
        @SerializedName("yaw")
        private float yaw;
        @SerializedName("pitch")
        private float pitch;
        @SerializedName("world")
        private World world;

        @NotNull
        public static FabricData.Location from(double x, double y, double z,
                                               float yaw, float pitch, @NotNull World world) {
            return new FabricData.Location(x, y, z, yaw, pitch, world);
        }

        @NotNull
        public static FabricData.Location adapt(@NotNull ServerPlayer player) {
            final String worldName = player.level().dimensionTypeRegistration().getRegisteredName();
            return from(
                    player.getX(),
                    player.getY(),
                    player.getZ(),
                    player.getYRot(),
                    player.getXRot(),
                    new World(
                            Objects.requireNonNull(
                                    player.level(), "World is null"
                            ).dimension().identifier().toString(),
                            UUID.nameUUIDFromBytes(worldName.getBytes()),
                            worldName
                    )
            );
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            final MinecraftServer server = plugin.getMinecraftServer();

            // Find world
            final String worldName = world.name();
            final ServerLevel target = server.getLevel(server.levelKeys().stream()
                    .filter(key -> key.identifier().equals(Identifier.tryParse(worldName))).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Invalid target world: %s".formatted(worldName))));

            // Apply teleport
            try {
                player.removeVehicle();
                player.teleportTo(target, x, y, z, Set.of(), yaw, pitch, true);
            } catch (Throwable e) {
                throw new IllegalStateException("Failed to apply location", e);
            }
        }

    }

    @Getter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Statistics extends FabricData implements Data.Statistics, Adaptable {

        private static final String BLOCK_STAT_TYPE = "block";
        private static final String ITEM_STAT_TYPE = "item";
        private static final String ENTITY_STAT_TYPE = "entity_type";

        @SerializedName("generic")
        private Map<String, Integer> genericStatistics;
        @SerializedName("blocks")
        private Map<String, Map<String, Integer>> blockStatistics;
        @SerializedName("items")
        private Map<String, Map<String, Integer>> itemStatistics;
        @SerializedName("entities")
        private Map<String, Map<String, Integer>> entityStatistics;

        @NotNull
        public static FabricData.Statistics adapt(@NotNull ServerPlayer player) throws IllegalStateException {
            // Adapt typed stats
            final Map<String, Map<String, Integer>> blocks = Maps.newHashMap(),
                    items = Maps.newHashMap(), entities = Maps.newHashMap();
            BuiltInRegistries.STAT_TYPE.entrySet().forEach(stat -> {
                final Registry<?> registry = stat.getValue().getRegistry();
                final String registryId = registry.key().identifier().value();
                if (registryId.equals("custom_stat")) {
                    return;
                }

                final Map<String, Integer> map = (switch (registryId) {
                    case BLOCK_STAT_TYPE -> blocks;
                    case ITEM_STAT_TYPE -> items;
                    case ENTITY_STAT_TYPE -> entities;
                    default -> throw new IllegalStateException("Unexpected value: %s".formatted(registryId));
                }).compute(stat.getKey().identifier().toString(), (k, v) -> v == null ? Maps.newHashMap() : v);

                registry.entrySet().forEach(entry -> {
                    @SuppressWarnings({"unchecked", "rawtypes"}) final int value = player.getStats()
                            .getValue((StatType) stat.getValue(), entry.getValue());
                    if (value != 0) {
                        map.put(entry.getKey().identifier().toString(), value);
                    }
                });
            });

            // Add generic stats
            final Map<String, Integer> generic = Maps.newHashMap();
            BuiltInRegistries.CUSTOM_STAT.entrySet().forEach(stat -> {
                final int value = player.getStats().getValue(Stats.CUSTOM.get(stat.getValue()));
                if (value != 0) {
                    generic.put(stat.getKey().identifier().toString(), value);
                }
            });

            return new FabricData.Statistics(generic, blocks, items, entities);
        }

        @NotNull
        public static FabricData.Statistics from(@NotNull Map<String, Integer> generic,
                                                 @NotNull Map<String, Map<String, Integer>> blocks,
                                                 @NotNull Map<String, Map<String, Integer>> items,
                                                 @NotNull Map<String, Map<String, Integer>> entities) {
            return new FabricData.Statistics(generic, blocks, items, entities);
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) {
            final ServerPlayer player = user.getPlayer();
            genericStatistics.forEach((id, v) -> applyStat(player, id, null, v));
            blockStatistics.forEach((id, m) -> m.forEach((b, v) -> applyStat(player, id, BLOCK_STAT_TYPE, v, b)));
            itemStatistics.forEach((id, m) -> m.forEach((i, v) -> applyStat(player, id, ITEM_STAT_TYPE, v, i)));
            entityStatistics.forEach((id, m) -> m.forEach((e, v) -> applyStat(player, id, ENTITY_STAT_TYPE, v, e)));
            player.getStats().markAllDirty();
            player.getStats().sendStats(player);
        }

        @SuppressWarnings("unchecked")
        private <T> void applyStat(@NotNull ServerPlayer player, @NotNull String id,
                                   @Nullable String type, int value, @NotNull String... key) {
            final Identifier statId = Identifier.tryParse(id);
            if (statId == null) {
                return;
            }
            if (type == null) {
                player.getStats().setValue(
                        player,
                        Stats.CUSTOM.get(BuiltInRegistries.CUSTOM_STAT.getValue(statId)),
                        value
                );
                return;
            }
            final Identifier typeId = Identifier.tryParse(type);
            final StatType<T> statType = (StatType<T>) BuiltInRegistries.STAT_TYPE.getValue(typeId);
            if (statType == null) {
                return;
            }

            final Registry<T> typeReg = statType.getRegistry();
            final T typeInstance = typeReg.getValue(Identifier.tryParse(key[0]));
            if (typeInstance == null) {
                return;
            }

            player.getStats().setValue(player, statType.get(typeInstance), value);
        }

    }

    @Getter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Attributes extends FabricData implements Data.Attributes, Adaptable {

        private List<Attribute> attributes;

        @NotNull
        public static FabricData.Attributes adapt(@NotNull ServerPlayer player, @NotNull HuskSync plugin) {
            final List<Attribute> attributes = Lists.newArrayList();
            final AttributeSettings settings = plugin.getSettings().getSynchronization().getAttributes();
            BuiltInRegistries.ATTRIBUTE.forEach(id -> {
                final AttributeInstance instance = player.getAttribute(Holder.direct(id));
                final Identifier key = BuiltInRegistries.ATTRIBUTE.getKey(id);
                if (instance == null || key == null || settings.isIgnoredAttribute(key.asString())) {
                    return;
                }
                final Set<Modifier> modifiers = Sets.newHashSet();
                instance.getModifiers().forEach(modifier -> modifiers.add(new Modifier(
                        modifier.id().toString(),
                        modifier.amount(),
                        modifier.operation().id(),
                        Modifier.ANY_EQUIPMENT_SLOT_GROUP
                )));

                attributes.add(new Attribute(
                        key.toString(),
                        instance.getBaseValue(),
                        modifiers
                ));
            });
            return new FabricData.Attributes(attributes);
        }

        public Optional<Attribute> getAttribute(@NotNull net.minecraft.world.entity.ai.attributes.Attribute id) {
            return Optional.ofNullable(BuiltInRegistries.ATTRIBUTE.getKey(id)).map(Identifier::toString)
                    .flatMap(key -> attributes.stream().filter(attribute -> attribute.name().equals(key)).findFirst());
        }

        @SuppressWarnings("unused")
        public Optional<Attribute> getAttribute(@NotNull String key) {
            final net.minecraft.world.entity.ai.attributes.Attribute attribute = matchAttribute(key);
            if (attribute == null) {
                return Optional.empty();
            }
            return getAttribute(attribute);
        }

        @Override
        protected void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) {
            final AttributeSettings settings = plugin.getSettings().getSynchronization().getAttributes();
            BuiltInRegistries.ATTRIBUTE.forEach(id -> {
                final Identifier key = BuiltInRegistries.ATTRIBUTE.getKey(id);
                if (key == null || settings.isIgnoredAttribute(key.toString())) {
                    return;
                }
                applyAttribute(
                        user.getPlayer().getAttribute(Holder.direct(id)),
                        getAttribute(id).orElse(null)
                );
            });

        }

        private static void applyAttribute(@Nullable AttributeInstance instance,
                                           @Nullable Attribute attribute) {
            if (instance == null) {
                return;
            }
            instance.getModifiers().forEach(instance::removeModifier);
            instance.setBaseValue(attribute == null ? instance.getValue() : attribute.baseValue());
            if (attribute != null) {
                attribute.modifiers().forEach(modifier -> instance.addTransientModifier(new AttributeModifier(
                        Identifier.parse(modifier.name()),
                        modifier.amount(),
                        AttributeModifier.Operation.BY_ID.apply(modifier.operation())
                )));
                //#endif
            }
        }

    }

    @Getter
    @Setter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Health extends FabricData implements Data.Health, Adaptable {
        @SerializedName("health")
        private double health;
        @SerializedName("health_scale")
        private double healthScale;
        @SerializedName("is_health_scaled")
        private boolean isHealthScaled;


        @NotNull
        public static FabricData.Health from(double health, double scale, boolean isScaled) {
            return new FabricData.Health(health, scale, isScaled);
        }

        @NotNull
        public static FabricData.Health adapt(@NotNull ServerPlayer player) {
            return from(
                    player.getHealth(),
                    20.0f, false // Health scale is a Bukkit API feature, not used in Fabric
            );
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            player.setHealth((float) health);
        }

    }


    @Getter
    @Setter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Hunger extends FabricData implements Data.Hunger, Adaptable {

        @SerializedName("food_level")
        private int foodLevel;
        @SerializedName("saturation")
        private float saturation;
        @SerializedName("exhaustion")
        private float exhaustion;

        @NotNull
        public static FabricData.Hunger adapt(@NotNull ServerPlayer player) {
            final FoodData hunger = player.getFoodData();
            float exhaustion = ((HungerManagerMixin) hunger).getExhaustion();
            return from(hunger.getFoodLevel(), hunger.getSaturationLevel(), exhaustion);
        }

        @NotNull
        public static FabricData.Hunger from(int foodLevel, float saturation, float exhaustion) {
            return new FabricData.Hunger(foodLevel, saturation, exhaustion);
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            final FoodData hunger = player.getFoodData();
            hunger.setFoodLevel(foodLevel);
            hunger.setSaturation(saturation);
            ((HungerManagerMixin) hunger).setExhaustion(exhaustion);
        }

    }

    @Getter
    @Setter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class Experience extends FabricData implements Data.Experience, Adaptable {

        @SerializedName("total_experience")
        private int totalExperience;

        @SerializedName("exp_level")
        private int expLevel;

        @SerializedName("exp_progress")
        private float expProgress;

        @NotNull
        public static FabricData.Experience from(int totalExperience, int expLevel, float expProgress) {
            return new FabricData.Experience(totalExperience, expLevel, expProgress);
        }

        @NotNull
        public static FabricData.Experience adapt(@NotNull ServerPlayer player) {
            return from(player.totalExperience, player.experienceLevel, player.experienceProgress);
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            player.totalExperience = totalExperience;
            player.setExperienceLevels(expLevel);
            player.setExperiencePoints((int) (player.getXpNeededForNextLevel() * expProgress));
        }

    }

    @Getter
    @Setter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class GameMode extends FabricData implements Data.GameMode, Adaptable {

        @SerializedName("game_mode")
        private String gameMode;

        @NotNull
        public static FabricData.GameMode from(@NotNull String gameMode) {
            return new FabricData.GameMode(gameMode);
        }

        @NotNull
        public static FabricData.GameMode adapt(@NotNull ServerPlayer player) {
            return from(player.gameMode.getGameModeForPlayer().getSerializedName());
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            user.getPlayer().setGameMode(GameType.byName(gameMode));
        }

    }

    @Getter
    @Setter
    @AllArgsConstructor(access = AccessLevel.PRIVATE)
    @NoArgsConstructor(access = AccessLevel.PRIVATE)
    public static class FlightStatus extends FabricData implements Data.FlightStatus, Adaptable {

        @SerializedName("allow_flight")
        private boolean allowFlight;
        @SerializedName("is_flying")
        private boolean flying;

        @NotNull
        public static FabricData.FlightStatus from(boolean allowFlight, boolean flying) {
            return new FabricData.FlightStatus(allowFlight, allowFlight && flying);
        }

        @NotNull
        public static FabricData.FlightStatus adapt(@NotNull ServerPlayer player) {
            return from(player.getAbilities().mayfly, player.getAbilities().flying);
        }

        @Override
        public void apply(@NotNull FabricUser user, @NotNull FabricHuskSync plugin) throws IllegalStateException {
            final ServerPlayer player = user.getPlayer();
            player.getAbilities().mayfly = allowFlight;
            player.getAbilities().flying = allowFlight && flying;
            player.onUpdateAbilities();
        }

    }

}
